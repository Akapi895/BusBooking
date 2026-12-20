"""Optional paired diagnostics on one verified Phase 2 JAR, independent of the Comparative Performance Testing suite."""
import argparse
import asyncio
import base64
from collections import Counter
from contextlib import asynccontextmanager
from datetime import datetime, timedelta
import json
from pathlib import Path
import secrets
import socket
from statistics import median
from time import perf_counter

import aiohttp
import psycopg

import run as driver
from extended import prepare_logins

ARMS = {"cache": ("off", "on"), "login": ("baseline", "with_login")}
ADRS = {"cache": ["ADR-002", "ADR-008"], "login": ["ADR-009"]}
LOGIN_RATE = 2
LOGIN_IP_LIMIT = 150


def counters(text):
    totals = Counter()
    for line in text.splitlines():
        if not line or line.startswith("#"):
            continue
        name = line.split("{", 1)[0].split()[0]
        if name == "catalogue_cache_requests_total" and 'result="hit"' in line:
            totals["hits"] += float(line.split()[-1])
        elif name in ("hikaricp_connections_acquire_seconds_count", "hikaricp_connections_acquire_seconds_sum"):
            totals[name.rsplit("_", 1)[1]] += float(line.split()[-1])
    if not {"hits", "count", "sum"} <= totals.keys():
        raise ValueError(f"Missing cache or connection metrics: {sorted(totals)}")
    return totals


def enable_sql(db):
    # Only the temporary template, never change server settings or reset shared counters.
    with psycopg.connect(**db) as conn:
        if "pg_stat_statements" not in conn.execute("SHOW shared_preload_libraries").fetchone()[0]:
            return False
        try:
            conn.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements")
        except (psycopg.errors.InsufficientPrivilege, psycopg.errors.FeatureNotSupported):
            return False
        return True


async def snapshot(port, db, sql_enabled):
    url = f"http://127.0.0.1:{port}/actuator/prometheus"
    async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=10)) as session:
        async with session.get(url, allow_redirects=False) as response:
            response.raise_for_status()
            values = counters(await response.text())
    if sql_enabled:
        with psycopg.connect(**db) as conn:
            values["sql"] = int(conn.execute("""
                SELECT coalesce(sum(calls),0) FROM pg_stat_statements
                WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database())
                  AND query NOT ILIKE '%pg_stat_statements%'
            """).fetchone()[0])
    return values


def changes(before, after, enabled):
    hits = after["hits"] - before["hits"]
    count = after["count"] - before["count"]
    duration = after["sum"] - before["sum"]
    calls = after["sql"] - before["sql"] if "sql" in before else None
    valid = (hits > 0 if enabled else hits == 0) and count > 0 and duration >= 0
    return dict(cache_hits=hits, acquisitions=count, mean_acquire_ms=1000 * duration / count if count else None,
                sql_calls=calls if calls is not None and calls >= 0 else None, valid=valid)


async def logins(url, credentials):
    password, accounts = credentials
    latency, lag, errors = [], [], Counter()

    async def login(email, due):
        lag.append(max(0, (perf_counter() - due) * 1000))
        try:
            body = await driver.request(http, "POST", "/api/auth/login", 200,
                                    json=dict(email=email, password=password))
            if isinstance(body, dict) and body.get("token"):
                latency.append((perf_counter() - due) * 1000)
            else:
                errors["missing_token"] += 1
        except driver.InvalidResponse as exc:
            errors[str(exc.args[0])] += 1
        except (TimeoutError, aiohttp.ClientError) as exc:
            errors[type(exc).__name__] += 1

    async with aiohttp.ClientSession(base_url=url, timeout=aiohttp.ClientTimeout(total=driver.TIMEOUT_SECONDS),
                                     cookie_jar=aiohttp.DummyCookieJar()) as http, asyncio.TaskGroup() as tasks:
        start = perf_counter()
        for i, uid in enumerate(sorted(accounts)):
            due = start + i / LOGIN_RATE
            await driver.wait_until(due)
            tasks.create_task(login(accounts[uid], due))
    late = sum(delay > driver.LATE_MS for delay in lag)
    return dict(latency=driver.points(latency), errors=dict(errors), scheduler_lag=driver.points(lag),
                late_over_100ms=late, generator_valid=late <= driver.MAX_LATE_RATIO * len(accounts))


def valid(report, expected_logins):
    login = report.get("login")
    return (all(driver.valid_sample(x) and not x["sold_out"] for x in (report, report["warmup"]))
            and report["oracle"]["passed"] and report["metrics"]["valid"]
            and (login is None if not expected_logins else
                 bool(login and login["generator_valid"] and not login["errors"]
                      and login["latency"]["count"] == expected_logins)))


async def trial(cfg, template, users, trips, key, credentials, experiment, arm, folder):
    folder.mkdir(parents=True)
    ttl = "0" if arm == "off" else "30s"
    limit = LOGIN_IP_LIMIT if experiment == "login" else None
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    extra = dict(snapshot_ttl=ttl, login_ip_limit=limit)
    with driver.database(cfg.pg_port, cfg.pg_user, template["dbname"]) as (db, _):
        async with driver.backend(cfg.jar, db, key, folder / "backend.log", 600, [], phase="phase2",
                              management_port=port, catalogue_ttl=ttl, login_limit=limit) as url:
            preflight = await driver.preflight(url, trips)
            driver.save(folder / "preflight.json", preflight)

            @asynccontextmanager
            async def measure():
                before = await snapshot(port, db, cfg.sql_enabled)
                async with asyncio.TaskGroup() as tasks:
                    if arm == "with_login":
                        task = tasks.create_task(logins(url, credentials))
                    yield
                if arm == "with_login":
                    extra["login"] = task.result()
                extra["metrics"] = changes(before, await snapshot(port, db, cfg.sql_enabled), ttl != "0")

            report, records = await driver.workload(url, "phase2", "high", users, trips, key, cfg, measure_hook=measure)
        report.update(extra, oracle=driver.reconcile(db, records, "phase2", {trip.id for trip in trips}))
    report["clean_run"] = valid(report, LOGIN_RATE * cfg.seconds if arm == "with_login" else 0)
    driver.save(folder / "summary.json", report)
    return preflight, report


def compare(experiment, trials, smoke):
    (probe_a, a), (probe_b, b) = (trials[name] for name in ARMS[experiment])
    schedule = driver.schedule_signatures(a) == driver.schedule_signatures(b)
    ok = probe_a == probe_b and schedule and a["clean_run"] and b["clean_run"]
    row = dict(preflight_match=probe_a == probe_b, schedule_match=schedule, comparable=ok)
    if ok and not smoke:
        row["p95_delta_ms"] = {op: b["latency"][op]["p95_ms"] - a["latency"][op]["p95_ms"]
                               for op in (*driver.READ_MIX, "booking")}
        if experiment == "login":
            row["login_p95_ms"] = b["login"]["latency"]["p95_ms"]
            row["login_within_500ms"] = row["login_p95_ms"] <= 500
    return row


async def execute(cfg, result):
    manifest = driver.verify(driver.ROOT)
    cfg.jar = driver.ROOT / driver.JARS["phase2"]
    cfg.output.mkdir(parents=True, exist_ok=False)
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    with driver.database(cfg.pg_port, cfg.pg_user) as (template, version):
        cfg.sql_enabled = enable_sql(template)
        result.update(phase2=manifest["commits"]["phase2"], jar_sha256=manifest["sha256"][driver.JARS["phase2"]],
                      postgres=version, pg_stat_statements=cfg.sql_enabled)
        async with driver.backend(cfg.jar, template, key, cfg.output / "migration.log", 600, [], phase="phase2"):
            pass
        first_day = datetime.now(driver.VIETNAM).date() + timedelta(days=30)
        users, trips = driver.seed(template, 400 if cfg.smoke else 10000, 800 if cfg.smoke else 50000,
                               first_day, "phase2")
        n = LOGIN_RATE * cfg.seconds
        credentials = prepare_logins(template, "phase2", users[-n:]) if "login" in result["experiments"] else None
        for name, data in result["experiments"].items():
            data["pairs"] = []
            for number, order in enumerate(data["orders"], 1):
                trials = {}
                for arm in order:
                    folder = cfg.output / name / f"round-{number}" / arm
                    print(folder, flush=True)
                    trials[arm] = await trial(cfg, template, users[:-n], trips, key, credentials, name, arm, folder)
                data["pairs"].append(compare(name, trials, cfg.smoke))
                data["comparable_pairs"] = sum(row["comparable"] for row in data["pairs"])
                if not cfg.smoke and data["comparable_pairs"] == 3:
                    data["median_p95_delta_ms"] = {
                        op: median(row["p95_delta_ms"][op] for row in data["pairs"])
                        for op in (*driver.READ_MIX, "booking")}
                driver.save(cfg.output / "adr.json", result)
    return all(data["comparable_pairs"] == len(data["orders"]) for data in result["experiments"].values())


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--experiment", choices=[*ARMS, "all"], required=True)
    parser.add_argument("--plan", action="store_true")
    parser.add_argument("--smoke", action="store_true")
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--pg-user", default="busbooking_test")
    parser.add_argument("--output", type=Path)
    cfg = parser.parse_args(argv)
    cfg.warmup, cfg.seconds = (1, 3) if cfg.smoke else (30, 120)
    result = dict(smoke=cfg.smoke, phase="phase2", profile="high", rates=driver.rates("high", cfg.smoke),
                  warmup_seconds=cfg.warmup, measure_seconds=cfg.seconds, experiments={})
    for name, arms in ARMS.items():
        if cfg.experiment in ("all", name):
            data = dict(adrs=ADRS[name], orders=[arms] if cfg.smoke else [arms, arms[::-1], arms])
            if name == "login":
                data.update(logins_per_second=LOGIN_RATE, expected_logins=LOGIN_RATE * cfg.seconds,
                            login_ip_limit=LOGIN_IP_LIMIT)
            result["experiments"][name] = data
    if cfg.plan:
        print(json.dumps(result, indent=2))
        return 0
    if not cfg.output or not 1 <= cfg.pg_port <= 65535:
        parser.error("Provide a new --output directory and a valid PostgreSQL port")
    return 0 if asyncio.run(execute(cfg, result)) else 1


if __name__ == "__main__":
    raise SystemExit(main())
