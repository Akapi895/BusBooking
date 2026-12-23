"""Rescore raw S8 archives without editing them or starting any services."""
import argparse
import csv
import json
from pathlib import Path
from zipfile import ZipFile

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest
from bbtest.scalability import FIXTURE, plan
from bbtest.scalability_score import evaluate


def startup_count(archive, result, code):
    """Earlier runs only reported early_503. Recover counts from the same windows."""
    if "cold" in result:
        count = sum(n for key, n in result["cold"]["errors"].items() if key.endswith(f"HTTP {code}"))
    else:
        count = 0
        for i in range(result["workers"]):
            name = f"stages/{result['directory']}/worker-{i}.json"
            phases = json.loads(archive.read(name))["phases"]
            count += sum(phases[p]["status_codes"].get(str(code), 0) for p in ("ramp", "warmup"))
    if result.get(f"early_{code}", count) != count:
        raise ValueError("Inconsistent startup totals")
    return count


def diagnostics(result):
    """Counters cover the JVM lifetime. Absent instrumentation must stay missing."""
    metrics = result.get("jvm_metrics") or {}
    db = [v for k, v in metrics.items() if k.split("{", 1)[0] == "http_db_connection_timeouts_total"]
    return dict(jvm_read_queue_timeouts=metrics.get("trip_read_queue_timeouts_total"),
                jvm_http_db_timeouts=sum(db) if db else None,
                abort_s=result.get("abort", {}).get("seconds_from_start"))


def replay(path):
    with ZipFile(path) as archive:
        def read(name):
            return json.loads(archive.read(name + ".json"))

        config = read("config")
        if (config["execution_mode"] != "scalability" or config["fixture"] != FIXTURE
                or read("cleanup")["status"] != "PASS" or "fatal.json" in archive.namelist()):
            raise ValueError(f"{path}: S8 configuration, cleanup or execution failure")
        identity = (read("environment")["jar_sha256"], config, read("harness-identity"))
        trials = read("scalability")
        rows = []
        scoped = config.get("runtime", {}).get("s8_transaction20", False)
        for index, (spec, trial) in enumerate(zip(plan(scoped), trials, strict=True), 1):
            record = read(f"scalability/{index:02}")
            result = record["result"]
            if (record["specification"] != spec or any(trial[k] != value for k, value in spec.items())
                    or result["status"] != trial["status"] or record["scenario"] != "S8"):
                raise ValueError(f"{path}: inconsistent evidence at trial {index}")
            score = evaluate(spec, result, config["load"])
            if "evaluation" in result and score != result["evaluation"]:
                raise ValueError(f"{path}: live scoring differs at trial {index}")
            steady = result.get("steady", {})
            metrics = steady.get("metrics", {})
            stats = result.get("stats", {})
            read_p95 = stats.get("read_p95_ms") if spec["vu"] else max(
                (m["p95"] for name, m in metrics.items() if name not in ("hold", "lag")), default=None)
            errors = stats["unexpected_errors"] if spec["vu"] else sum(steady["errors"].values())
            if trial["errors"] != errors:
                raise ValueError(f"{path}: inconsistent error count at trial {index}")
            row = dict(scope="transaction20" if scoped else "full", trial=index, **spec, recorded_status=result["status"],
                       strict_status=score["strict_status"], slo_status=score["status"],
                       valid=score["valid"], correct=score["correct"],
                       early_500=startup_count(archive, result, 500),
                       early_503=startup_count(archive, result, 503),
                       errors=errors, max_error_ratio=score["max_error_ratio"],
                       started_reads=steady.get("started_reads"), successful_reads=steady.get("successful_reads"),
                       started_holds=steady.get("started_holds"), successful_holds=steady.get("successful_holds"),
                       read_p95_ms=read_p95, pair_p95_ms=metrics.get("pair", {}).get("p95"),
                       history_p95_ms=metrics.get("history", {}).get("p95"),
                       write_p95_ms=stats.get("write_p95_ms", metrics.get("hold", {}).get("p95")),
                       max_p99_ms=max((v for v in score["p99_ms"].values() if v is not None), default=None),
                       successful_requests_s=score.get("successful_rps"),
                       successful_reads_s=score.get("successful_reads_per_second"),
                       successful_holds_s=score.get("successful_holds_per_second"),
                       previous=record.get("previous"), jar_sha256=identity[0], **diagnostics(result))
            rows.append(row)
        return identity, rows


def export(paths, destination):
    reference = None
    seen = set()
    rows = []
    for index, path in enumerate(paths):
        checksum = digest(path)
        if checksum in seen:
            raise ValueError("Duplicate session archive")
        seen.add(checksum)
        identity, trials = replay(path)
        if reference is not None and identity != reference:
            raise ValueError("Use separate outputs for different JARs, configurations or harnesses")
        reference = identity
        rows.extend(dict(session=chr(65 + index), **row) for row in trials)
    with destination.open("x", encoding="utf-8", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
    for key in ("recorded_status", "strict_status", "slo_status"):
        print(key, sum(row[key] == "PASS" for row in rows), "/", len(rows))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", nargs="+", type=Path, help="Original S8 ZIPs in session order")
    parser.add_argument("--output", required=True, type=Path, help="New CSV, never overwrite evidence")
    args = parser.parse_args()
    export(args.archives, args.output)
