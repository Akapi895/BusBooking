"""Paired HTTP write and hotspot benchmark against isolated local PostgreSQL clones."""
import argparse
import asyncio
import base64
import os
from pathlib import Path
import secrets
from statistics import median
import time

import aiohttp
import psycopg
import psutil

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest, jwt, save
from bbtest.contracts import booking_valid
from bbtest.slo import write_p95_pass
from run_hotspot_scaling import backend, group_report, scratch_database, send_burst
from run_read_mix import quantiles, seed

CLIENTS = 12
WARMUP = 120
CYCLES = 1200
BURSTS = 3
HOT_CLIENTS = 160


async def lifecycle(client, headers, trip, user, samples):
    path = "/api/bookings"
    payload = dict(tripId=trip, quantity=1, passengerName="PC Rider", passengerPhone="0901234567")
    booking_id = None
    for action, state in (("hold", "HELD"), ("confirm", "CONFIRMED"), ("cancel", "CANCELLED")):
        start = time.perf_counter()
        if action == "hold":
            request = client.post(path, json=payload, headers={**headers, "Idempotency-Key": f"cycle-{trip}"})
        elif action == "confirm":
            request = client.post(f"{path}/{booking_id}/confirm", headers=headers)
        else:
            request = client.delete(f"{path}/{booking_id}", headers=headers)
        async with request as response:
            if response.status != (201 if action == "hold" else 200):
                raise RuntimeError(f"{action} returned {response.status} for trip {trip}")
            body = await response.json()
        samples[action].append((time.perf_counter() - start) * 1000)
        if action == "hold":
            if not booking_valid(body, user, trip, 1, 150000):
                raise ValueError("Invalid hold")
            booking_id = body["id"]
        if (body["id"], body["tripId"], body["status"], body["totalAmount"]) != (booking_id, trip, state, 150000):
            raise ValueError(f"Invalid {action} response")
    return booking_id, user, trip, f"cycle-{trip}"


async def writes(url, users, key, warmup, cycles):
    headers = [{"Authorization": "Bearer " + jwt(user, key)} for user in users[:CLIENTS]]
    rows = []
    async with aiohttp.ClientSession(base_url=url, timeout=aiohttp.ClientTimeout(total=15)) as client:
        async def worker(i, offset, count, samples):
            for n in range(i, count, CLIENTS):
                rows.append(await lifecycle(client, headers[i], offset + n, users[i], samples))

        for offset, count in ((1, warmup), (1 + warmup, cycles)):
            samples = {k: [] for k in ("hold", "confirm", "cancel")}
            start = time.perf_counter()
            await asyncio.gather(*(worker(i, offset, count, samples) for i in range(CLIENTS)))
            elapsed = time.perf_counter() - start
    return rows, {"cycles_s": round(cycles / elapsed, 2),
                  **{k: quantiles(values) for k, values in samples.items()}}


def booking_calls(conn):
    # Count direct reads and writes on bookings in this isolated clone only.
    return dict(conn.execute("""
        SELECT lower(substring(query from '^[A-Za-z]+')), sum(calls)::bigint
        FROM pg_stat_statements
        WHERE dbid = (SELECT oid FROM pg_database WHERE datname = current_database())
          AND (query ~* '^select[[:space:]].*from[[:space:]]+bookings[[:space:]]' OR query ~* '^update[[:space:]]+bookings[[:space:]]')
          AND query NOT ILIKE '%pg_stat_statements%'
        GROUP BY 1
    """).fetchall())


def run(url, users, key, db, args):
    with psycopg.connect(**db, autocommit=True) as conn:
        stats = 'pg_stat_statements' in conn.execute("SHOW shared_preload_libraries").fetchone()[0].split(',')
        if stats:
            conn.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements")
            before = booking_calls(conn)
    rows, result = asyncio.run(writes(url, users, key, args.warmup, args.cycles))
    with psycopg.connect(**db, autocommit=True) as conn:
        if stats:
            result["booking_sql_calls_including_warmup"] = {
                kind: n - before.get(kind, 0) for kind, n in booking_calls(conn).items()
            }
        persisted = conn.execute("""
            SELECT b.id, b.user_id, b.trip_id, i.request_key::text FROM bookings b
            JOIN booking_idempotency i ON i.booking_id = b.id AND i.user_id = b.user_id
            WHERE b.status = 'CANCELLED' AND b.quantity = 1 AND b.total_amount = 150000
              AND b.hold_expires_at IS NULL
        """).fetchall()
        counts = conn.execute("""
            SELECT (SELECT count(*) FROM bookings), (SELECT count(*) FROM booking_idempotency),
                   (SELECT count(*) FROM trips WHERE available_seats <> seat_capacity)
        """).fetchone()
        if counts != (len(rows), len(rows), 0) or sorted(persisted) != sorted(rows):
            raise ValueError("Write reconciliation failed")
        result["hotspot"] = []
        for i in range(BURSTS):
            outcomes = send_burst([url], users[:HOT_CLIENTS], [40001 + i] * HOT_CLIENTS, key, HOT_CLIENTS, False)
            report = group_report(conn, outcomes)
            result["hotspot"].append(report)
    result["latency_pass"] = write_p95_pass(result)
    result["hotspot_filled"] = [b["available_seats"] == 0 for b in result["hotspot"]]
    result["pass"] = result["latency_pass"] and all(b["pass"] for b in result["hotspot"])
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--candidate-jar", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--cycles", type=int, default=CYCLES)
    parser.add_argument("--warmup", type=int, default=WARMUP)
    parser.add_argument("--client-cpus", type=int, default=0)
    args = parser.parse_args()
    if args.warmup < 1 or args.cycles < 1 or args.warmup + args.cycles > 40000:
        parser.error("Use positive cycle counts totalling at most 40,000.")
    if not 1 <= args.pg_port <= 65535:
        parser.error("Invalid local PostgreSQL port")
    client = psutil.Process()
    cpus = client.cpu_affinity() if args.client_cpus else []
    if args.client_cpus and not 1 <= args.client_cpus < len(cpus):
        parser.error("Reserve at least one CPU for the JVM.")
    jars = {"A": args.jar, "B": args.candidate_jar}
    hashes = {name: digest(jar) for name, jar in jars.items()}
    if hashes["A"] == hashes["B"]:
        parser.error("Provide two distinct builds")
    admin = dict(host="127.0.0.1", port=args.pg_port, user="busbooking_test", dbname="postgres",
                 password=os.environ["PGPASSWORD"])
    key = base64.b64encode(secrets.token_bytes(32)).decode()
    args.output.mkdir(parents=True, exist_ok=False)
    runs = {}
    with scratch_database(admin) as a:
        with backend(args.jar, a, key, args.output / "migrate-A.log", {}):
            pass
        users, _ = seed(args.output, a, True)
        with scratch_database(admin, template=a["dbname"]) as b:
            with backend(args.candidate_jar, b, key, args.output / "migrate-B.log", {}):
                pass
            for pair, order in enumerate(("AB", "BA", "AB"), 1):
                for variant in order:
                    name = str(pair) + variant
                    template = a if variant == "A" else b
                    if digest(jars[variant]) != hashes[variant]:
                        raise RuntimeError("JAR changed during the benchmark")
                    with scratch_database(admin, template=template["dbname"]) as db:
                        with backend(jars[variant], db, key, args.output / f"{name}.log", {},
                                     cpu_ids=cpus[:-args.client_cpus]) as url:
                            try:
                                if cpus:
                                    client.cpu_affinity(cpus[-args.client_cpus:])
                                result = run(url, users, key, db, args)
                            finally:
                                if cpus:
                                    client.cpu_affinity(cpus)
                    runs[name] = result
                    save(args.output / f"{name}.json", result)
                    print(name, result["cycles_s"], result["pass"], flush=True)
    summary = {}
    for variant in jars:
        group = [r for k, r in runs.items() if k.endswith(variant)]
        summary[variant] = {
            "cycles_s": median(r["cycles_s"] for r in group),
            "p95_ms": {k: median(r[k]["p95"] for r in group) for k in ("hold", "confirm", "cancel")},
            "hotspot_p95_ms": median(median(b["p95_ms"] for b in r["hotspot"]) for r in group),
        }
    save(args.output / "comparison.json", dict(jars=hashes, clients=CLIENTS, warmup=args.warmup, cycles=args.cycles,
                                               client_cpus=cpus[-args.client_cpus:],
                                               hot_clients=HOT_CLIENTS, runs=runs, summary=summary))
    return 0 if all(r["pass"] for r in runs.values()) else 1


if __name__ == "__main__":
    raise SystemExit(main())
