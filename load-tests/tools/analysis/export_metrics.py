"""Export compact S3, S5 and S6 evidence without altering archive verdicts."""
import argparse
import csv
import json
from pathlib import Path
from statistics import mean
from zipfile import ZipFile

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest


def collect(path, job, extract):
    receipt = json.loads(path.with_name("receipt.json").read_text(encoding="utf-8"))
    if receipt["job"] != job or receipt["sha256"] != digest(path):
        raise ValueError(f"Wrong job or digest for {path}")
    with ZipFile(path) as archive:
        tables = extract(archive)
    return {name: [dict(row, run=receipt["nonce"], sha256=receipt["sha256"]) for row in rows]
            for name, rows in tables.items()}


def freshness(archive):
    rows = []
    for pair in json.loads(archive.read("S3/comparison.json"))["pairs"]:
        if pair["profile"] != "mixed":
            continue
        for phase in ("phase1", "phase2"):
            n = pair["round"]
            v = json.loads(archive.read(f"S3/round-{n}/mixed/{phase}/summary.json"))
            result = dict(round=n, phase=phase, comparable=pair["comparable"] and pair["schedule_match"],
                          fresh=v["fresh"], stale=v["stale"], probe_errors=sum(v["probe_errors"].values()),
                          reconciled=v["oracle"]["passed"])
            for key in ("pair", "detail"):
                metric = v["first_fresh_response"][key]
                result[key + "_count"] = metric["count"]
                result[key + "_p95_ms"] = metric.get("p95_ms")
            rows.append(result)
    return {"s3-freshness": rows}


def resource_window(samples, start, duration=600):
    window = [x for x in samples if start <= x["epoch"] < start + duration]
    java = [p for x in window for p in x["processes"] if p["family"] == "java"]
    db = [x for x in window if "blocked_sessions" in x and "db_activity" in x]
    waits = [sum(count for state, event, _, count, *_ in x["db_activity"]
                 if state == "active" and event) for x in db]
    return dict(java_samples=len(java), db_samples=len(db),
                cpu_one_core_pct=mean(p["cpu_one_core_pct"] for p in java) if java else None,
                rss_mib=mean(p["rss"] for p in java) / 2**20 if java else None,
                active_waiting_mean=mean(waits) if waits else None,
                blocked_max=max((x["blocked_sessions"] for x in db), default=None))


def trial(stage):
    stats = stage["stats"]
    return dict(stage=stage["directory"], vu=stage["vu"], status=stage["status"],
                seconds=stage["measured_seconds"], requests=stats["requests"],
                successful_rps=stats["successful_rps"], read_p95_ms=stats["read_p95_ms"],
                write_p95_ms=stats["write_p95_ms"], errors=stats["unexpected_errors"],
                rejections=stats["expected_rejections"], oracle=stage["oracle"]["status"],
                bookings=stage["oracle"]["committed"])


def sustained(archive):
    summary = json.loads(archive.read("summary.json"))
    if summary["cleanup_status"] != "PASS" or summary["fatal"]:
        raise ValueError("Invalid acceptance archive")
    soak = json.loads(archive.read("endurance.json"))["soak"]
    start, end = (soak["schedule"][k] for k in ("measure_start", "measure_end"))
    if end - start < 1200:
        raise ValueError("Overlapping resource windows")
    with archive.open(f"stages/{soak['directory']}/resources.jsonl") as stream:
        samples = [json.loads(line) for line in stream]
    resources = [dict(window=label, **resource_window(samples, epoch))
                 for label, epoch in (("first_10m", start), ("last_10m", end - 600))]
    search = summary["searches"]["mixed"]
    stages = [t for t in json.loads(archive.read("stages.json"))
              if t["scenario"] == "S6" and t["workload"] == "mixed"]
    # Previous brackets can share a VU level with the final bracket.
    checks = search["confirmations"]
    last = [t for t in stages if t["label"] == "confirm"][-len(checks):]
    if not checks or len(last) != len(checks):
        raise ValueError("Missing capacity confirmations")
    for stage, expected in zip(last, checks):
        actual = trial(stage)
        if any(actual[key] != expected[key] for key in ("vu", "status", "successful_rps", "read_p95_ms", "write_p95_ms")):
            raise ValueError("Capacity history does not match the final bracket")
    final_ids = {t["directory"] for t in last}
    rows = []
    for t in stages:
        if t["label"] in ("confirm", "overload"):
            worst = max((v["p95_ms"], key) for key, v in t["stats"]["endpoints"].items()
                        if key.startswith("GET ") and v.get("p95_ms") is not None)
            rows.append(dict(**trial(t), final_confirmation=t["directory"] in final_ids,
                             slowest_read=worst[1], slowest_read_p95_ms=worst[0]))
    return {"s5-soak": [trial(soak)], "s5-resources": resources, "s6-capacity": rows}


def export(mixed, acceptance, output):
    tables = collect(mixed, "mixed", freshness)
    tables.update(collect(acceptance, "acceptance", sustained))
    output.mkdir(parents=True, exist_ok=True)
    for name, rows in tables.items():
        if not rows or (output / f"{name}.csv").exists():
            raise ValueError(f"Empty or existing table: {name}")
    for name, rows in tables.items():
        with (output / f"{name}.csv").open("x", encoding="utf-8", newline="") as stream:
            writer = csv.DictWriter(stream, fieldnames=rows[0], lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ("mixed", "acceptance", "output"):
        parser.add_argument("--" + arg, required=True, type=Path)
    export(**vars(parser.parse_args()))
