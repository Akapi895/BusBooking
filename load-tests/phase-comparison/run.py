"""Run paired Phase 1 and Phase 2 performance tests on fresh local PostgreSQL databases."""

import argparse
import asyncio
import base64
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from pathlib import Path
import platform
import secrets
import subprocess
import sys
from time import perf_counter
from zoneinfo import ZoneInfo

import aiohttp
import psutil

from environment import CAPACITY, JVM_ARGS, LOCATION_COUNT, PRICE, backend, database, reconcile, seed

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from bbtest.common import digest, jwt, percentile, save, slot_permutation, slot_trip_index


PROFILES = {"read": (50, 0), "write": (0, 10), "normal": (50, 1), "high": (200, 10),
            "peak": (500, 10), "soak": (50, 10), "hotspot": (0, 0)}
READ_MIX = ("locations", "detail", "pair", "origin", "destination")
PHASES = ("phase1", "phase2")
PENDING_LIMIT = 2000
TIMEOUT_SECONDS = 15


class InvalidResponse(Exception):
    retry_after = None


def points(values):
    return {"count": len(values), "p50_ms": percentile(values, .5),
            "p95_ms": percentile(values, .95), "p99_ms": percentile(values, .99)}


async def request(client, method, path, expected, **kwargs):
    async with client.request(method, path, **kwargs) as response:
        try:
            body = await response.json()
        except (aiohttp.ContentTypeError, ValueError):
            body = None
        if response.status != expected:
            error = body.get("error", "") if isinstance(body, dict) else ""
            failure = InvalidResponse(response.status, error)
            retry_after = response.headers.get("Retry-After")
            if response.status == 503 and error == "SERVICE_UNAVAILABLE" and retry_after in ("1", "2", "3"):
                failure.retry_after = int(retry_after)
            raise failure
        return body


async def book(client, phase, trip, user, token, key, hotspot):
    headers = {"Authorization": f"Bearer {token}", "Idempotency-Key": key}
    try:
        item = await request(client, "POST", "/api/bookings", 201, headers=headers, json={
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
        try:
            item = await request(client, "POST", f"/api/bookings/{booking_id}/confirm", 200, headers=headers)
        except InvalidResponse as failure:
            failure.retry_after = None  # Only an explicit rejection of the initial booking may be retried.
            raise
        if not booking_matches(item, trip.id, "CONFIRMED") or item["id"] != booking_id:
            raise InvalidResponse("booking_contract", "CONFIRMED")
    return "success", (booking_id, user, trip.id)


def booking_matches(item, trip_id, status):
    return isinstance(item, dict) and isinstance(item.get("id"), int) and all((
        item.get("tripId") == trip_id, item.get("status") == status,
        item.get("quantity") == 1, item.get("totalAmount") == PRICE,
    ))


async def read(client, kind, trip, expected_search):
    if kind == "detail":
        item = await request(client, "GET", f"/api/trips/{trip.id}", 200)
        if not isinstance(item, dict) or item.get("id") != trip.id:
            raise InvalidResponse("trip_contract", "detail")
        return
    if kind == "locations":
        result = await request(client, "GET", "/api/locations", 200)
        if (not isinstance(result, list) or len(result) != LOCATION_COUNT
                or any(not isinstance(item, dict) or not item.get("name", "").startswith("Benchmark Station ")
                       for item in result)):
            raise InvalidResponse("location_contract", "locations")
        return
    origin = trip.origin if kind != "destination" else None
    destination = trip.destination if kind != "origin" else None
    params = {"departureDate": trip.date}
    if origin is not None:
        params["originId"] = origin
    if destination is not None:
        params["destinationId"] = destination
    result = await request(client, "GET", "/api/trips", 200, params=params)
    match = expected_search[origin, destination, trip.date]
    if (not isinstance(result, list) or len(result) != len(match)
            or any(not isinstance(item, dict) for item in result)
            or {item.get("id") for item in result} != match):
        raise InvalidResponse("trip_contract", "search_ids")


class Sample:
    def __init__(self):
        self.started = 0
        self.latencies = defaultdict(list)
        self.errors = Counter()
        self.lag = []
        self.confirmed = []
        self.successful_in_window = 0
        self.retries = Counter()

    def summary(self, offered, seconds, stopped):
        counts = {name: points(samples) for name, samples in self.latencies.items()}
        successes = sum(row["count"] for name, row in counts.items() if name != "sold_out")
        sold_out = len(self.latencies.get("sold_out", ()))
        late = sum(lag > 100 for lag in self.lag)
        return dict(offered=offered, started=self.started, success=successes, sold_out=sold_out,
                    successful_in_window=self.successful_in_window,
                    successful_operations_per_second=self.successful_in_window / seconds,
                    errors=dict(self.errors), retries_after_initial_503=dict(self.retries),
                    error_ratio=sum(self.errors.values()) / max(1, self.started),
                    latency=counts, scheduler_lag=points(self.lag), late_over_100ms=late, stopped=stopped,
                    generator_valid=not stopped and self.started == offered and late / max(1, self.started) <= .01)


async def workload(url, phase, profile, users, trips, key, args):
    read_rate, booking_rate = PROFILES[profile]
    if args.smoke:
        read_rate, booking_rate = min(read_rate, 5), min(booking_rate, 1)
    # The 100 routes alternate between pools. Search results stay comparable when write-only trips sell out.
    read_trips, write_trips = trips[::2], trips[1::2]
    expected_search = defaultdict(set)
    for trip in read_trips:
        for origin, destination in ((trip.origin, trip.destination), (trip.origin, None), (None, trip.destination)):
            expected_search[origin, destination, trip.date].add(trip.id)
    tokens = [jwt(user, key) for user in users]
    permutation = slot_permutation(len(write_trips) * CAPACITY, 27)
    timeout = aiohttp.ClientTimeout(total=TIMEOUT_SECONDS)
    async with aiohttp.ClientSession(base_url=url, timeout=timeout, connector=aiohttp.TCPConnector(limit=0)) as client:
        async def issue(sample, kind, index, due, deadline=None, *, burst_trip=None, target=None):
            start = perf_counter()
            sample.started += 1
            if deadline is not None:
                sample.lag.append(max(0, (start - due) * 1000))
            try:
                if kind == "booking":
                    trip = burst_trip or target or write_trips[slot_trip_index(index, len(write_trips), CAPACITY, permutation)]
                    user = index % len(users)
                    params = (client, phase, trip, users[user], tokens[user], f"ab-{index}", burst_trip is not None)
                    try:
                        outcome, acknowledgement = await book(*params)
                    except InvalidResponse as failure:
                        if deadline is not None or not failure.retry_after:
                            raise
                        sample.retries["attempted"] += 1
                        await asyncio.sleep(failure.retry_after + (index % 11) / 100)
                        outcome, acknowledgement = await book(*params)
                        sample.retries[outcome] += 1
                    if acknowledgement:
                        sample.confirmed.append(acknowledgement)
                    if outcome == "sold_out":
                        kind = outcome
                else:
                    await read(client, kind, read_trips[(index * 7919) % len(read_trips)], expected_search)
            except InvalidResponse as failure:
                sample.errors[f"{kind}:{failure.args[0]}:{failure.args[1]}"] += 1
            except (aiohttp.ClientError, TimeoutError) as failure:
                sample.errors[f"{kind}:{type(failure).__name__}"] += 1
            else:
                finished = perf_counter()
                sample.latencies[kind].append((finished - start) * 1000)
                if kind != "sold_out" and (deadline is None or finished < deadline):
                    sample.successful_in_window += 1

        if profile == "hotspot":
            async def burst(with_contention):
                regular, hot = Sample(), Sample()
                index_offset = 0 if with_contention else args.hot_clients + args.regular_clients
                trip_offset = 1 + (args.regular_clients if with_contention else 0)
                start = perf_counter()

                async def regular_booking(i):
                    delay = i / args.regular_clients
                    await asyncio.sleep(max(0, start + delay - perf_counter()))
                    await issue(regular, "booking", index_offset + args.hot_clients + i, start,
                                target=write_trips[trip_offset + i])

                tasks = [regular_booking(i) for i in range(args.regular_clients)]
                if with_contention:
                    tasks.extend(issue(hot, "booking", i, start, burst_trip=write_trips[0])
                                 for i in range(args.hot_clients))
                await asyncio.gather(*tasks)
                elapsed = perf_counter() - start
                return (regular, regular.summary(args.regular_clients, elapsed, False),
                        hot, hot.summary(args.hot_clients if with_contention else 0, elapsed, False))

            control, control_report, _, _ = await burst(False)
            regular, regular_report, hot, report = await burst(True)
            report.update(filled=len(hot.confirmed) == CAPACITY, regular_alone=control_report,
                          regular_during_hotspot=regular_report)
            return report, control.confirmed + regular.confirmed + hot.confirmed

        async def window(seconds, read_offset, booking_offset):
            sample, pending = Sample(), set()
            reads, bookings = read_rate * seconds, booking_rate * seconds
            start = perf_counter()
            i = j = 0
            stopped = False
            while i < reads or j < bookings:
                if j == bookings or (i < reads and i * booking_rate <= j * read_rate):
                    index, due = read_offset + i, start + i / read_rate
                    kind = READ_MIX[index % len(READ_MIX)]
                    i += 1
                else:
                    kind, index, due = "booking", booking_offset + j, start + j / booking_rate
                    j += 1
                await asyncio.sleep(max(0, due - perf_counter()))
                if len(pending) >= PENDING_LIMIT:
                    stopped = True
                    break
                task = asyncio.create_task(issue(sample, kind, index, due, start + seconds))
                pending.add(task)
                task.add_done_callback(pending.discard)
            await asyncio.gather(*pending)
            await asyncio.sleep(max(0, start + seconds - perf_counter()))
            return sample, sample.summary(reads + bookings, seconds, stopped)

        warmup, warmup_report = await window(args.warmup, 0, 0) if args.warmup else (None, None)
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
        parser.add_argument(f"--{phase}-jar", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--pg-user", default="busbooking_test")
    parser.add_argument("--profile", choices=PROFILES, nargs="+", default=["normal", "high", "peak", "hotspot"])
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
    if args.smoke:
        args.profile, args.rounds, args.warmup, args.seconds = ["normal", "hotspot"], 1, 1, 3
        args.trips, args.users, args.hot_clients, args.regular_clients = 200, 60, 45, 5
    if (min(args.rounds, args.startup_seconds, args.users) < 1 or args.trips < 2
            or (args.seconds is not None and args.seconds < 1)
            or args.warmup < 0 or not 1 <= args.pg_port <= 65535
            or len(args.profile) != len(set(args.profile))
            or ("hotspot" in args.profile and (args.regular_clients < 1 or args.hot_clients <= CAPACITY
                or args.hot_clients + args.regular_clients > args.users
                or 1 + 2 * args.regular_clients > args.trips // 2))):
        parser.error("Check positive settings, unique profiles and enough distinct hotspot users and trips.")
    if any(PROFILES[p][1] * (args.warmup + measurement_seconds(p, args)) > args.trips // 2 * CAPACITY
           for p in args.profile):
        parser.error("The write fixture has fewer seats than the scheduled bookings.")
    jars = {phase: getattr(args, phase + "_jar").resolve() for phase in PHASES}
    hashes = {phase: digest(jar) for phase, jar in jars.items()}
    if len(set(hashes.values())) != len(jars):
        parser.error("Provide distinct Phase 1 and Phase 2 JARs.")
    client = psutil.Process()
    affinity = client.cpu_affinity() if args.client_cpus else []
    if args.client_cpus and not 0 < args.client_cpus < len(affinity):
        parser.error("Leave at least one affinity CPU to the backend.")
    server_cpus = affinity[:-args.client_cpus] if affinity else []
    first_day = datetime.now(ZoneInfo("Asia/Ho_Chi_Minh")).date() + timedelta(days=30)
    args.output.mkdir(parents=True, exist_ok=False)
    java = subprocess.run(["java", "-version"], capture_output=True, text=True, check=True)
    settings = {name: value for name, value in vars(args).items() if name not in ("output", "phase1_jar", "phase2_jar")}
    identity_files = [Path(__file__), Path(__file__).with_name("environment.py"),
                      Path(__file__).with_name("requirements.txt"),
                      Path(__file__).resolve().parents[1] / "scripts" / "bbtest" / "common.py"]
    scenarios = {profile: dict(reads_per_second=min(PROFILES[profile][0], 5) if args.smoke else PROFILES[profile][0],
                              bookings_per_second=min(PROFILES[profile][1], 1) if args.smoke else PROFILES[profile][1],
                              warmup_seconds=args.warmup, measure_seconds=measurement_seconds(profile, args),
                              read_mix=READ_MIX)
                 for profile in args.profile if profile != "hotspot"}
    if "hotspot" in args.profile:
        scenarios["hotspot"] = dict(hot_clients=args.hot_clients, regular_clients=args.regular_clients,
                                    seats=CAPACITY, retry_limit=1)
    save(args.output / "environment.json", dict(harness={file.name: digest(file) for file in identity_files},
         jar_sha256=hashes, settings=settings, platform=platform.platform(), python=platform.python_version(),
         java=java.stderr.strip(), jvm_args=JVM_ARGS, cpu_count=psutil.cpu_count(), server_cpus=server_cpus,
         memory_bytes=psutil.virtual_memory().total, first_departure_date=str(first_day), scenarios=scenarios))

    async def measure(folder, db, jar, phase, profile, key):
        # Complete migrations and load the fixture before starting the JVM that serves the workload.
        # This lets both builds warm any startup snapshots from the same populated database.
        async with backend(jar, db, key, folder / "migration.log", args.startup_seconds, server_cpus):
            pass
        users, trips = seed(db, args.users, args.trips, first_day, phase)
        async with backend(jar, db, key, folder / "backend.log", args.startup_seconds, server_cpus) as url:
            if affinity:
                client.cpu_affinity(affinity[-args.client_cpus:])
            try:
                return await workload(url, phase, profile, users, trips, key, args)
            finally:
                if affinity:
                    client.cpu_affinity(affinity)

    runs = []
    for number in range(1, args.rounds + 1):
        for profile in args.profile:
            for phase in PHASES if number % 2 else reversed(PHASES):
                folder = args.output / f"round-{number}" / profile / phase
                folder.mkdir(parents=True)
                key = base64.b64encode(secrets.token_bytes(32)).decode()
                if digest(jars[phase]) != hashes[phase]:
                    raise RuntimeError(f"{phase} JAR changed since startup")
                with database(args.pg_port, args.pg_user) as (db, pg_version):
                    report, ack = asyncio.run(measure(folder, db, jars[phase], phase, profile, key))
                    oracle = reconcile(db, ack)
                report.update(round=number, phase=phase, profile=profile, postgres_version=pg_version, oracle=oracle)
                report["clean_run"] = (oracle["passed"] and report["generator_valid"] and not report["errors"]
                                       and report.get("filled", True) and not report.get("warmup", {}).get("errors")
                                       and report.get("warmup", {}).get("generator_valid", True)
                                       and not report.get("regular_alone", {}).get("errors")
                                       and not report.get("regular_during_hotspot", {}).get("errors"))
                runs.append(report)
                save(folder / "summary.json", report)
                print(number, profile, phase, "clean" if report["clean_run"] else "check summary", flush=True)
    save(args.output / "comparison.json", {"runs": runs})
    return 0 if all(run["clean_run"] for run in runs) else 1


if __name__ == "__main__":
    sys.exit(main())
