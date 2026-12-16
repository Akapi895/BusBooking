"""Compare local BusBooking JVMs on the same 40-seat burst."""

import argparse
import base64
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack, contextmanager
import os
from pathlib import Path
import random
import re
import secrets
import socket
import subprocess
from threading import Barrier
import time

import psutil
import psycopg
from psycopg import sql
import requests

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
def backend(jar, dsn, key, log_path, admission, management_port=0, *, cpu_ids=None):
    port = free_port()
    while port == management_port:
        port = free_port()
    url = f"http://127.0.0.1:{port}"
    inherited_prefixes = (
        "SPRING_", "SERVER_", "DB_", "JWT_", "EMAIL_", "OTP_", "SMTP_", "AUTH_",
        "BOOKING_", "MANAGEMENT_", "BOOTSTRAP_", "AUDIT_", "CATALOGUE_", "DISCOVERY_",
        "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS",
    )
    env = {name: value for name, value in os.environ.items() if not name.startswith(inherited_prefixes)}
    env.update(
        SPRING_PROFILES_ACTIVE="dev",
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
        deadline = time.monotonic() + 75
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


def send_burst(urls, users, trips, key, hot_count, retry):
    """The first hot_count clients target one trip. Regular requests arrive over one second."""
    started = []
    gate = Barrier(len(users), action=lambda: started.append(time.perf_counter()), timeout=20)
    rng = random.Random(42)
    jitters = [rng.random() / 2 for _ in users]

    def submit(index, user_id):
        address = urls[index % len(urls)]
        trip_id = trips[index]
        payload = {
            "tripId": trip_id, "passengerName": f"Hotspot Rider {index + 1}",
            "passengerPhone": "0901234567", "quantity": 1,
        }
        headers = {"Authorization": "Bearer " + jwt(user_id, key), "Idempotency-Key": f"burst-{trip_id}-{index}"}
        with requests.Session() as client:
            client.trust_env = False
            gate.wait()
            if index >= hot_count:
                due = started[0] + (index - hot_count) / (len(users) - hot_count)
                time.sleep(max(0, due - time.perf_counter()))
            result = hold(client, address, payload, headers, retry, jitters[index])
            result["finished"] -= started[0]
            result["trip_id"] = trip_id
            return result

    with ThreadPoolExecutor(max_workers=len(users)) as pool:
        futures = [pool.submit(submit, index, user_id) for index, user_id in enumerate(users)]
        return [future.result() for future in futures]


def summarize(rows, elapsed, available, persisted_ids, capacity=CAPACITY):
    acknowledged = [booking_id for status, _, booking_id, _ in rows if status == 201]
    unexpected = Counter((status, error) for status, error, _, _ in rows
                         if status != 201 and (status, error) not in EXPECTED_REJECTIONS)
    latencies = [ms for _, _, _, ms in rows]
    consistent = (
        bool(persisted_ids)
        and 0 <= available <= capacity
        and len(acknowledged) == len(set(acknowledged))
        and set(acknowledged) == set(persisted_ids)
        and len(persisted_ids) + available == capacity
    )
    return {
        "status_counts": dict(Counter(str(status) for status, _, _, _ in rows)),
        "p95_ms": round(percentile(latencies, 0.95), 2),
        "p99_ms": round(percentile(latencies, 0.99), 2),
        "bookings_per_second": round(len(acknowledged) / elapsed, 2),
        "elapsed_seconds": round(elapsed, 3),
        "held_bookings": len(persisted_ids),
        "available_seats": available,
        "unexpected_responses": {f"{code} {error}": count for (code, error), count in unexpected.items()},
        "pass": consistent and not unexpected,
    }


def group_report(connection, results):
    trips = sorted({item["trip_id"] for item in results})
    inventory = dict(connection.execute(
        "SELECT id, available_seats FROM trips WHERE id = ANY(%s)", (trips,)))
    bookings = connection.execute("""
        SELECT b.id, b.trip_id, b.quantity, i.booking_id FROM bookings b
        LEFT JOIN booking_idempotency i ON i.booking_id = b.id AND i.user_id = b.user_id
        WHERE b.trip_id = ANY(%s) AND b.status IN ('HELD', 'CONFIRMED')
        """, (trips,)).fetchall()
    by_trip = Counter(row[1] for row in bookings)
    pairs = {(bid, trip) for bid, trip, _, _ in bookings}
    rows = [item["row"] for item in results]
    report = summarize(rows, max(item["finished"] for item in results),
                       sum(inventory.values()), [b[0] for b in bookings], CAPACITY * len(trips))
    report["pass"] &= (
        len(inventory) == len(trips)
        and all(by_trip[trip] + seats == CAPACITY and seats >= 0 for trip, seats in inventory.items())
        and all(qty == 1 and linked == bid for bid, _, qty, linked in bookings)
        and all((item["row"][2], item["trip_id"]) in pairs for item in results if item["row"][0] == 201)
    )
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
        control = report["regular_alone"]["p95_ms"]
        mixed = report["regular_mixed"]["p95_ms"]
        report["regular_p95_growth_pct"] = round(100 * (mixed / control - 1), 2) if control else None
        # A correct inventory is a separate outcome from the isolation SLO.
        report["regular_p95_within_budget"] = control > 0 and mixed <= min(500, control * 1.2)


def scenario(jar, root, admin, clients, backend_count, bursts, admission, *, retry=False, regular=0):
    root.mkdir()
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    with scratch_database(admin) as dsn, ExitStack() as processes:
        ports = [free_port()]
        urls = [processes.enter_context(backend(jar, dsn, key, root / "backend-1.log", admission, ports[0]))]
        runtime = FixtureRuntime(root, dsn, clients + regular)
        runtime.config["fixture"]["trips"] = max(100, bursts * (1 + 2 * regular))
        fixture = Fixtures(runtime).prepare(snapshot=False)
        for index in range(2, backend_count + 1):
            ports.append(free_port())
            urls.append(processes.enter_context(backend(jar, dsn, key, root / f"backend-{index}.log", admission, ports[-1])))
        results = []
        trips = iter(trip["id"] for trip in fixture["trips"])
        users = fixture["users"]
        for _ in range(bursts):
            hot_id = next(trips)
            if regular:
                control = send_burst(urls, users[clients:], [next(trips) for _ in range(regular)], key, 0, retry)
                with runtime.connect() as connection:
                    isolated = group_report(connection, control)
            before = backend_counters(ports)
            targets = [hot_id] * clients + [next(trips) for _ in range(regular)]
            outcomes = send_burst(urls, users, targets, key, clients, retry)
            with runtime.connect() as connection:
                report = group_report(connection, outcomes[:clients])
                if regular:
                    report["regular_alone"] = isolated
                    report["regular_mixed"] = group_report(connection, outcomes[clients:])
                    report["pass"] &= isolated["pass"] and report["regular_mixed"]["pass"]
            report_diagnostics(report, backend_counters(ports) - before)
            busy = sum((item["first"] == 503) + (item["retried"] and item["row"][0] == 503)
                       for item in outcomes)
            report["unattributed_503"] = busy - sum(report["rejections"].values())
            results.append(report)
        if bursts == 1:
            return results[0]
        return {"pass": all(run["pass"] for run in results), "bursts": results}


def main():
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
    args = parser.parse_args()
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
        "capacity": CAPACITY,
        "dispatch": "round robin to loopback HTTP ports",
        "runs": {},
    }
    for count in dict.fromkeys(args.backends):
        summary["runs"][str(count)] = scenario(
            args.jar.resolve(), args.output / f"{count}-backend", admin, args.clients, count, args.bursts, admission,
            retry=args.retry, regular=args.regular_clients,
        )
        save(args.output / "summary.json", summary)
    return 0 if all(run["pass"] for run in summary["runs"].values()) else 1


if __name__ == "__main__":
    raise SystemExit(main())
