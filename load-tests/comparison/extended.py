"""Run S3/S4 and optional diagnostics on a verified performance comparison kit."""
import argparse
import asyncio
import base64
from collections import Counter, defaultdict
from contextlib import ExitStack
from datetime import datetime, timedelta
import hashlib
import json
from pathlib import Path
import secrets
from time import perf_counter
from types import SimpleNamespace

import aiohttp
import psycopg
import psutil

import run as driver

PAIRED = ("peak-write", "mixed")
JOURNEYS = driver.PAIRED_PROFILES["S4"]
BURSTS = ("cold-hold", "steady-hold", "cold-confirm", "steady-confirm")
NETWORK_ERRORS = (driver.InvalidResponse, aiohttp.ClientError, TimeoutError)
PEAK_WRITE = (500, 25)
MIXED = (200, 10)


def client(url, trace=None):
    return aiohttp.ClientSession(base_url=url, timeout=aiohttp.ClientTimeout(total=driver.TIMEOUT_SECONDS),
                                 connector=aiohttp.TCPConnector(limit=0), trace_configs=[trace] if trace else [])


def reason(exc):
    return ":".join(map(str, exc.args)) if isinstance(exc, driver.InvalidResponse) else type(exc).__name__


def require(condition, field):
    if not condition:
        raise driver.InvalidResponse("contract", field)


def inventory(item, trip):
    seats = item.get("availableSeats")
    require(item.get("id") == trip.id and type(seats) is int and 0 <= seats <= driver.CAPACITY, "inventory")
    return seats


def observation(seats, after_ack):
    # One writer per trip. Reads that overlap a commit may see either version.
    if seats == driver.CAPACITY - 1:
        return "updated"
    if seats == driver.CAPACITY:
        return "stale" if after_ack else "before_or_during"
    return "impossible"


async def mixed(url, phase, users, trips, key, cfg):
    reads, writes = (10, 1) if cfg.smoke else MIXED
    ratio = reads // writes
    index = driver.search_index(trips)
    tokens = [driver.jwt(user, key) for user in users]
    # Exactly one booking per trip, using both public read paths on that same trip.
    targets = [trips[i * 7919 % len(trips)] for i in range(writes * (cfg.warmup + cfg.seconds))]
    if len(set(t.id for t in targets)) != len(targets):
        raise ValueError("Insufficient distinct mixed trips")
    committed = set()

    async def window(http, seconds, base):
        start = perf_counter()
        sample = driver.Sample(start + seconds)
        probes = driver.Sample(start + seconds)
        seen = Counter()
        visibility = defaultdict(list)
        pending = set()

        async def check(t, kind, probe):
            stats = probes if probe else sample
            after = t.id in committed
            rows = await driver.read(http, kind, t, index, stats)
            row = next(row for row in rows if row["id"] == t.id)
            result = observation(inventory(row, t), after)
            seen[("probe" if probe else "load") + "_" + kind + "_" + result] += 1
            require(result != "impossible", "seat_delta")
            return result

        async def issue(i, kind, offset):
            trip = targets[i]
            due = start + offset
            sample.started += 1
            sample.lag.append(max(0, perf_counter() - due) * 1000)
            user = i % len(users)
            sample.plan.update(f"{offset}|{kind}|{trip.id}|{users[user]}|mixed-{i}\n".encode())
            try:
                if kind == "booking":
                    _, ack = await driver.book(http, phase, trip, users[user], tokens[user], f"mixed-{i}",
                                           False, sample, due=due)
                    acknowledged_at = perf_counter()
                    sample.confirmed.append(ack)
                    committed.add(trip.id)
                else:
                    await check(trip, kind, False)
            except NETWORK_ERRORS as exc:
                sample.errors[kind + ":" + reason(exc)] += 1
                return
            else:
                sample.latencies[kind].append((perf_counter() - due) * 1000)
                sample.successful_in_window += int(perf_counter() < sample.deadline)
            finally:
                sample.all_latencies[kind].append((perf_counter() - due) * 1000)
            if kind == "booking":
                # Keep verification traffic separate from the offered load and booking latency.
                async def probe(path):
                    try:
                        if await check(trip, path, True) == "updated":
                            visibility[path].append((perf_counter() - acknowledged_at) * 1000)
                    except NETWORK_ERRORS as exc:
                        probes.errors[path + ":" + reason(exc)] += 1
                await asyncio.gather(probe("detail"), probe("pair"))

        count = seconds * writes
        stopped = False
        async with asyncio.TaskGroup() as tasks:
            for slot in range(count * (ratio + 1)):
                i, j = divmod(slot, ratio + 1)
                offset = i / writes + max(0, j - 1) / reads
                await driver.wait_until(start + offset)
                if len(pending) >= driver.PENDING_LIMIT:
                    stopped = True
                    break
                kind = "booking" if not j else ("detail" if j % 2 else "pair")
                task = tasks.create_task(issue(base + i, kind, offset))
                pending.add(task)
                task.add_done_callback(pending.discard)
        await driver.wait_until(start + seconds)
        result = sample.summary(count * (ratio + 1), seconds, stopped)
        stale = sum(n for k, n in seen.items() if k.endswith("_stale"))
        result.update(observations=dict(seen), probe_http=probes.http_calls.total(),
                      first_fresh_response={k: driver.points(v) for k, v in visibility.items()},
                      probe_errors=dict(probes.errors), stale=stale,
                      fresh=not stale and not probes.errors and all(
                          seen[f"probe_{p}_updated"] == count for p in ("detail", "pair")))
        return result, sample.confirmed

    async with client(url) as http:
        warm, acknowledged = await window(http, cfg.warmup, 0)
        result, records = await window(http, cfg.seconds, cfg.warmup * writes)
    result["warmup"] = warm
    return result, acknowledged + records


def prepare_logins(db, phase, users):
    import bcrypt

    password = "JourneyA1!" + secrets.token_urlsafe(12)
    raw = password.encode()
    if phase == "phase2":
        raw = base64.b64encode(hashlib.sha256(raw).digest())
    encoded = bcrypt.hashpw(raw, bcrypt.gensalt(rounds=10)).decode()
    if phase == "phase2":
        encoded = "$sha256-bcrypt$" + encoded
    with psycopg.connect(**db) as conn:
        accounts = dict(conn.execute("UPDATE users SET password=%s WHERE id=ANY(%s) RETURNING id,email",
                                     (encoded, users)).fetchall())
    return password, accounts


def verify_booking(item, trip, state, booking=None):
    require(driver.booking_matches(item, trip.id, state) and (booking is None or item["id"] == booking), state)


async def journey(url, phase, profile, users, trips, key, cfg, credentials):
    password, accounts = credentials
    background = profile.removeprefix("journey-")
    index = driver.search_index(trips)
    measured = defaultdict(list)
    errors = Counter()
    acknowledged = []
    lag = []
    totals = []
    calls = Counter()
    # Reserve the final, partial departure day for these users. Warm-up uses distinct user IDs
    # so the reference driver's pc-N keys cannot replay when its counters restart.
    pool = trips[:-200]
    if pool[-1].date == trips[-200].date:
        raise ValueError("Journey trips must be on a separate departure day")

    async def traffic(group, seconds):
        params = SimpleNamespace(smoke=cfg.smoke, warmup=0, seconds=seconds)
        return await driver.workload(url, phase, background, group, pool, key, params)

    async def cycle(i, uid, due):
        await driver.wait_until(due)
        started = perf_counter()
        lag.append((started - due) * 1000)
        trip = trips[-1 - i]
        step = "login"
        async with client(url) as http:
            async def timed(name, op):
                nonlocal step
                step = name
                calls[name] += 1
                before = perf_counter()
                value = await op
                measured[name].append((perf_counter() - before) * 1000)
                return value

            async def available(name, path, expected):
                rows = await timed(name, driver.read(http, path, trip, index))
                row = next(r for r in rows if r["id"] == trip.id)
                require(inventory(row, trip) == expected, name)

            async def history(state):
                rows = await timed("history_" + state.lower(), driver.request(
                    http, "GET", "/api/users/me/bookings", 200, headers=headers))
                require(isinstance(rows, list) and len(rows) == 1, "owner_history")
                verify_booking(rows[0], trip, state, booking)

            try:
                login = await timed("login", driver.request(http, "POST", "/api/auth/login", 200,
                                    json={"email": accounts[uid], "password": password}))
                require(isinstance(login, dict) and bool(login.get("token")), "login")
                headers = {"Authorization": "Bearer " + login["token"]}
                await available("search", "pair", driver.CAPACITY)
                await available("detail", "detail", driver.CAPACITY)
                direct = phase == "phase1"
                binding = None if direct else f"journey-{i}"
                create_headers = headers if direct else {**headers, "Idempotency-Key": binding}
                item = await timed("book" if direct else "hold", driver.request(http, "POST", "/api/bookings", 201,
                    headers=create_headers, json={
                        "tripId": trip.id, "quantity": 1, "passengerName": "Journey Rider",
                        "passengerPhone": "0901234567"}))
                verify_booking(item, trip, "CONFIRMED" if direct else "HELD")
                booking = item["id"]
                path = f"/api/bookings/{booking}"
                if not direct:
                    await history("HELD")
                    await available("held_detail", "detail", driver.CAPACITY - 1)
                    item = await timed("confirm", driver.request(http, "POST", path + "/confirm", 200, headers=headers))
                verify_booking(item, trip, "CONFIRMED", booking)
                await history("CONFIRMED")
                await available("confirmed_search", "pair", driver.CAPACITY - 1)
                item = await timed("cancel", driver.request(http, "DELETE", path, 200, headers=headers))
                verify_booking(item, trip, "CANCELLED", booking)
                await history("CANCELLED")
                await available("restored_detail", "detail", driver.CAPACITY)
                await available("restored_search", "pair", driver.CAPACITY)
                totals.append((perf_counter() - started) * 1000)
                acknowledged.append((booking, uid, trip.id, binding))
            except NETWORK_ERRORS as exc:
                errors[step + ":" + reason(exc)] += 1

    plan = [(i, uid, trips[-1-i].id, 1 if cfg.smoke else 6 + i * 12) for i, uid in enumerate(sorted(accounts))]
    warm, initial = await traffic(users[:len(users)//4], cfg.warmup)
    start = perf_counter()
    async with asyncio.TaskGroup() as tasks:
        load = tasks.create_task(traffic(users[len(users)//4:-len(accounts)], cfg.seconds))
        for i, uid, _, offset in plan:
            tasks.create_task(cycle(i, uid, start + offset))
    result, records = load.result()
    result.update(warmup=warm, journey=dict(attempted=len(accounts), completed=len(totals), errors=dict(errors),
                  offered=len(plan), started=len(lag), schedule_sha256=hashlib.sha256(json.dumps(plan).encode()).hexdigest(),
                  not_applicable=["hold", "history_held", "held_detail", "confirm", "idempotency"] if phase == "phase1" else [],
                  calls=dict(calls), latency={k: driver.points(v) for k, v in measured.items()},
                  end_to_end=driver.points(totals), lag=driver.points(lag),
                  valid=len(totals) == len(accounts) and max(lag) <= driver.LATE_MS))
    return result, initial + records, acknowledged


async def hold(http, trip, user, token, binding, hot, stats, due, timing):
    try:
        item = await driver.request(http, "POST", "/api/bookings", 201, sample=stats, timing=timing,
            headers={"Authorization": "Bearer " + token, "Idempotency-Key": binding},
            json={"tripId": trip.id, "quantity": 1, "passengerName": "Benchmark Rider",
                  "passengerPhone": "0901234567"})
    except driver.InvalidResponse as exc:
        if hot and exc.args == (409, "INSUFFICIENT_SEATS"):
            return "sold_out", None
        raise
    verify_booking(item, trip, "HELD")
    stats.hold_ms.append((perf_counter() - due) * 1000)
    return "success", (item["id"], user, trip.id, binding)


async def burst(url, profile, users, trips, key, cfg, control):
    confirm = profile.endswith("-confirm")
    hot = driver.Sample(group="hot")
    regular = driver.Sample(group="regular")
    tokens = [driver.jwt(uid, key) for uid in users]
    warm, initial = None, []
    if profile.startswith("steady-"):
        # Prime the same read, hold and confirmation paths on unrelated trips in both arms.
        args = SimpleNamespace(smoke=cfg.smoke, warmup=0, seconds=cfg.warmup)
        warm, initial = await driver.workload(url, "phase2", "normal", users[200:], trips[600:], key, args)
    trace = aiohttp.TraceConfig()
    trace.on_connection_reuseconn.append(driver.record_reuse)
    async with client(url, trace) as http:
        await driver.warm_connections(http, cfg.hot_clients + cfg.regular_clients)
        gate = asyncio.Event()

        async def participant(stats, i, trip, offset):
            await gate.wait()
            due = start + offset
            await driver.wait_until(due)
            stats.started += 1
            stats.lag.append((perf_counter() - due) * 1000)
            stats.plan.update(f"{offset}|booking|{users[i]}|{trip.id}|pc-{i}\n".encode())
            dispatch = driver.Dispatch(due)
            stats.dispatch.append(dispatch)

            async def send(timing):
                params = (trip, users[i], tokens[i], f"pc-{i}", stats is hot, stats)
                if confirm:
                    return await driver.book(http, "phase2", *params, due=due, timing=timing)
                return await hold(http, *params, due, timing)

            try:
                try:
                    try:
                        outcome, ack = await send(dispatch)
                    finally:
                        stats.first_attempt.append((perf_counter() - due) * 1000)
                except driver.InvalidResponse as exc:
                    if not exc.retry_after:
                        raise
                    stats.retries["attempted"] += 1
                    await driver.wait_until(perf_counter() + exc.retry_after + (i * 137 % 500) / 1000)
                    outcome, ack = await send(None)
                    stats.retries[outcome] += 1
                if ack:
                    stats.confirmed.append(ack)
                    stats.successful_in_window += 1
                stats.latencies["booking" if ack else outcome].append((perf_counter() - due) * 1000)
            except NETWORK_ERRORS as exc:
                stats.errors[reason(exc)] += 1
            finished = perf_counter()
            stats.all_latencies["booking"].append((finished - due) * 1000)
            return finished

        async with asyncio.TaskGroup() as tasks:
            normal = [tasks.create_task(participant(regular, cfg.hot_clients + i, trips[3 + 2*i],
                                                    i / cfg.regular_clients)) for i in range(cfg.regular_clients)]
            if not control:
                crowd = [tasks.create_task(participant(hot, i, trips[1], 0)) for i in range(cfg.hot_clients)]
            await asyncio.sleep(0)
            start = perf_counter()
            gate.set()

    def report(stats, group):
        return stats.summary(len(group), max(t.result() for t in group) - start, False)

    result = report(regular, normal)
    if not control:
        result = dict(report(hot, crowd), regular_during_hotspot=result, filled=len(hot.confirmed) == driver.CAPACITY)
    if warm is not None:
        result["warmup"] = warm
    records = regular.confirmed + hot.confirmed
    return result, initial + records if confirm else initial, [] if confirm else records


def reconcile_states(db, records, extra, state, trips, phase="phase2"):
    """Reconcile all rows including non-confirmed journey or hold-only bookings."""
    expected = [(b, u, t, 1, driver.PRICE, status, k, u)
                for rows, status in ((records, "CONFIRMED"), (extra, state)) for b, u, t, k in rows]
    if phase == "phase1":
        expected = [row[:6] for row in expected]
    with psycopg.connect(**db) as conn:
        actual = conn.execute("""
            SELECT id,user_id,trip_id,quantity,total_amount,status FROM bookings
        """ if phase == "phase1" else """
            SELECT b.id,b.user_id,b.trip_id,b.quantity,b.total_amount,b.status,i.request_key,i.user_id
            FROM bookings b FULL JOIN booking_idempotency i ON i.booking_id=b.id
        """).fetchall()
        seats = conn.execute("""
            SELECT t.id,t.available_seats,v.seat_capacity,v.seat_capacity
            FROM trips t LEFT JOIN vehicles v ON t.vehicle_id=v.id
        """ if phase == "phase1" else """
            SELECT t.id,t.available_seats,t.seat_capacity,v.seat_capacity
            FROM trips t LEFT JOIN vehicles v ON t.vehicle_id=v.id
        """).fetchall()
    occupied = Counter(row[2] for row in expected if row[5] != "CANCELLED")
    target = {(t.id, driver.CAPACITY - occupied[t.id], driver.CAPACITY, driver.CAPACITY) for t in trips}
    violations = len(set(seats) ^ target) + sum(r[1] < 0 for r in seats)
    return dict(passed=not violations and len({r[0] for r in expected}) == len(expected)
                and Counter(expected) == Counter(actual), persisted=len(actual), acknowledged=len(expected),
                states=dict(Counter(r[5] for r in actual)), seat_mismatches=violations)


def regular_served(sample, size):
    return (driver.valid_sample(sample) and sample["success"] == size
            and sample.get("hold_latency", {}).get("count") == size)


def burst_diagnostic(report, control, size):
    """Check execution and integrity only. The fixed Phase 2 runner grades ASR-02."""
    during = report["regular_during_hotspot"]
    matched = control["schedule_sha256"] == during["schedule_sha256"]
    report.update(regular_alone=control, regular_schedule_match=matched, purpose="diagnostic",
                  hold_target_met=None)
    report["clean_run"] &= matched and control["clean_run"] and all(
        regular_served(r, size) for r in (control, during))
    return dict(round=report["round"], profile=report["profile"], clean=report["clean_run"],
                purpose="diagnostic", hold_target_met=None,
                alone_hold_p95_ms=control.get("hold_latency", {}).get("p95_ms"),
                during_hold_p95_ms=during.get("hold_latency", {}).get("p95_ms"))


def clean(report):
    return (report["oracle"]["passed"] and driver.valid_sample(report) and report.get("fresh", True)
            and report.get("journey", {}).get("valid", True) and report.get("filled", True)
            and ("warmup" not in report or
                 (driver.valid_sample(report["warmup"]) and report["warmup"].get("fresh", True))))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", choices=PAIRED + JOURNEYS + BURSTS, nargs="+", default=("mixed", "journey-high"))
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pg-port", default=55433, type=int)
    parser.add_argument("--client-cpus", default=0, type=int)
    parser.add_argument("--rounds", default=3, type=int)
    parser.add_argument("--smoke", action="store_true")
    cfg = parser.parse_args()
    # Only the extended CLI needs the extra rate. Importing the module leaves the reference suite intact.
    driver.PROFILES["peak-write"] = PEAK_WRITE
    proc = psutil.Process()
    affinity = proc.cpu_affinity()
    if (not 0 <= cfg.client_cpus < len(affinity) or cfg.rounds < 1 or not 1 <= cfg.pg_port <= 65535
            or len(set(cfg.profile)) != len(cfg.profile)):
        parser.error("Check CPU budget, PG port, rounds and unique profiles")
    cfg.seconds, cfg.warmup, cfg.hot_clients, cfg.regular_clients = (3, 1, 45, 5) if cfg.smoke else (120, 30, 160, 20)
    cfg.users, cfg.trips = (400, 800) if cfg.smoke else (10000, 50000)
    if cfg.smoke:
        cfg.rounds = 1
    server = affinity[:-cfg.client_cpus] if cfg.client_cpus else []
    kit = driver.verify(driver.ROOT)
    cfg.output.mkdir(parents=True, exist_ok=False)
    first_day = datetime.now(driver.VIETNAM).date() + timedelta(days=30)
    driver.save(cfg.output / "environment.json", dict(kit=kit, settings=vars(cfg), first_day=first_day,
            scenarios={p: driver.paired_scenario(p) for p in cfg.profile},
            harness=driver.digest(Path(__file__)), server_cpus=server, jvm_args=driver.JVM_ARGS))
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    templates = {}

    def database(phase=None):
        return driver.database(cfg.pg_port, "busbooking_test", templates[phase]["dbname"] if phase else "template0")

    def backend(phase, db, log):
        path = driver.JARS[phase]
        jar = driver.ROOT / path
        if driver.digest(jar) != kit["sha256"][path]:
            raise ValueError("JAR changed")
        log.parent.mkdir(parents=True, exist_ok=True)
        return driver.backend(jar, db, key, log, 600, server, phase=phase)

    async def prepare(phase):
        folder = cfg.output / "preflight" / phase
        db = templates[phase]
        async with backend(phase, db, folder / "migration.log"):
            pass
        users, trips = driver.seed(db, cfg.users, cfg.trips, first_day, phase)
        with database(phase) as (clone, _):
            async with backend(phase, clone, folder / "backend.log") as url:
                evidence = await driver.preflight(url, trips)
        fixture = json.dumps([users, [vars(t) for t in trips]], default=str, sort_keys=True).encode()
        evidence["fixture_sha256"] = hashlib.sha256(fixture).hexdigest()
        return users, trips, evidence

    async def measure(phase, profile, folder, control=False):
        with database(phase) as (db, version):
            if profile in JOURNEYS:
                credentials = prepare_logins(db, phase, users[-1:] if cfg.smoke else users[-10:])
            async with backend(phase, db, folder / "backend.log") as url:
                if cfg.client_cpus:
                    proc.cpu_affinity(affinity[-cfg.client_cpus:])
                try:
                    if profile == "mixed":
                        result, records = await mixed(url, phase, users, trips, key, cfg)
                    elif profile == "peak-write":
                        result, records = await driver.workload(url, phase, profile, users, trips, key, cfg)
                    elif profile in JOURNEYS:
                        result, records, extra = await journey(url, phase, profile, users, trips, key, cfg, credentials)
                    else:
                        result, records, extra = await burst(url, profile, users, trips, key, cfg, control)
                finally:
                    if cfg.client_cpus:
                        proc.cpu_affinity(affinity)
            if profile in PAIRED:
                oracle = driver.reconcile(db, records, phase, {t.id for t in trips})
            else:
                state = "CANCELLED" if profile in JOURNEYS else "HELD"
                oracle = reconcile_states(db, records, extra, state, trips, phase)
        result.update(scenario=driver.paired_scenario(profile), phase=phase, profile=profile, postgres_version=version, oracle=oracle)
        result["clean_run"] = clean(result)
        return result

    pairs, singles, checks = [], [], {}
    with ExitStack() as stack:
        for phase in driver.PHASES:
            templates[phase], _ = stack.enter_context(database())
            users, trips, checks[phase] = asyncio.run(prepare(phase))
        if checks["phase1"] != checks["phase2"]:
            raise ValueError("Fixture or public API mismatch")
        driver.save(cfg.output / "preflight.json", checks)
        print("API preflight passed", flush=True)
        for number in range(1, cfg.rounds + 1):
            for profile in cfg.profile:
                phases = ("phase2",) if profile in BURSTS else driver.PHASES
                results = []
                for phase in phases if number % 2 else reversed(phases):
                    folder = cfg.output / f"round-{number}" / profile / phase
                    if profile in BURSTS:
                        control = asyncio.run(measure(phase, profile, folder / "control", True))
                        driver.save(folder / "control" / "summary.json", control)
                    report = asyncio.run(measure(phase, profile, folder))
                    report["round"] = number
                    if profile in BURSTS:
                        singles.append(burst_diagnostic(report, control, cfg.regular_clients))
                    driver.save(folder / "summary.json", report)
                    results.append(report)
                    print(number, profile, phase, "clean" if report["clean_run"] else "check summary", flush=True)
                if profile not in BURSTS:
                    match = driver.schedule_signatures(results[0]) == driver.schedule_signatures(results[1])
                    pairs.append(dict(scenario=driver.paired_scenario(profile), round=number, profile=profile, schedule_match=match,
                                      comparable=match and all(r["clean_run"] for r in results)))
                driver.save(cfg.output / "comparison.json", dict(pairs=pairs, singles=singles))
    return int(not all(p["comparable"] for p in pairs) or
               any(not s["clean"] for s in singles))


if __name__ == "__main__":
    raise SystemExit(main())
