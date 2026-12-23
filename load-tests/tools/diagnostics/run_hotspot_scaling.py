"""Compare local BusBooking JVMs on the same 40-seat burst."""

import argparse
import base64
from collections import Counter
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
import multiprocessing
from contextlib import ExitStack, contextmanager
import os
from pathlib import Path
import random
import re
import secrets
import socket
import subprocess
from threading import Barrier
from zipfile import ZipFile
import time

import psutil
import psycopg
from psycopg import sql
import requests

from assess_hotspot import growth_pct, regular_p95_pass, shortage_consistent
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest, jwt, percentile, save
from bbtest.fixtures import Fixtures


CAPACITY = 40
EXPECTED_REJECTIONS = {
    (409, "INSUFFICIENT_SEATS"),
    (503, "SERVICE_UNAVAILABLE"),
}


class FixtureRuntime:
    def __init__(self, root, dsn, clients):
        self.root = root
        self.dsn = dsn
        self.config = {"fixture": {"users": clients, "trips": 100, "capacity": CAPACITY}}

    def connect(self):
        return psycopg.connect(**self.dsn, connect_timeout=5)


@contextmanager
def scratch_database(admin, *, template="template0"):
    name = "bb_hotspot_" + secrets.token_hex(8)
    with psycopg.connect(**admin, autocommit=True, connect_timeout=5) as connection:
        database = sql.Identifier(name)
        connection.execute(sql.SQL("CREATE DATABASE {} TEMPLATE {}").format(database, sql.Identifier(template)))
        try:
            yield dict(admin, dbname=name)
        finally:
            connection.execute(sql.SQL("DROP DATABASE {} WITH (FORCE)").format(database))


def free_port():
    with socket.socket() as reservation:
        reservation.bind(("127.0.0.1", 0))
        return reservation.getsockname()[1]


@contextmanager
def backend(jar, dsn, key, log_path, admission, management_port=0, *, cpu_ids=None, timing=False):
    port = free_port()
    while port == management_port:
        port = free_port()
    url = f"http://127.0.0.1:{port}"
    inherited_prefixes = (
        "SPRING_", "SERVER_", "DB_", "JWT_", "EMAIL_", "OTP_", "SMTP_", "AUTH_",
        "BOOKING_", "MANAGEMENT_", "BOOTSTRAP_", "AUDIT_", "CATALOGUE_", "DISCOVERY_",
        "IDENTITY_", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS",
    )
    env = {name: value for name, value in os.environ.items() if not name.startswith(inherited_prefixes)}
    env.update(
        SPRING_PROFILES_ACTIVE="dev,request-timing" if timing else "dev",
        SERVER_PORT=str(port),
        MANAGEMENT_SERVER_PORT=str(management_port),
        MANAGEMENT_SERVER_ADDRESS="127.0.0.1",
        SPRING_FLYWAY_LOCATIONS="classpath:db/migration",
        SERVER_ADDRESS="127.0.0.1",
        DB_URL=f"jdbc:postgresql://127.0.0.1:{dsn['port']}/{dsn['dbname']}",
        DB_USERNAME=dsn["user"],
        DB_PASSWORD=dsn["password"],
        JWT_SECRET=key,
        EMAIL_OTP_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
        OTP_OUTBOX_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
    )
    with log_path.open("wb") as log:
        process = subprocess.Popen(
            ["java", "-Duser.timezone=Asia/Ho_Chi_Minh", "-Xmx512m", "-jar", str(jar),
             *(f"--booking.{name}={value}" for name, value in admission.items())],
            env=env, stdout=log, stderr=subprocess.STDOUT,
        )
    try:
        if cpu_ids:
            pin(process, cpu_ids)
        # Managed CPU sessions can take longer to reach readiness before any load is sent.
        startup_timeout = int(os.environ.get("BUSBOOKING_TEST_STARTUP_SECONDS", "75"))
        if startup_timeout <= 0:
            raise ValueError("BUSBOOKING_TEST_STARTUP_SECONDS must be positive")
        deadline = time.monotonic() + startup_timeout
        with requests.Session() as probe:
            probe.trust_env = False
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError(f"Backend exited during startup. See {log_path}.")
                try:
                    if probe.get(url + "/readyz", timeout=1).status_code == 200:
                        break
                except requests.RequestException:
                    pass
                time.sleep(0.2)
            else:
                raise RuntimeError(f"Backend did not become ready. See {log_path}.")
        if cpu_ids:
            pin(process, cpu_ids)  # again, now that a launcher has certainly started the JVM
        yield url
    finally:
        stop_tree(process)


def process_tree(process):
    """The started process and its descendants. On Windows, ``java`` on PATH may be a launcher
    (Oracle's ``javapath``) that runs the real JVM as a child process."""
    try:
        root = psutil.Process(process.pid)
        return [root, *root.children(recursive=True)]
    except psutil.NoSuchProcess:
        return []


def pin(process, cpu_ids):
    for member in process_tree(process):
        try:
            member.cpu_affinity(cpu_ids)
        except psutil.NoSuchProcess:
            pass


def stop_tree(process):
    """Stops the JVM, not only a launcher in front of it, so no JVM keeps its database sessions open."""
    members = process_tree(process)
    for member in members:
        try:
            member.terminate()
        except psutil.NoSuchProcess:
            pass
    _, alive = psutil.wait_procs(members, timeout=10)
    for member in alive:
        try:
            member.kill()
        except psutil.NoSuchProcess:
            pass
    psutil.wait_procs(alive, timeout=10)
    process.wait(timeout=10)


def attempt(client, address, payload, headers):
    try:
        response = client.post(address + "/api/bookings", json=payload, headers=headers, timeout=25)
    except requests.RequestException as error:
        # Report the type, never the request, payload, or Authorization header.
        return 0, "TRANSPORT_" + type(error).__name__, None, 0
    try:
        body = response.json()
    except requests.exceptions.JSONDecodeError:
        body = {}
    if not isinstance(body, dict):
        body = {}
    delay = 0
    error = body.get("error")
    if response.status_code == 503 and error == "SERVICE_UNAVAILABLE":
        value = response.headers.get("Retry-After")
        if value in ("1", "2", "3"):
            delay = int(value)
        else:
            error = "INVALID_RETRY_AFTER"
    return response.status_code, error, body.get("id"), delay


def hold(client, address, payload, headers, retry, jitter):
    start = time.perf_counter()
    first = attempt(client, address, payload, headers)
    initial_ms = (time.perf_counter() - start) * 1000
    retried = retry and first[3] > 0
    if retried:
        time.sleep(first[3] + jitter)
        final = attempt(client, address, payload, headers)
    else:
        final = first
    end = time.perf_counter()
    return {
        "first": first[0], "first_ms": initial_ms, "retried": retried,
        "row": (*final[:3], (end - start) * 1000), "finished": end,
    }


def start_generator(cpus, barrier):
    import psutil
    global generator_barrier
    psutil.Process().cpu_affinity(cpus)
    generator_barrier = barrier


def send_burst(urls, users, trips, key, hot_count, retry, sync=False, offset=0, timing=False, warm_regular=False):
    """The first hot_count clients target one trip. Regular requests arrive over one second."""
    started = []

    def release():
        if sync:
            generator_barrier.wait(timeout=30)
        started.append(time.perf_counter())

    gate = Barrier(len(users), action=release, timeout=20)
    rng = random.Random(42)
    jitters = [rng.random() / 2 for _ in range(offset + len(users))][offset:]

    def submit(index, user_id):
        address = urls[(index + offset) % len(urls)]
        trip_id = trips[index]
        payload = {
            "tripId": trip_id, "passengerName": f"Hotspot Rider {offset + index + 1}",
            "passengerPhone": "0901234567", "quantity": 1,
        }
        headers = {"Authorization": "Bearer " + jwt(user_id, key), "Idempotency-Key": f"burst-{trip_id}-{offset + index}"}
        if timing and index >= hot_count:
            headers["X-Request-Id"] = "asr02-" + secrets.token_hex(16)
        with requests.Session() as client:
            client.trust_env = False
            if warm_regular and "X-Request-Id" in headers:
                # Diagnostic only: use the same session for the probe and booking.
                probe = client.get(address + "/readyz", timeout=5)
                probe.raise_for_status()
                if probe.headers.get("Connection", "").lower() == "close":
                    raise RuntimeError("Backend closed the probe connection")
            received = []
            if "X-Request-Id" in headers:
                def capture(response, **kwargs):
                    received.append((time.perf_counter(), response.elapsed.total_seconds()))
                client.hooks["response"].append(capture)
            gate.wait()
            if index >= hot_count:
                due = started[0] + (index - hot_count) / (len(users) - hot_count)
                time.sleep(max(0, due - time.perf_counter()))
            lag_ms = (time.perf_counter() - due) * 1000 if index >= hot_count else 0
            result = hold(client, address, payload, headers, retry, jitters[index])
            if "X-Request-Id" in headers:
                if not result["retried"] and result["row"][0] == 201:
                    headers_at, transport = received[0]
                    after_headers = (result["finished"] - headers_at) * 1000
                    result["http_ms"] = {
                        "prepare": result["row"][3] - after_headers - transport * 1000,
                        "through_headers": transport * 1000,
                        "read": after_headers,
                    }
                result["trace"] = headers["X-Request-Id"]
                result["lag_ms"] = round(lag_ms, 3)
            result["finished"] -= started[0]
            result["trip_id"] = trip_id
            result["user_id"] = user_id
            result["request_key"] = headers["Idempotency-Key"]
            return result

    with ThreadPoolExecutor(max_workers=len(users)) as pool:
        futures = [pool.submit(submit, index, user_id) for index, user_id in enumerate(users)]
        return [future.result() for future in futures]


def load_timings(root):
    traces = {}
    for path in root.glob("backend-*.log"):
        for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
            match = re.search(r"asr02_ns (asr02-[0-9a-f]{32}) [{]([^}]+)[}]", line)
            if match:
                durations = Counter({k: int(v) for k, v in re.findall(r"([a-z_]+)=([0-9]+)", match[2])})
                traces.setdefault(match[1], []).append(durations)
    return traces


def timed_samples(rows, traces):
    # Order by end-to-end latency. The nearest-rank P95 is one real request.
    samples = []
    for row in sorted(rows, key=lambda r: r["row"][3]):
        parts = traces.get(row["trace"], [])
        if len(parts) != 1 + int(row["retried"]):
            raise RuntimeError("Missing or duplicate request timing. Check the request-timing profile.")
        elapsed = row["row"][3]
        ns = sum(parts, Counter())
        if row["row"][0] == 201 and not {"jwt", "principal", "principal_pool", "admission", "tx_open_pool",
                                           "inventory", "commit", "response"}.issubset(ns):
            raise RuntimeError("Incomplete timing for a successful regular booking")
        samples.append({"http_ms": {k: round(v, 3) for k, v in row.get("http_ms", {}).items()},
                        "client_ms": round(elapsed, 3), "launch_lag_ms": row["lag_ms"],
                        "status": row["row"][0], "attempts": len(parts),
                        "outside_filter_ms": round(elapsed - sum(ns.values()) / 1e6, 3),
                        "stages_ms": {k: round(v / 1e6, 3) for k, v in ns.items()}})
    return samples


def summarize(rows, elapsed, available, persisted_ids, capacity=CAPACITY):
    acknowledged = [booking_id for status, _, booking_id, _ in rows if status == 201]
    unexpected = Counter((status, error) for status, error, _, _ in rows
                         if status != 201 and (status, error) not in EXPECTED_REJECTIONS)
    counts = Counter(str(status) for status, _, _, _ in rows)
    shortage_ok = shortage_consistent(counts, available)
    latencies = [ms for _, _, _, ms in rows]
    consistent = (
        bool(persisted_ids)
        and 0 <= available <= capacity
        and len(acknowledged) == len(set(acknowledged))
        and set(acknowledged) == set(persisted_ids)
        and len(persisted_ids) + available == capacity
    )
    return {
        "status_counts": dict(counts),
        "shortage_consistent": shortage_ok,
        "p95_ms": round(percentile(latencies, 0.95), 2),
        "p99_ms": round(percentile(latencies, 0.99), 2),
        "bookings_per_second": round(len(acknowledged) / elapsed, 2),
        "elapsed_seconds": round(elapsed, 3),
        "held_bookings": len(persisted_ids),
        "available_seats": available,
        "unexpected_responses": {f"{code} {error}": count for (code, error), count in unexpected.items()},
        "pass": consistent and not unexpected and shortage_ok,
    }


def group_report(connection, results):
    trips = sorted({item["trip_id"] for item in results})
    inventory = dict(connection.execute(
        "SELECT id, available_seats FROM trips WHERE id = ANY(%s)", (trips,)))
    bookings = connection.execute("""
        SELECT b.id, b.trip_id, b.quantity, b.user_id, i.request_key FROM bookings b
        LEFT JOIN booking_idempotency i ON i.booking_id = b.id AND i.user_id = b.user_id
        WHERE b.trip_id = ANY(%s) AND b.status IN ('HELD', 'CONFIRMED')
        """, (trips,)).fetchall()
    by_trip = Counter(row[1] for row in bookings)
    # A seat count alone cannot detect two riders receiving each other's booking IDs.
    persisted = Counter((bid, uid, trip, key) for bid, trip, _, uid, key in bookings)
    acknowledged = Counter((item["row"][2], item["user_id"], item["trip_id"], item["request_key"])
                           for item in results if item["row"][0] == 201)
    rows = [item["row"] for item in results]
    report = summarize(rows, max(item["finished"] for item in results),
                       sum(inventory.values()), [b[0] for b in bookings], CAPACITY * len(trips))
    report["request_bindings_verified"] = persisted == acknowledged
    report["inventory_verified"] = (
        len(inventory) == len(trips)
        and all(by_trip[trip] + seats == CAPACITY and seats >= 0 for trip, seats in inventory.items())
        and all(qty == 1 for _, _, qty, _, _ in bookings)
    )
    report["pass"] &= report["inventory_verified"] and report["request_bindings_verified"]
    if len(trips) > 1 and any(item["row"][0] == 409 for item in results):
        # Regular requests each have their own fresh trip.
        report["pass"] = False
    report["first_status_counts"] = dict(Counter(str(item["first"]) for item in results))
    report["first_p95_ms"] = round(percentile([item["first_ms"] for item in results], 0.95), 2)
    report["retries"] = sum(item["retried"] for item in results)
    success = [item for item in results if item["row"][0] == 201]
    report["success_p95_ms"] = round(percentile([item["row"][3] for item in success], 0.95), 2) if success else None
    # Last successful acknowledgement, not the final rejection or a payment confirmation.
    report["all_seats_held_ms"] = (round(max(item["finished"] for item in success) * 1000, 2)
                                   if len(trips) == 1 and len(success) == CAPACITY else None)
    return report


TIMERS = ("booking_admission_wait", "booking_hold_transaction", "hikaricp_connections_acquire")


def backend_counters(ports):
    """Read cumulative counters outside the timed interval, across all local JVMs."""
    counts = Counter()
    with requests.Session() as session:
        session.trust_env = False
        for port in ports:
            response = session.get(f"http://127.0.0.1:{port}/actuator/prometheus", timeout=10)
            response.raise_for_status()
            for line in response.text.splitlines():
                if line.startswith("booking_hold_rejections_total{"):
                    reason = re.search(r'reason="([^"]+)"', line).group(1)
                    counts["reject:" + reason] += int(float(line.split()[1]))
                elif line.startswith(TIMERS):
                    key = line.split("{", 1)[0].split()[0]
                    if key.endswith(("_seconds_sum", "_seconds_count")):
                        counts[key] += float(line.split()[1])
    return counts


def report_diagnostics(report, delta):
    report["rejections"] = {k.removeprefix("reject:"): v for k, v in delta.items() if k.startswith("reject:")}
    report["timers"] = {}
    for name in TIMERS:
        count = delta[name + "_seconds_count"]
        if count:
            report["timers"][name] = {
                "samples": int(count), "mean_ms": round(1000 * delta[name + "_seconds_sum"] / count, 3),
            }
    if "regular_alone" in report:
        report["regular_p95_growth_pct"] = growth_pct(report)
        report["regular_p95_within_budget"] = regular_p95_pass(report)


def warm_normal(url, users, trips, key, runtime):
    """Thirty seconds at Normal on unrelated trips. Drain before measuring either arm."""
    def read(i):
        trip = trips[i % len(trips)]
        query = f"/api/trips?departureDate={trip['date']}"
        origin = f"&originId={trip['origin']}"
        destination = f"&destinationId={trip['destination']}"
        path = ("/api/locations", f"/api/trips/{trip['id']}", query + origin,
                query + destination, query + origin + destination)[i % 5]
        with requests.Session() as client:
            client.trust_env = False
            return client.get(url + path, timeout=10).status_code

    reads, holds = [], []
    with ThreadPoolExecutor(max_workers=32) as pool:
        start = time.perf_counter()
        for i in range(1500):
            time.sleep(max(0, start + i / 50 - time.perf_counter()))
            reads.append(pool.submit(read, i))
            if i % 50 == 0:
                n = i // 50
                holds.append(pool.submit(send_burst, [url], [users[n]], [trips[n]["id"]], key, 1, False))
        time.sleep(max(0, start + 30 - time.perf_counter()))
    elapsed = time.perf_counter() - start
    with runtime.connect() as connection:
        check = group_report(connection, [task.result()[0] for task in holds])
    # Each one-client burst has its own clock. Report throughput over the whole preparation window.
    check["elapsed_seconds"] = round(elapsed, 3)
    check["bookings_per_second"] = round(check["held_bookings"] / elapsed, 2)
    return {"seconds": 30, "read_status": dict(Counter(str(task.result()) for task in reads)), "holds": check}


def scenario(jar, root, admin, clients, backend_count, bursts, admission, *, retry=False, regular=0, layout=None, timing=False, warm_regular=False, steady_state=False):
    root.mkdir()
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    with scratch_database(admin) as dsn, ExitStack() as processes:
        cpu_ids = layout["backend"] if layout else None
        if layout:
            ctx = multiprocessing.get_context("spawn")
            barrier = ctx.Barrier(2)
            hot, normal = [processes.enter_context(ProcessPoolExecutor(
                1, mp_context=ctx, initializer=start_generator, initargs=(layout[group], barrier)))
                for group in ("hot", "regular")]
        ports = [free_port()]

        def launch(index):
            return processes.enter_context(backend(
                jar, dsn, key, root / f"backend-{index}.log", admission, ports[-1],
                cpu_ids=cpu_ids, timing=timing))

        urls = [launch(1)]
        extra = 30 if steady_state else 0
        runtime = FixtureRuntime(root, dsn, clients + regular + extra)
        runtime.config["fixture"]["trips"] = max(100, bursts * (1 + 2 * regular) + extra)
        fixture = Fixtures(runtime).prepare(snapshot=False)
        for index in range(2, backend_count + 1):
            ports.append(free_port())
            urls.append(launch(index))
        results = []
        trips = iter(trip["id"] for trip in fixture["trips"])
        users = fixture["users"][:clients + regular]
        if steady_state:
            warmup = warm_normal(urls[0], fixture["users"][-extra:], fixture["trips"][-extra:], key, runtime)
        for _ in range(bursts):
            hot_id = next(trips)
            if regular:
                args = (urls, users[clients:], [next(trips) for _ in range(regular)], key, 0, retry)
                if layout:
                    control = normal.submit(send_burst, *args, False, clients, timing, warm_regular).result()
                else:
                    control = send_burst(*args, timing=timing, warm_regular=warm_regular)
                with runtime.connect() as connection:
                    isolated = group_report(connection, control)
            before = backend_counters(ports)
            targets = [hot_id] * clients + [next(trips) for _ in range(regular)]
            if layout:
                hot_rows = hot.submit(send_burst, urls, users[:clients], targets[:clients], key, clients, retry, True)
                normal_rows = normal.submit(send_burst, urls, users[clients:], targets[clients:], key, 0,
                                            retry, True, clients, timing, warm_regular)
                outcomes = hot_rows.result() + normal_rows.result()
            else:
                outcomes = send_burst(urls, users, targets, key, clients, retry, timing=timing, warm_regular=warm_regular)
            with runtime.connect() as connection:
                report = group_report(connection, outcomes[:clients])
                if regular:
                    report["regular_alone"] = isolated
                    report["regular_mixed"] = group_report(connection, outcomes[clients:])
                    report["pass"] &= isolated["pass"] and report["regular_mixed"]["pass"]
            report_diagnostics(report, backend_counters(ports) - before)
            if timing:
                traces = load_timings(root)
                report["regular_alone"]["samples"] = timed_samples(control, traces)
                report["regular_mixed"]["samples"] = timed_samples(outcomes[clients:], traces)
            busy = sum((item["first"] == 503) + (item["retried"] and item["row"][0] == 503)
                       for item in outcomes)
            report["unattributed_503"] = busy - sum(report["rejections"].values())
            results.append(report)
        if bursts == 1:
            if steady_state:
                results[0]["warmup"] = warmup
            return results[0]
        return {"pass": all(run["pass"] for run in results), "bursts": results}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--clients", type=int, default=160)
    parser.add_argument("--bursts", type=int, choices=range(1, 101), metavar="1-100", default=1,
                        help="Reuse each JVM for successive bursts, each on a fresh trip.")
    parser.add_argument("--per-trip", type=int, help="Override the number of active holds per trip per JVM.")
    parser.add_argument("--wait-ms", type=int, help="Override admission wait before opening a transaction.")
    parser.add_argument("--retry", action="store_true", help="Retry a valid busy response once like the UI.")
    parser.add_argument("--regular-clients", type=int, default=0,
                        help="Requests to distinct trips over one second, alone then alongside the burst.")
    parser.add_argument("--max-waiting", type=int, help="Global cap on queued requests per JVM.")
    parser.add_argument("--backends", type=int, choices=(1, 2, 3), nargs="+", default=[1, 2])
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--pg-user", default="busbooking_test")
    parser.add_argument("--isolate", action="store_true", help="Separate JVM, hot and regular generator CPUs.")
    parser.add_argument("--request-timing", action="store_true", help="Trace regular holds under the request-timing profile.")
    parser.add_argument("--warm-regular", action="store_true", help="Probe regular HTTP sessions before each timed burst.")
    parser.add_argument("--steady-state", action="store_true",
                        help="Run 30 s of Normal traffic before the single-JVM ASR-02 pair.")
    args = parser.parse_args(argv)
    if args.steady_state and (args.backends != [1] or args.bursts != 1 or not args.regular_clients):
        parser.error("--steady-state requires --backends 1, --bursts 1 and regular clients")
    if args.warm_regular and not args.request_timing:
        parser.error("--warm-regular requires --request-timing")
    layout = None
    if args.isolate:
        import psutil
        cpus = psutil.Process().cpu_affinity()
        if not args.regular_clients or len(cpus) < 8:
            parser.error("--isolate requires regular clients and at least eight logical CPUs")
        split = len(cpus) // 2
        layout = {"backend": cpus[:split], "hot": cpus[split:-2], "regular": cpus[-2:]}
    if args.request_timing and not args.regular_clients:
        parser.error("--request-timing requires regular clients")
    admission = {}
    if args.per_trip is not None:
        if args.per_trip < 1:
            parser.error("--per-trip must be positive.")
        admission["max-in-flight-per-trip"] = args.per_trip
    if args.wait_ms is not None:
        if args.wait_ms < 0:
            parser.error("--wait-ms cannot be negative.")
        admission["admission-wait-ms"] = args.wait_ms
    if args.max_waiting is not None:
        if args.max_waiting < 0:
            parser.error("--max-waiting cannot be negative.")
        admission["max-waiting"] = args.max_waiting
    if args.regular_clients < 0 or args.regular_clients + args.clients > 256:
        parser.error("Combined client count must not exceed 256; regular clients must be non-negative.")
    if not args.jar.is_file():
        parser.error("Build or provide an executable BusBooking JAR.")
    if args.request_timing:
        with ZipFile(args.jar) as jar:
            resource = "BOOT-INF/classes/com/example/busbooking/platform/internal/config/RequestTimingConfig.class"
            if resource not in jar.namelist():
                parser.error("JAR lacks the request-timing profile")
    if not 1 <= args.clients <= 256 or not 1 <= args.pg_port <= 65535:
        parser.error("Clients must be 1–256 and the PostgreSQL port must be valid.")
    if not os.environ.get("PGPASSWORD"):
        parser.error("Set PGPASSWORD for the local scratch PostgreSQL cluster.")
    admin = dict(host="127.0.0.1", port=args.pg_port, dbname="postgres",
                 user=args.pg_user, password=os.environ["PGPASSWORD"])
    args.output.mkdir(parents=True, exist_ok=False)
    summary = {
        "jar_sha256": digest(args.jar),
        "clients": args.clients,
        "regular_clients": args.regular_clients,
        "retry": args.retry,
        "admission_overrides": admission,
        "cpu_layout": layout,
        "profiles": ["request-timing"] if args.request_timing else [],
        "warm_regular": args.warm_regular,
        "steady_state": args.steady_state,
        "capacity": CAPACITY,
        "dispatch": "round robin to loopback HTTP ports",
        "runs": {},
    }
    for count in dict.fromkeys(args.backends):
        summary["runs"][str(count)] = scenario(
            args.jar.resolve(), args.output / f"{count}-backend", admin, args.clients, count, args.bursts, admission,
            retry=args.retry, regular=args.regular_clients, layout=layout, timing=args.request_timing, warm_regular=args.warm_regular,
            steady_state=args.steady_state,
        )
        if digest(args.jar) != summary["jar_sha256"]:
            raise RuntimeError("JAR changed during measurement. Repeat with a fixed build.")
        save(args.output / "summary.json", summary)
    return 0 if all(run["pass"] for run in summary["runs"].values()) else 1


if __name__ == "__main__":
    raise SystemExit(main())
