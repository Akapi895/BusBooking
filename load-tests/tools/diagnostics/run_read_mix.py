"""Local ASR-03 checks on a fresh JVM and a private, pre-seeded PostgreSQL database."""
import argparse
import asyncio
import base64
from collections import Counter, defaultdict
from contextlib import contextmanager
from datetime import timedelta
import os
from pathlib import Path
import secrets
from statistics import median
import time
import uuid

import psutil
import psycopg

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest, jwt, percentile, save
from bbtest.contracts import booking_valid
from bbtest.fixtures import Fixtures
from bbtest.slo import READ_P95_MS, WRITE_P95_MS
from run_hotspot_scaling import FixtureRuntime, backend, scratch_database

SEARCHES = ("pair", "origin", "destination", "date", "all", "deep")
CLOCK = time.perf_counter
# Offered reads/s -> (profile, successful reads target per second, holds/s).
LOADS = {50: ("normal", 50, 1), 200: ("high", 200, 10),
         500: ("peak", 500, 10), 510: ("peak-probe", 500, 10)}


@contextmanager
def pacing_clock():
    # A default Windows timer tick can span several 2 ms arrivals.
    if os.name != "nt":
        yield
        return
    from ctypes import windll
    timer = windll.winmm
    if timer.timeBeginPeriod(1) != 0:
        raise RuntimeError("Cannot request 1 ms timer resolution for the load generator.")
    try:
        yield
    finally:
        timer.timeEndPeriod(1)


async def wait_until(due):
    # asyncio may wake a timer early by one monotonic clock tick. Recheck
    # perf_counter so no next-window request can complete in the previous one.
    while (remaining := due - CLOCK()) > 0:
        await asyncio.sleep(remaining)


def seed(root, dsn, vacuum):
    runtime = FixtureRuntime(root, dsn, 10000)
    runtime.config["fixture"]["trips"] = 50000
    # A one-sided filter covers ten routes, not just one origin/destination pair.
    pairs = [(i, j) for i in range(10) for j in range(20, 30)]
    data = Fixtures(runtime).prepare(snapshot=False, route_pairs=pairs)
    with runtime.connect() as conn:
        first_day = conn.execute("SELECT min(departure_time)::date FROM trips").fetchone()[0]
        conn.execute("ANALYZE")
    if vacuum:
        # Isolate JVM cold start from the first autovacuum after a 50,000-row bulk import.
        with psycopg.connect(**dsn, autocommit=True) as conn:
            conn.execute("VACUUM (ANALYZE) trips")
    return data["users"], first_day


def search_case(kind, n, first_day):
    # Trips have consecutive IDs in departure_time,id order, with 100 routes per slot.
    route = n % 100
    origin, destination = 1 + route // 10, 21 + route % 10
    page = 2000 if kind == "deep" else 0
    query = f"/api/trips?page={page}&size=20"
    if kind == "pair":
        return query + f"&originId={origin}&destinationId={destination}", 500, range(route + 1, 2001, 100)
    if kind == "origin":
        ids = [1 + (origin - 1) * 10 + slot * 100 + j for slot in range(2) for j in range(10)]
        return query + f"&originId={origin}", 5000, ids
    if kind == "destination":
        start = destination - 20
        return query + f"&destinationId={destination}", 5000, range(start, start + 200, 10)
    if kind == "date":
        day = n % 83  # Six full departure slots per day. Omit the final partial day.
        query += f"&departureDate={first_day + timedelta(days=day)}"
        return query, 600, range(day * 600 + 1, day * 600 + 21)
    if kind not in ("all", "deep"):
        raise ValueError(kind)
    return query, 50000, range(page * 20 + 1, page * 20 + 21)


def valid_trip(item):
    return (item["status"] == "SCHEDULED" and item["price"] == 150000
            and item["routeId"] == (item["id"] - 1) % 100 + 1 and item["availableSeats"] in (39, 40))


def valid_page(response, body, total, ids):
    return (int(response.headers["X-Total-Count"]) == total
            and int(response.headers["X-Total-Pages"]) == total // 20
            and [item["id"] for item in body] == list(ids) and all(map(valid_trip, body)))


def quantiles(values):
    return {"n": len(values), **{f"p{p}": round(percentile(values, p / 100), 2) for p in (95, 99)}}


def summarize(samples, errors, seconds, reads, holds, kinds, cpu_pct, read_rate=500, hold_rate=None):
    profile, read_target, default_holds = LOADS[read_rate]
    hold_rate = default_holds if hold_rate is None else hold_rate
    metrics = {k: quantiles(values) for k, values in samples.items() if values}
    late = sum(t > 100 for t in samples["lag"])
    valid = bool(samples["lag"]) and min(samples["lag"]) >= 0 and late <= 0.05 * len(samples["lag"]) and cpu_pct <= 90
    within = all(k in metrics and percentile(samples[k], .95) <= (WRITE_P95_MS if k == "hold" else READ_P95_MS)
                 for k in (*kinds, "detail", "locations", "hold"))
    successful_reads = sum(len(samples[k]) for k in (*kinds, "detail", "locations"))
    successful_holds = len(samples["hold"])
    complete = successful_reads >= read_target * seconds and successful_holds >= hold_rate * seconds
    accounted = successful_reads == read_rate * seconds and successful_holds == hold_rate * seconds
    return dict(profile=profile, seconds=seconds, metrics=metrics, errors=dict(errors), late_over_100ms=late,
                target_reads_per_second=read_target, target_holds_per_second=hold_rate, accounted=accounted,
                offered_reads=read_rate * seconds, offered_holds=hold_rate * seconds,
                completed_reads=reads, completed_holds=holds, generator_valid=valid,
                successful_reads=successful_reads, successful_holds=successful_holds,
                successful_reads_per_second=successful_reads / seconds,
                successful_holds_per_second=successful_holds / seconds,
                wall_clock_throughput_pass=reads >= read_target * seconds and holds >= hold_rate * seconds,
                client_cpu_pct=round(cpu_pct, 2), latency_pass=within, throughput_pass=complete,
                passed=valid and within and not errors and complete and accounted)


def valid_history(response, body, uid, total):
    return (int(response.headers["X-Total-Count"]) == total and len(body) == min(20, total)
            and len({item["id"] for item in body}) == len(body)
            and all(item["bookingCode"].startswith(f"S8-{uid}-") and item["status"] == "CONFIRMED"
                    for item in body))


async def measure(url, tokens, day, seconds, kinds, ready, rate, *, hold_rate=None, history_per_user=0):
    import aiohttp

    durations = [30, seconds] if seconds else [30]
    hold_rate = LOADS[rate][2] if hold_rate is None else hold_rate
    if hold_rate <= 0 or rate % hold_rate:
        raise ValueError("Hold rate must divide read rate")
    hold_interval = rate // hold_rate
    samples = [defaultdict(list) for _ in durations]
    errors = [Counter() for _ in durations]
    starts = [Counter() for _ in durations]
    http_ends = {"reads": [], "holds": []}
    correctness_failures = [0 for _ in durations]
    acks = []
    first_holds = [None] * 10
    pending = set()
    abort = None
    async with aiohttp.ClientSession(base_url=url, connector=aiohttp.TCPConnector(limit=250),
                                     timeout=aiohttp.ClientTimeout(total=10)) as client:
        cpu = [time.process_time()]
        start = CLOCK()

        async def issue(i, due, hold):
            w = int(i >= 30 * rate)
            row = samples[w]
            family = "holds" if hold else "reads"
            starts[w][family] += 1
            expected_status = False
            row["lag"].append((CLOCK() - due) * 1000)
            j = i // 5 * 3 + i % 5 - 2
            kind = "hold" if hold else ("locations", "detail", "search", "search", "search")[i % 5]
            if kind == "search":
                kind = kinds[j % len(kinds)]
            try:
                if hold:
                    index = i // hold_interval
                    trip = 2001 + index * 3
                    uid, auth = tokens[index]
                    key = str(uuid.UUID(int=index + 1))  # Same request keys on isolated database copies.
                    req = client.post("/api/bookings", headers={"Authorization": auth, "Idempotency-Key": key},
                                      json=dict(tripId=trip, quantity=1, passengerName="Test Passenger", passengerPhone="0901234567"))
                elif history_per_user and i % 20 == 0:
                    # S8: replace one location lookup in twenty reads. Separate readers from writers.
                    kind = "history"
                    uid, auth = tokens[-1 - i // 20]
                    req = client.get("/api/users/me/bookings?size=20", headers={"Authorization": auth})
                elif kind == "locations":
                    req = client.get("/api/locations")
                elif kind == "detail":
                    trip = i * 43 % 50000 + 1
                    req = client.get(f"/api/trips/{trip}")
                else:
                    path, total, ids = search_case(kind, j // len(kinds), day)
                    req = client.get(path)
                async with req as resp:
                    await resp.read()
                    http_ends[family].append(CLOCK() - start)
                    if resp.status != (201 if hold else 200):
                        raise ValueError(f"HTTP {resp.status}")
                    expected_status = True
                    body = await resp.json()
                    if hold:
                        valid = booking_valid(body, uid, trip, 1, 150000) and body["status"] == "HELD"
                        if valid:
                            acks.append((body["id"], uid, trip, key))
                    elif kind == "history":
                        valid = valid_history(resp, body, uid, history_per_user)
                    elif kind == "locations":
                        valid = len(body) == 101 and body[0]["name"].startswith("Load Station")
                    elif kind == "detail":
                        valid = body["id"] == trip and valid_trip(body)
                    else:
                        valid = valid_page(resp, body, total, ids)
                    if not valid:
                        raise ValueError("invalid result")
                end = CLOCK()
                row[kind].append((end - due) * 1000)
                if hold and index < len(first_holds):
                    first_holds[index] = round((end - due) * 1000, 2)
                row["hold_end" if hold else "read_end"].append(end - start)
            except Exception as exc:
                if expected_status:
                    correctness_failures[w] += 1
                errors[w][kind + " " + type(exc).__name__ + " " + str(exc)[:60]] += 1

        for i in range(rate * sum(durations)):
            due = start + i / rate
            await wait_until(due)
            if i == 30 * rate:
                cpu.append(time.process_time())
            for hold in ((False, True) if i % hold_interval == 12 % hold_interval else (False,)):
                task = asyncio.create_task(issue(i, due, hold))
                pending.add(task)
                task.add_done_callback(pending.discard)
            if len(pending) > 2000 or sum(sum(e.values()) for e in errors) > 100:
                abort = {"seconds_from_start": round(CLOCK() - start, 3), "in_flight": len(pending),
                         "errors_at_stop": sum(sum(e.values()) for e in errors)}
                break
        await asyncio.gather(*pending)
        cpu.append(time.process_time())

    cohort_ends = [{key: row.pop(key, []) for key in ("read_end", "hold_end")} for row in samples]
    ends = {key: [v for row in cohort_ends for v in row[key]] for key in ("read_end", "hold_end")}
    reports = {}
    for w, duration in enumerate(durations):
        counts = [sum(30 * w <= t < 30 * w + duration for t in values) for values in ends.values()]
        cpu_pct = (cpu[w + 1] - cpu[w]) * 100 / duration if w + 1 < len(cpu) else 0
        measured_kinds = (*kinds, "history") if history_per_user else kinds
        report = summarize(samples[w], errors[w], duration, *counts, measured_kinds, cpu_pct, rate, hold_rate)
        if abort and abort["seconds_from_start"] < 30 * w + duration:
            report.update(passed=False, dispatch_aborted=True)
        report["correctness_failures"] = correctness_failures[w]
        for family, key in (("reads", "read_end"), ("holds", "hold_end")):
            report[f"started_{family}"] = starts[w][family]
            report[f"http_completed_{family}"] = sum(30 * w <= t < 30 * w + duration for t in http_ends[family])
            report[f"successful_{family}_after_window"] = sum(t >= 30 * w + duration for t in cohort_ends[w][key])
        reports["steady" if w else "cold"] = report
    reports["cold"]["first_holds_ms"] = first_holds
    if abort:
        reports["abort"] = abort
    return reports, acks, round((start - ready) * 1000, 2)


def reconcile(dsn, acks, history=0):
    with psycopg.connect(**dsn) as conn:
        rows = conn.execute("""
            SELECT b.id, b.user_id, b.trip_id, i.request_key::text
            FROM bookings b JOIN booking_idempotency i ON i.booking_id=b.id AND i.user_id=b.user_id
            WHERE b.quantity=1 AND b.total_amount=150000 AND b.status='HELD'
        """).fetchall()
        counts = conn.execute("""
            SELECT (SELECT count(*) FROM bookings), (SELECT count(*) FROM booking_idempotency),
                (SELECT count(*) FROM trips t WHERE t.available_seats <> t.seat_capacity -
                    (SELECT count(*) FROM bookings b WHERE b.trip_id=t.id))
        """).fetchone()
    return counts == (history + len(acks), len(acks), 0) and sorted(rows) == sorted(acks)


def run_one(args, jar, output, dsn, key, tokens, day, cpus):
    import aiohttp  # Resolve dependencies before launching the measured JVM.
    jar_hash = digest(jar)
    kinds = ("pair",) if args.pair_only else SEARCHES
    client = psutil.Process()
    began = CLOCK()
    with backend(jar, dsn, key, output / "app.log", {}, cpu_ids=cpus[:-args.client_cpus]) as url, pacing_clock():
        ready = CLOCK()
        try:
            if cpus:
                client.cpu_affinity(cpus[-args.client_cpus:])
            reports, acks, delay = asyncio.run(measure(url, tokens, day, args.seconds, kinds, ready, args.read_rate))
        finally:
            if cpus:
                client.cpu_affinity(cpus)
    checked = reconcile(dsn, acks)
    if digest(jar) != jar_hash:
        raise RuntimeError("JAR changed during measurement. Repeat with a fixed build.")
    result = dict(jar=jar_hash, aiohttp=aiohttp.__version__, ready_s=round(ready - began, 3), delay_ms=delay,
                  client_cpus=cpus[-args.client_cpus:], read_rate=args.read_rate,
                  vacuum=args.vacuum, reconciled=checked, **reports)
    save(output / "summary.json", result)
    return result


def passed(result):
    return result["reconciled"] and all(result[k]["passed"] for k in ("cold", "steady") if k in result)


def paired_summary(runs):
    # Never pool samples across JVM starts or drop unsuccessful windows.
    report = {}
    for variant in ("A", "B"):
        group = [run for name, run in runs.items() if name.endswith(variant)]
        if len({run["jar"] for run in group}) != 1:
            raise RuntimeError("JAR changed between trials.")
        result = {"ready_s": median(r["ready_s"] for r in group), "passed": sum(map(passed, group))}
        for window in ("cold", "steady"):
            if window not in group[0]:
                continue
            rows = [r[window] for r in group]
            metrics = set.intersection(*(set(r["metrics"]) for r in rows))
            result[window] = {
                "latency_passes": sum(r["latency_pass"] for r in rows),
                "throughput_passes": sum(r["throughput_pass"] for r in rows),
                "median_ms": {k: {p: median(r["metrics"][k][p] for r in rows)
                                  for p in ("p95", "p99")} for k in sorted(metrics)},
            }
        report[variant] = result
    return report


def paired(args, admin, templates, key, tokens, day, cpus):
    jars = {"A": args.jar, "B": args.candidate_jar}
    runs = {}
    for pair, order in enumerate(("AB", "BA", "AB"), 1):
        for variant in order:
            name = f"{pair}{variant}"
            output = args.output / name
            output.mkdir()
            with scratch_database(admin, template=templates[variant]) as dsn:
                runs[name] = run_one(args, jars[variant], output, dsn, key, tokens, day, cpus)
            print(name, "PASS" if passed(runs[name]) else "FAIL", flush=True)
    valid = all(r[w]["generator_valid"] for r in runs.values() for w in ("cold", "steady") if w in r)
    save(args.output / "comparison.json", dict(order=list(runs), generator_valid=valid,
                                              summary=paired_summary(runs), runs=runs))
    return 0 if all(map(passed, runs.values())) else 1


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--candidate-jar", type=Path, help="Run three paired comparisons against --jar.")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--read-rate", type=int, default=500, choices=tuple(LOADS),
                        help="Normal 50/1, high 200/10, peak 500/10 reads/holds per second. 510 probes the same peak target.")
    parser.add_argument("--seconds", type=int, default=120, help="Steady window after 30s cold start, 0 for cold only.")
    parser.add_argument("--pair-only", action="store_true")
    parser.add_argument("--vacuum", action="store_true", help="Vacuum the scratch trips table after bulk loading.")
    parser.add_argument("--client-cpus", type=int, default=0, help="Reserve the last N logical CPUs for the generator.")
    args = parser.parse_args(argv)
    if not 1 <= args.pg_port <= 65535:
        parser.error("Invalid local PostgreSQL port.")
    if not args.jar.is_file() or not os.getenv("PGPASSWORD") or not 0 <= args.seconds <= 180:
        parser.error("Provide a JAR, PGPASSWORD for local PostgreSQL and 0–180 steady seconds.")
    cpus = psutil.Process().cpu_affinity() if args.client_cpus else []
    if args.client_cpus and not 1 <= args.client_cpus < len(cpus):
        parser.error("Reserve at least one CPU for the JVM.")
    if args.candidate_jar and (not args.candidate_jar.is_file() or digest(args.jar) == digest(args.candidate_jar)):
        parser.error("Provide a distinct candidate JAR for Paired Comparison.")
    args.output.mkdir(parents=True, exist_ok=False)
    admin = dict(host="127.0.0.1", port=args.pg_port, user="busbooking_test", dbname="postgres",
                 password=os.environ["PGPASSWORD"])
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    with scratch_database(admin) as dsn:
        with backend(args.jar, dsn, key, args.output / "migration.log", {}):
            pass
        users, day = seed(args.output, dsn, args.vacuum)
        tokens = [(u, "Bearer " + jwt(u, key)) for u in users[:LOADS[args.read_rate][2] * (30 + args.seconds)]]
        if args.candidate_jar:
            # Apply forward migrations on the same seeded data before timing readiness.
            with scratch_database(admin, template=dsn["dbname"]) as candidate:
                with backend(args.candidate_jar, candidate, key, args.output / "candidate-migration.log", {}):
                    pass
                templates = {"A": dsn["dbname"], "B": candidate["dbname"]}
                return paired(args, admin, templates, key, tokens, day, cpus)
        result = run_one(args, args.jar, args.output, dsn, key, tokens, day, cpus)
    print(result)
    return 0 if passed(result) else 1


if __name__ == "__main__":
    raise SystemExit(main())
