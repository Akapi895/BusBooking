"""S8: independent Phase 2 experiments at fixed hardware, one variable per series."""
import asyncio
import json
from pathlib import Path
from statistics import median

from .adaptive import classify
from .common import effective_cpus, jwt, save
from .fixtures import Fixtures
from .runner import Runner
from .scenarios import describe

USERS = (50, 100, 200)
RATES = (5, 10, 20)
VOLUMES = (100_000, 1_000_000, 5_000_000)
REPEATS = 3
FIXTURE = {"users": 10_000, "trips": 50_000, "capacity": 40}


def plan():
    # One shared reference at 10 holds/s and 100k bookings.
    levels = [(vu, None, VOLUMES[0]) for vu in USERS]
    levels += [(None, rate, VOLUMES[0]) for rate in RATES]
    levels += [(None, 10, size) for size in VOLUMES[1:]]
    for repeat in range(1, REPEATS + 1):
        for vu, rate, size in (levels if repeat % 2 else reversed(levels)):
            yield dict(round=repeat, vu=vu, holds_s=rate, history=size)


def historical_trips(conn):
    # Keep the number of completed trips constant, including at the smallest volume.
    conn.execute("""
        INSERT INTO trips(route_id, vehicle_id, departure_time, arrival_time, price,
                          seat_capacity, available_seats, status)
        SELECT 1+g%100, 1+g%100, d, d+interval '2 hours', 150000, 40, 40, 'COMPLETED'
        FROM (SELECT g, current_date-interval '2 days'-(g/100)*interval '4 hours' AS d
              FROM generate_series(0,124999) g) slots ORDER BY g
    """)


def seed_history(rt, first_user, start, size):
    # Full trips, one seat per USER per trip. Commit bounded batches outside the timing window.
    for lo in range(start, size, 100_000):
        with rt.connect() as conn:
            hi = min(size, lo + 100_000)
            conn.execute("""
                INSERT INTO bookings(booking_code,user_id,trip_id,passenger_name,passenger_phone,
                                     quantity,unit_price,total_amount,status,booked_at)
                SELECT 'S8-'||uid||'-'||g, uid, t.id, 'History', '0901234567', 1, 150000, 150000,
                       'CONFIRMED', t.departure_time-interval '1 day'
                FROM (SELECT g, %s+mod(g,10000) AS uid FROM generate_series(%s,%s) g) seats
                JOIN trips t ON t.id=50001+g/40 ORDER BY g
            """, (first_user, lo, hi - 1))
            conn.execute("UPDATE trips SET available_seats=0 WHERE id BETWEEN %s AND %s",
                         (50001 + lo // 40, 50000 + hi // 40))
    with rt.connect() as conn:
        conn.execute("ANALYZE")
        counts = conn.execute("""
            SELECT count(*), count(DISTINCT user_id) FROM bookings WHERE status='CONFIRMED'
        """).fetchone()
        if counts != (size, FIXTURE["users"]):
            raise RuntimeError("Unexpected S8 booking fixture")


def prepare(rt, fx):
    if rt.config["fixture"] != FIXTURE:
        raise ValueError("S8 requires the standard 10000 USER / 50000 trip / 40 seat fixture")
    pairs = [(i, j) for i in range(10) for j in range(20, 30)]
    data = fx.prepare(snapshot=False, route_pairs=pairs)
    users = data["users"]
    if users != list(range(users[0], users[0] + len(users))):
        raise RuntimeError("S8 requires contiguous fixture users")
    with rt.connect() as conn:
        day = conn.execute("SELECT min(departure_time)::date FROM trips").fetchone()[0]
        historical_trips(conn)
    seed_history(rt, users[0], 0, VOLUMES[0])
    return day, [(u, "Bearer " + jwt(u, rt.secret)) for u in users]


def fixed_trial(rt, day, tokens, spec, seconds=120):
    from run_read_mix import CLOCK, SEARCHES, measure, pacing_clock, reconcile
    size = spec["history"]
    with pacing_clock():
        reports, acks, delay = asyncio.run(measure(
            rt.url, tokens, day, seconds, SEARCHES, CLOCK(), 200,
            hold_rate=spec["holds_s"], history_per_user=size // FIXTURE["users"]))
    ok = reconcile(rt.dsn, acks, history=size)
    steady = reports["steady"]
    if not ok or any(reports[k]["correctness_failures"] for k in ("cold", "steady")):
        status = "CORRECTNESS_FAILURE"
    elif not steady["generator_valid"] or "abort" in reports:
        status = "INCOMPLETE"
    else:
        status = "PASS" if steady["passed"] else "SLO_BREACH"
    return dict(status=status, reconciled=ok, delay_ms=delay, **reports)


def retryable(result, load):
    """Only replace invalid generator samples. Never hide observed application failures."""
    if result["status"] not in {"GENERATOR_LIMITED", "ENVIRONMENT_LIMITED", "INCOMPLETE"}:
        return False
    if "stats" in result:
        stats = result["stats"]
        if (result.get("oracle", {}).get("status") != "PASS" or stats.get("unexpected_errors")
                or stats.get("all_phase_errors") or not stats.get("complete")
                or result.get("stop_reason") not in (None, "ENVIRONMENT_LIMITED")):
            return False
        # A generator flag must not conceal an otherwise failing latency or correctness check.
        clean = dict(stats, generator_limited=False, target_not_maintained=False)
        return (result["status"] == "ENVIRONMENT_LIMITED" or stats.get("generator_limited", False)) and (
            classify(clean, load, result["oracle"]) == "PASS")
    if not result.get("reconciled") or "abort" in result:
        return False
    windows = [result["cold"], result["steady"]]
    return (not result["steady"]["generator_valid"]
            and all(w["latency_pass"] and w["accounted"] and w["throughput_pass"]
                    and not w["errors"] and not w["correctness_failures"] for w in windows))


def run_trial(rt, runner, day, tokens, spec):
    if spec["vu"]:
        return runner.stage("mixed", spec["vu"], 120, "scalability", worker_override=2)
    rt.restore(before_start=lambda: seed_history(rt, tokens[0][0], VOLUMES[0], spec["history"]))
    return fixed_trial(rt, day, tokens, spec)


def measured_trial(rt, runner, day, tokens, spec, index):
    result = run_trial(rt, runner, day, tokens, spec)
    previous = None
    if retryable(result, runner.load) and effective_cpus()["effective"] >= (2 if spec["vu"] else 1):
        # Remain in this session, with identical spec, worker count, ordering and runtime.
        previous = f"scalability/invalid-{index:02d}.json"
        save(rt.root / previous, dict(scenario="S8", specification=spec, result=result))
        result = run_trial(rt, runner, day, tokens, spec)
    path = f"scalability/{index:02d}.json"
    save(rt.root / path, dict(scenario="S8", specification=spec, result=result, previous=previous))
    return result, path, previous


def run(rt):
    rt.setup()
    fx = Fixtures(rt)
    day, tokens = prepare(rt, fx)
    rt.snapshot()
    runner = Runner(rt, fx, Path(__file__).resolve().parents[1])
    trials = []
    for index, spec in enumerate(plan(), 1):
        result, path, previous = measured_trial(rt, runner, day, tokens, spec, index)
        if spec["vu"]:
            if "stats" not in result:
                raise RuntimeError("S8 USER stage unavailable")
            stats = result["stats"]
            metrics = dict(read=stats["read_p95_ms"], write=stats["write_p95_ms"])
            throughput = stats["successful_rps"]
            errors = stats["unexpected_errors"]
        else:
            metrics = {k: v["p95"] for k, v in result["steady"]["metrics"].items() if k != "lag"}
            throughput = result["steady"]["successful_holds_per_second"]
            errors = sum(result["steady"]["errors"].values())
        trials.append(dict(**spec, status=result["status"], metrics=metrics, evidence=path, previous=previous,
                           throughput=throughput, errors=errors))
        save(rt.root / "scalability.json", trials)
        print("S8", index, spec, result["status"], flush=True)
        if result["status"] == "CORRECTNESS_FAILURE":
            break


def build(root):
    root = Path(root)
    def read(name, default):
        path = root / (name + ".json")
        return json.loads(path.read_text(encoding="utf-8")) if path.exists() else default

    trials = read("scalability", [])
    cleanup = read("cleanup", {}).get("status", "UNKNOWN")
    specs = list(plan())
    complete = [{k: trial.get(k) for k in ("round", "vu", "holds_s", "history")}
                for trial in trials] == specs
    passed = complete and all(t["status"] == "PASS" for t in trials) and cleanup == "PASS" and not read("fatal", None)
    groups = {}
    lines = ["# S8 · Scalability", "", f"Trials {len(trials)}/{len(specs)} · Cleanup {cleanup}",
             "", "User throughput counts successful HTTP requests/s. Transaction and Data count successful holds/s.",
             "", "| Series | Level | Passed | Median steady P95 (ms) | Median throughput | Errors |",
             "|---|---:|---:|---|---:|---:|"]
    for axis, levels, field in (("User", USERS, "vu"), ("Transaction", RATES, "holds_s"),
                                ("Data", VOLUMES, "history")):
        groups[axis] = {}
        for level in levels:
            rows = [t for t in trials if t[field] == level and
                    (axis != "Transaction" or t["history"] == VOLUMES[0]) and
                    (axis != "Data" or t["holds_s"] == 10)]
            valid = len(rows) == REPEATS and {r["round"] for r in rows} == set(range(1, REPEATS+1))
            valid = valid and all(t["status"] in ("PASS", "SLO_BREACH") for t in rows)
            names = ("read", "write") if axis == "User" else ("pair", "history", "hold")
            medians = {k: median(t["metrics"][k] for t in rows) for k in names
                       if valid and all(t["metrics"].get(k) is not None for t in rows)}
            count = sum(t["status"] == "PASS" for t in rows)
            throughput = median(t["throughput"] for t in rows) if valid else None
            errors = sum(t["errors"] for t in rows)
            passed = passed and valid and len(medians) == len(names)
            groups[axis][level] = dict(passed=count, trials=len(rows), median_p95_ms=medians,
                                       median_throughput=throughput, errors=errors,
                                       throughput_unit="requests/s" if axis == "User" else "holds/s")
            times = ", ".join(f"{k} {v:.2f}" for k, v in medians.items()) or "incomplete"
            rate = f"{throughput:.2f}" if throughput is not None else "—"
            lines.append(f"| {axis} | {level} | {count}/{REPEATS} | {times} | {rate} | {errors} |")
    retries = [t["previous"] for t in trials if t.get("previous")]
    if retries:
        lines += ["", "Invalid attempts retained before one selective retry:", *("- " + p for p in retries)]
    summary = dict(mode="scalability", invalid_attempts=retries, cleanup_status=cleanup, fatal=read("fatal", None),
                   overall_status="SCALABILITY_PASS" if passed else "FAIL_OR_INCOMPLETE",
                   scenarios={"S8": dict(**describe("S8"), status="PASS" if passed else "FAIL_OR_INCOMPLETE",
                                         series=groups)})
    save(root / "summary.json", summary)
    lines.insert(2, summary["overall_status"])
    (root / "REPORT.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return summary
