"""Run paired Phase 1 and Phase 2 performance tests on fresh local PostgreSQL databases."""

import argparse
import asyncio
import base64
from collections import Counter, defaultdict
from contextlib import ExitStack, nullcontext
from dataclasses import dataclass
from datetime import datetime, timedelta
import hashlib
import json
from pathlib import Path
import platform
import secrets
import subprocess
import sys
from time import perf_counter

import aiohttp
from aiohttp.payload import JsonPayload
import psutil

from build_kit import JARS, MANIFEST, PHASES, ROOT, verify
from environment import CAPACITY, JVM_ARGS, LOCATION_COUNT, PRICE, ROUTES, VIETNAM, backend, database, reconcile, seed

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from bbtest.scenarios import PAIRED_PROFILES, paired_scenario
from bbtest.common import digest, jwt, percentile, save, slot_permutation, slot_trip_index


PROFILES = {"read": (50, 0), "write": (0, 10), "normal": (50, 1), "high": (200, 10),
            "peak": (500, 10), "soak": (50, 10), "hotspot": (0, 0)}
READ_MIX = ("locations", "detail", "pair", "origin", "destination")
PENDING_LIMIT = 2000
TIMEOUT_SECONDS = 15
LATE_MS = 100
MAX_LATE_RATIO = .01


class InvalidResponse(Exception):
    retry_after = None


def points(values):
    return {"count": len(values), "p50_ms": percentile(values, .5),
            "p95_ms": percentile(values, .95), "p99_ms": percentile(values, .99)}


@dataclass
class Dispatch:
    due: float
    prepared: float | None = None
    sent: float | None = None
    received: float | None = None
    status: int | None = None
    reused: bool = False


class TimedBooking(JsonPayload):
    """Timestamp the local transport handoff, not the earlier header callback."""

    def __init__(self, body, timing):
        super().__init__(body)
        self.timing = timing

    async def write_with_length(self, writer, content_length):
        self.timing.prepared = perf_counter()
        await super().write_with_length(writer, content_length)
        self.timing.sent = perf_counter()


async def record_reuse(session, context, params):
    if context.trace_request_ctx is not None:
        context.trace_request_ctx.reused = True


async def request(client, method, path, expected, *, sample=None, timing=None, **kwargs):
    if sample is not None:
        action = "read" if method == "GET" else "create"
        if path.endswith("/confirm"):
            action = "confirm"
        sample.http_calls[action] += 1
    if timing is not None:
        kwargs["trace_request_ctx"] = timing
        kwargs["data"] = TimedBooking(kwargs.pop("json"), timing)
    async with client.request(method, path, allow_redirects=False, **kwargs) as response:
        if timing is not None:
            timing.received = perf_counter()
            timing.status = response.status
        try:
            body = await response.json()
        except (aiohttp.ContentTypeError, ValueError):
            body = None
        if sample is not None:
            sample.http_status[response.status] += 1
            if perf_counter() < sample.deadline:
                sample.http_in_window += 1
        if response.status != expected:
            error = body.get("error", "") if isinstance(body, dict) else ""
            failure = InvalidResponse(response.status, error)
            retry_after = response.headers.get("Retry-After")
            if response.status == 503 and error == "SERVICE_UNAVAILABLE" and retry_after in ("1", "2", "3"):
                failure.retry_after = int(retry_after)
            raise failure
        return body


async def book(client, phase, trip, user, token, key, hotspot, sample, *, due, timing=None):
    headers = {"Authorization": f"Bearer {token}"}
    if phase == "phase2":
        headers["Idempotency-Key"] = key
    try:
        item = await request(client, "POST", "/api/bookings", 201, sample=sample, timing=timing, headers=headers, json={
            "tripId": trip.id, "quantity": 1, "passengerName": "Benchmark Rider", "passengerPhone": "0901234567",
        })
    except InvalidResponse as failure:
        if hotspot and failure.args == (409, "INSUFFICIENT_SEATS"):
            return "sold_out", None
        raise
    state = "CONFIRMED" if phase == "phase1" else "HELD"
    if not booking_matches(item, trip.id, state):
        raise InvalidResponse("booking_contract", state)
    booking_id = item["id"]
    if phase == "phase2":
        # A successful hold ends at the validated HELD response. Keep the original due
        # time across retries. The confirmation may subsequently fail independently.
        held = perf_counter()
        sample.hold_ms.append((held - due) * 1000)
        try:
            item = await request(client, "POST", f"/api/bookings/{booking_id}/confirm", 200,
                                 sample=sample, headers=headers)
        except InvalidResponse as failure:
            failure.retry_after = None  # Only an explicit rejection of the initial booking may be retried.
            raise
        if not booking_matches(item, trip.id, "CONFIRMED") or item["id"] != booking_id:
            raise InvalidResponse("booking_contract", "CONFIRMED")
        sample.confirm_ms.append((perf_counter() - held) * 1000)
    return "success", (booking_id, user, trip.id, key if phase == "phase2" else None)


def booking_matches(item, trip_id, status):
    return isinstance(item, dict) and isinstance(item.get("id"), int) and all((
        item.get("tripId") == trip_id, item.get("status") == status,
        item.get("quantity") == 1, item.get("totalAmount") == PRICE,
    ))


async def read(client, kind, trip, expected_search, sample=None):
    if kind == "detail":
        item = await request(client, "GET", f"/api/trips/{trip.id}", 200, sample=sample)
        if not isinstance(item, dict) or item.get("id") != trip.id:
            raise InvalidResponse("trip_contract", "detail")
        return [item]
    if kind == "locations":
        result = await request(client, "GET", "/api/locations", 200, sample=sample)
        if (not isinstance(result, list) or len(result) != LOCATION_COUNT
                or any(not isinstance(item, dict) or not item.get("name", "").startswith("Benchmark Station ")
                       for item in result)):
            raise InvalidResponse("location_contract", "locations")
        return result
    origin = trip.origin if kind != "destination" else None
    destination = trip.destination if kind != "origin" else None
    params = {"departureDate": trip.date}
    if origin is not None:
        params["originId"] = origin
    if destination is not None:
        params["destinationId"] = destination
    result = await request(client, "GET", "/api/trips", 200, params=params, sample=sample)
    match = expected_search[origin, destination, trip.date]
    if (not isinstance(result, list) or len(result) != len(match)
            or any(not isinstance(item, dict) for item in result)
            or {item.get("id") for item in result} != match):
        raise InvalidResponse("trip_contract", "search_ids")
    return result


def search_index(trips):
    expected = defaultdict(set)
    for trip in trips:
        for origin, destination in ((trip.origin, trip.destination), (trip.origin, None), (None, trip.destination)):
            expected[origin, destination, trip.date].add(trip.id)
    return expected


def validate_trip(item, trip):
    expected = {
        "departureTime": trip.departure.isoformat(),
        "arrivalTime": (trip.departure + timedelta(hours=2)).isoformat(),
        "availableSeats": CAPACITY, "price": PRICE, "status": "SCHEDULED",
    }
    for field, value in expected.items():
        if item.get(field) != value:
            raise ValueError(f"Trip {trip.id} {field}: expected {value}, got {item.get(field)}")


async def preflight(url, trips):
    by_id = {trip.id: trip for trip in trips}
    index = search_index(trips)
    # Include every route, both sides of midnight, and the last (possibly partial) day.
    probes = {0, len(trips) - 1, 5 * ROUTES, 6 * ROUTES}
    probes.update(range(min(ROUTES, len(trips))))
    checked = set()
    async with aiohttp.ClientSession(base_url=url, timeout=aiohttp.ClientTimeout(total=TIMEOUT_SECONDS)) as client:
        locations = await read(client, "locations", trips[0], index)
        for position in sorted(probes):
            if position >= len(trips):
                continue
            trip = trips[position]
            for kind in ("detail", "pair", "origin", "destination"):
                rows = await read(client, kind, trip, index)
                for item in rows:
                    validate_trip(item, by_id[item["id"]])
                    checked.add(item["id"])
    return dict(locations=sorted((item["id"], item["name"]) for item in locations),
                checked_trips=sorted(checked), dates=sorted({by_id[i].date for i in checked}))


async def warm_connections(client, count):
    async def probe():
        async with client.get("/api/locations", allow_redirects=False) as response:
            if response.status != 200:
                raise InvalidResponse(response.status, "prewarm")
            await response.read()

    await asyncio.gather(*(probe() for _ in range(count)))


class Sample:
    def __init__(self, deadline=float("inf"), *, group=None):
        self.deadline = deadline
        self.http_calls = Counter()
        self.http_status = Counter()
        self.http_in_window = 0
        self.plan = hashlib.sha256()
        self.started = 0
        self.latencies = defaultdict(list)
        self.all_latencies = defaultdict(list)
        self.errors = Counter()
        self.lag = []
        self.group = group
        self.dispatch = []
        self.first_attempt = []
        self.confirmed = []
        self.hold_ms = []
        self.confirm_ms = []
        self.successful_in_window = 0
        self.retries = Counter()

    def summary(self, offered, seconds, stopped):
        counts = {name: points(samples) for name, samples in self.latencies.items()}
        all_counts = {name: points(samples) for name, samples in self.all_latencies.items()}
        successes = sum(row["count"] for name, row in counts.items() if name != "sold_out")
        sold_out = len(self.latencies.get("sold_out", ()))
        late = sum(lag > LATE_MS for lag in self.lag)
        report = dict(offered=offered, started=self.started, success=successes, sold_out=sold_out,
                    schedule_sha256=self.plan.hexdigest(), seconds=seconds,
                    business_throughput_ops_s=self.successful_in_window / seconds,
                    http_throughput_rps=self.http_in_window / seconds,
                    http_started=self.http_calls.total(), http_completed=self.http_status.total(),
                    http_completed_in_window=self.http_in_window, http_status=dict(self.http_status),
                    http_calls=dict(self.http_calls),
                    successful_in_window=self.successful_in_window,
                    successful_operations_per_second=self.successful_in_window / seconds,
                    errors=dict(self.errors), retries_after_initial_503=dict(self.retries),
                    error_ratio=sum(self.errors.values()) / max(1, self.started),
                    latency=counts, latency_all=all_counts,
                    scheduler_lag=points(self.lag), late_over_100ms=late, stopped=stopped,
                    generator_valid=not stopped and self.started == offered == len(self.lag)
                    and sum(len(v) for v in self.all_latencies.values()) == self.started
                    and successes + sold_out + self.errors.total() == self.started
                    and late / max(1, self.started) <= MAX_LATE_RATIO)
        if self.hold_ms:
            report["hold_latency"] = points(self.hold_ms)
            report["confirm_latency"] = points(self.confirm_ms)
            if self.group == "hot" and len(self.hold_ms) == CAPACITY:
                report["all_seats_held_ms"] = max(self.hold_ms)
        if self.group:
            sent = [d.sent for d in self.dispatch if d.sent is not None]
            span = (max(sent) - min(sent)) * 1000 if sent else None
            lag = [(d.sent - d.due) * 1000 for d in self.dispatch if d.sent is not None]
            delayed = sum(ms > LATE_MS for ms in lag)
            reused = sum(d.reused for d in self.dispatch)
            status = Counter(d.status for d in self.dispatch if d.status is not None)
            report.update(group=self.group, dispatch_lag=points(lag), dispatch_span_ms=span,
                          dispatch_late_over_100ms=delayed, reused_connections=reused,
                          prepare_lag=points([(d.prepared - d.due) * 1000 for d in self.dispatch if d.prepared is not None]),
                          response_headers=points([(d.received - d.due) * 1000 for d in self.dispatch if d.received is not None]),
                          first_http_status=dict(status), latency_first_attempt=points(self.first_attempt),
                          unexpected_regular_503=status[503] if self.group == "regular" else 0)
            report["generator_valid"] &= (len(sent) == offered == len(self.first_attempt) == reused
                                          and delayed <= MAX_LATE_RATIO * offered
                                          and (self.group != "hot" or (span is not None and span <= LATE_MS)))
        return report


def rates(profile, smoke):
    read_rate, booking_rate = PROFILES[profile]
    if smoke:
        return min(read_rate, 5), min(booking_rate, 1)
    return read_rate, booking_rate


async def wait_until(due):
    while (remaining := due - perf_counter()) > 0:
        await asyncio.sleep(remaining)


async def workload(url, phase, profile, users, trips, key, args, *, control=False, measure_hook=None):
    read_rate, booking_rate = rates(profile, args.smoke)
    # The 100 routes alternate between pools. Search results stay comparable when write-only trips sell out.
    read_trips, write_trips = trips[::2], trips[1::2]
    expected_search = search_index(read_trips)
    tokens = [jwt(user, key) for user in users]
    permutation = slot_permutation(len(write_trips) * CAPACITY, 27)
    timeout = aiohttp.ClientTimeout(total=TIMEOUT_SECONDS)
    traces = []
    if profile == "hotspot":
        trace = aiohttp.TraceConfig()
        trace.on_connection_reuseconn.append(record_reuse)
        traces.append(trace)
    async with aiohttp.ClientSession(base_url=url, timeout=timeout, connector=aiohttp.TCPConnector(limit=0),
                                     trace_configs=traces) as client:
        async def issue(sample, kind, index, start_time, offset, *, target=None, hot=False):
            start = perf_counter()
            sample.started += 1
            due = start_time + offset
            sample.lag.append(max(0, (start - due) * 1000))
            timing = Dispatch(due) if sample.group else None
            if timing is not None:
                sample.dispatch.append(timing)
            outcome = "success"
            try:
                if kind == "booking":
                    trip = target or write_trips[slot_trip_index(index, len(write_trips), CAPACITY, permutation)]
                    user = index % len(users)
                    sample.plan.update(f"{offset}|{kind}|{users[user]}|{trip.id}|pc-{index}\n".encode())
                    params = (client, phase, trip, users[user], tokens[user], f"pc-{index}", hot, sample)
                    try:
                        try:
                            outcome, acknowledgement = await book(*params, due=due, timing=timing)
                        finally:
                            if timing is not None:
                                sample.first_attempt.append((perf_counter() - due) * 1000)
                    except InvalidResponse as failure:
                        if phase != "phase2" or profile != "hotspot" or not failure.retry_after:
                            raise
                        sample.retries["attempted"] += 1
                        # Reproducible 0–500 ms jitter within the UI's retry range.
                        await wait_until(perf_counter() + failure.retry_after + (index * 137 % 500) / 1000)
                        try:
                            outcome, acknowledgement = await book(*params, due=due)
                        except (InvalidResponse, aiohttp.ClientError, TimeoutError):
                            sample.retries["error"] += 1
                            raise
                        sample.retries[outcome] += 1
                    if acknowledgement:
                        sample.confirmed.append(acknowledgement)
                else:
                    trip = read_trips[(index * 7919) % len(read_trips)]
                    sample.plan.update(f"{offset}|{kind}|{trip.id}|{trip.origin}|{trip.destination}|{trip.date}\n".encode())
                    await read(client, kind, trip, expected_search, sample)
            except InvalidResponse as failure:
                outcome = "error"
                sample.errors[f"{kind}:{failure.args[0]}:{failure.args[1]}"] += 1
            except (aiohttp.ClientError, TimeoutError) as failure:
                outcome = "error"
                sample.errors[f"{kind}:{type(failure).__name__}"] += 1
            finished = perf_counter()
            elapsed = (finished - due) * 1000
            sample.all_latencies[kind].append(elapsed)
            if outcome != "error":
                sample.latencies[kind if outcome == "success" else outcome].append(elapsed)
            if outcome == "success" and finished < sample.deadline:
                sample.successful_in_window += 1

        if profile == "hotspot":
            regular, hot = Sample(group="regular"), Sample(group="hot")
            # Both fresh JVMs receive the same untimed, read-only preparation.
            await warm_connections(client, args.hot_clients + args.regular_clients)
            gate = asyncio.Event()

            async def participant(sample, index, offset, trip):
                await gate.wait()
                await wait_until(start + offset)
                await issue(sample, "booking", index, start, offset, target=trip, hot=sample is hot)
                return perf_counter()

            async with asyncio.TaskGroup() as tasks:
                normal_tasks = [tasks.create_task(participant(regular, args.hot_clients + i,
                                i / args.regular_clients, write_trips[1 + i])) for i in range(args.regular_clients)]
                if not control:
                    hot_tasks = [tasks.create_task(participant(hot, i, 0, write_trips[0]))
                                 for i in range(args.hot_clients)]
                await asyncio.sleep(0)  # Let all participants reach the gate before starting the clock.
                start = perf_counter()
                gate.set()

            def summarize(sample, group):
                return sample.summary(len(group), max(task.result() for task in group) - start, False)

            regular_report = summarize(regular, normal_tasks)
            if control:
                return regular_report, regular.confirmed
            report = summarize(hot, hot_tasks)
            report.update(filled=len(hot.confirmed) == CAPACITY, regular_during_hotspot=regular_report)
            return report, regular.confirmed + hot.confirmed

        async def window(seconds, read_offset, booking_offset):
            pending = set()
            reads, bookings = read_rate * seconds, booking_rate * seconds
            start = perf_counter()
            sample = Sample(start + seconds)
            i = j = 0
            stopped = False
            while i < reads or j < bookings:
                if j == bookings or (i < reads and i * booking_rate <= j * read_rate):
                    index, offset = read_offset + i, i / read_rate
                    kind = READ_MIX[index % len(READ_MIX)]
                    i += 1
                else:
                    kind, index, offset = "booking", booking_offset + j, j / booking_rate
                    j += 1
                await asyncio.sleep(max(0, start + offset - perf_counter()))
                await wait_until(start + offset)
                if len(pending) >= PENDING_LIMIT:
                    stopped = True
                    break
                task = asyncio.create_task(issue(sample, kind, index, start, offset))
                pending.add(task)
                task.add_done_callback(pending.discard)
            await asyncio.gather(*pending)
            await asyncio.sleep(max(0, start + seconds - perf_counter()))
            return sample, sample.summary(reads + bookings, seconds, stopped)

        warmup, warmup_report = await window(args.warmup, 0, 0) if args.warmup else (None, None)
        async with measure_hook() if measure_hook else nullcontext():
            sample, report = await window(measurement_seconds(profile, args), args.warmup * read_rate,
                                          args.warmup * booking_rate)
        if warmup is not None:
            report["warmup"] = warmup_report
            return report, warmup.confirmed + sample.confirmed
        return report, sample.confirmed


def measurement_seconds(profile, args):
    return args.seconds if args.seconds is not None else (3600 if profile == "soak" else 120)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for phase in PHASES:
        parser.add_argument(f"--{phase}-jar", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--pg-user", default="busbooking_test")
    parser.add_argument("--profile", choices=PROFILES, nargs="+", default=None)
    parser.add_argument("--rounds", type=int, default=3)
    parser.add_argument("--warmup", type=int, default=30)
    parser.add_argument("--seconds", type=int, help="Override the measured window (120s, or 3600s for soak).")
    parser.add_argument("--trips", type=int, default=50_000)
    parser.add_argument("--users", type=int, default=10_000)
    parser.add_argument("--hot-clients", type=int, default=160)
    parser.add_argument("--regular-clients", type=int, default=20)
    parser.add_argument("--startup-seconds", type=int, default=600)
    parser.add_argument("--client-cpus", type=int, default=0, help="Reserve this many affinity CPUs for the generator.")
    parser.add_argument("--smoke", action="store_true", help="Prepare a small fixture and verify read, booking and hotspot.")
    args = parser.parse_args()
    args.profile = args.profile or (["normal", "hotspot"] if args.smoke else ["normal", "high", "peak", "hotspot"])
    if args.smoke:
        args.rounds, args.warmup, args.seconds = 1, 1, 3
        args.trips, args.users, args.hot_clients, args.regular_clients = 200, 60, 45, 5
    if (min(args.rounds, args.startup_seconds, args.users) < 1 or args.trips < 2
            or (args.seconds is not None and args.seconds < 1)
            or args.warmup < 0 or not 1 <= args.pg_port <= 65535
            or len(args.profile) != len(set(args.profile))
            or ("hotspot" in args.profile and (args.regular_clients < 1 or args.hot_clients <= CAPACITY
                or args.hot_clients + args.regular_clients > args.users
                or 1 + args.regular_clients > args.trips // 2))):
        parser.error("Check positive settings, unique profiles and enough distinct hotspot users and trips.")
    if any(rates(p, args.smoke)[1] * (args.warmup + measurement_seconds(p, args)) > args.trips // 2 * CAPACITY
           for p in args.profile):
        parser.error("The write fixture has fewer seats than the scheduled bookings.")
    kit = verify(ROOT) if (ROOT / MANIFEST).is_file() else None
    jars = {phase: getattr(args, phase + "_jar") for phase in PHASES}
    if kit and not any(jars.values()):
        jars = {phase: ROOT / name for phase, name in JARS.items()}
    if not all(jars.values()):
        parser.error("Provide --phase1-jar and --phase2-jar or use the extracted performance comparison kit.")
    jars = {phase: path.resolve() for phase, path in jars.items()}
    hashes = {phase: digest(jar) for phase, jar in jars.items()}
    if kit and any(hashes[p] != kit["sha256"][JARS[p]] for p in PHASES):
        parser.error("The JARs do not match their phases in the kit manifest.")
    if len(set(hashes.values())) != len(jars):
        parser.error("Provide distinct Phase 1 and Phase 2 JARs.")
    client = psutil.Process()
    affinity = client.cpu_affinity() if args.client_cpus else []
    if args.client_cpus and not 0 < args.client_cpus < len(affinity):
        parser.error("Leave at least one affinity CPU to the backend.")
    server_cpus = affinity[:-args.client_cpus] if affinity else []
    first_day = datetime.now(VIETNAM).date() + timedelta(days=30)
    args.output.mkdir(parents=True, exist_ok=False)
    java = subprocess.run(["java", "-version"], capture_output=True, text=True, check=True)
    settings = {name: value for name, value in vars(args).items() if name not in ("output", "phase1_jar", "phase2_jar")}
    identity_files = [Path(__file__), Path(__file__).with_name("environment.py"),
                      Path(__file__).with_name("requirements.txt"),
                      ROOT / "load-tests/scripts/bbtest/scenarios.py",
                      Path(__file__).resolve().parents[1] / "scripts" / "bbtest" / "common.py"]
    scenarios = {}
    for profile in args.profile:
        if profile == "hotspot":
            scenarios[profile] = dict(hot_clients=args.hot_clients, regular_clients=args.regular_clients,
                                      prewarm_requests=args.hot_clients + args.regular_clients, seats=CAPACITY,
                                      retry_limit={"phase1": None, "phase2": 1}, max_dispatch_span_ms=LATE_MS)
        else:
            reads, bookings = rates(profile, args.smoke)
            scenarios[profile] = dict(reads_per_second=reads, bookings_per_second=bookings,
                                      warmup_seconds=args.warmup, measure_seconds=measurement_seconds(profile, args),
                                      read_mix=READ_MIX)
        scenarios[profile]["scenario"] = paired_scenario(profile)
    save(args.output / "environment.json", dict(harness={file.name: digest(file) for file in identity_files},
         kit=kit, late_ms=LATE_MS, max_late_ratio=MAX_LATE_RATIO,
         jar_sha256=hashes, settings=settings, platform=platform.platform(), python=platform.python_version(),
         java=java.stderr.strip(), jvm_args=JVM_ARGS, cpu_count=psutil.cpu_count(), server_cpus=server_cpus,
         memory_bytes=psutil.virtual_memory().total, first_departure_date=str(first_day), scenarios=scenarios))

    def start_backend(phase, db, log):
        if digest(jars[phase]) != hashes[phase]:
            raise RuntimeError(f"{phase} JAR changed since startup")
        return backend(jars[phase], db, key, log, args.startup_seconds, server_cpus, phase=phase)

    def clone(phase):
        return database(args.pg_port, args.pg_user, templates[phase]["dbname"])

    async def prepare(phase, db):
        folder = args.output / "preflight" / phase
        folder.mkdir(parents=True)
        async with start_backend(phase, db, folder / "migration.log"):
            pass
        users, trips = seed(db, args.users, args.trips, first_day, phase)
        with clone(phase) as (check_db, _):
            async with start_backend(phase, check_db, folder / "backend.log") as url:
                evidence = await preflight(url, trips)
        manifest = json.dumps([users, [vars(t) for t in trips]], default=str, sort_keys=True).encode()
        evidence["fixture_sha256"] = hashlib.sha256(manifest).hexdigest()
        return users, trips, evidence

    async def measure(folder, phase, profile, control=False):
        folder.mkdir(parents=True, exist_ok=True)
        with clone(phase) as (db, pg_version):
            async with start_backend(phase, db, folder / "backend.log") as url:
                if affinity:
                    client.cpu_affinity(affinity[-args.client_cpus:])
                try:
                    report, ack = await workload(url, phase, profile, users, trips, key, args, control=control)
                finally:
                    if affinity:
                        client.cpu_affinity(affinity)
            oracle = reconcile(db, ack, phase, {trip.id for trip in trips})
        report.update(scenario=paired_scenario(profile), phase=phase, profile=profile, postgres_version=pg_version, oracle=oracle)
        report["clean_run"] = oracle["passed"] and valid_sample(report) and report.get("filled", True)
        if "warmup" in report:
            report["clean_run"] &= valid_sample(report["warmup"])
        return report

    runs, pairs, templates = [], [], {}
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    with ExitStack() as stack:
        checks = {"passed": False, "phases": {}}
        try:
            for phase in PHASES:
                db, _ = stack.enter_context(database(args.pg_port, args.pg_user))
                templates[phase] = db
                users, trips, evidence = asyncio.run(prepare(phase, db))
                checks["phases"][phase] = evidence
            if checks["phases"]["phase1"] != checks["phases"]["phase2"]:
                raise ValueError("Different logical fixture or API results across phases")
            checks["passed"] = True
        except Exception as error:
            checks["failure"] = {"phase": phase, "reason": str(error)}
            raise
        finally:
            save(args.output / "preflight.json", checks)
        print("API preflight passed", flush=True)

        for number in range(1, args.rounds + 1):
            for profile in args.profile:
                schedules = {}
                for phase in PHASES if number % 2 else reversed(PHASES):
                    folder = args.output / f"round-{number}" / profile / phase
                    if profile == "hotspot":
                        control = asyncio.run(measure(folder / "control", phase, profile, control=True))
                        save(folder / "control" / "summary.json", control)
                    report = asyncio.run(measure(folder, phase, profile))
                    report["round"] = number
                    if profile == "hotspot":
                        regular = report["regular_during_hotspot"]
                        matched = control["schedule_sha256"] == regular["schedule_sha256"]
                        report.update(regular_alone=control, regular_schedule_match=matched)
                        report["clean_run"] &= control["clean_run"] and valid_sample(regular) and matched
                    schedules[phase] = schedule_signatures(report)
                    runs.append(report)
                    save(folder / "summary.json", report)
                    print(number, profile, phase, "clean" if report["clean_run"] else "check summary", flush=True)
                matched = schedules["phase1"] == schedules["phase2"]
                pairs.append(dict(scenario=paired_scenario(profile), round=number, profile=profile, schedule_match=matched,
                                  comparable=matched and all(r["clean_run"] for r in runs[-2:])))
                save(args.output / "comparison.json", dict(runs=runs, pairs=pairs))
    return 0 if all(p["comparable"] for p in pairs) else 1


def valid_sample(sample):
    return sample["generator_valid"] and not sample["errors"] and not sample.get("unexpected_regular_503")


def schedule_signatures(report):
    groups = {"measure": report}
    for name in ("warmup", "regular_alone", "regular_during_hotspot"):
        if name in report:
            groups[name] = report[name]
    if "journey" in report:
        groups["journey"] = report["journey"]
    return {name: (group["schedule_sha256"], group["offered"], group["started"]) for name, group in groups.items()}


if __name__ == "__main__":
    sys.exit(main())
