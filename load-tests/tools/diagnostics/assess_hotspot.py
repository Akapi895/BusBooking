"""Check the measured ASR-02 burst criteria separately from inventory correctness."""
import argparse
import json
import re
from pathlib import Path
from statistics import median

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.slo import WRITE_P95_MS


def regular_p95_pass(burst):
    # Recompute from measurements, including summaries that used the old relative gate.
    return all(0 < burst[group]["p95_ms"] <= WRITE_P95_MS for group in ("regular_alone", "regular_mixed"))


def growth_pct(burst):
    control = burst["regular_alone"]["p95_ms"]
    mixed = burst["regular_mixed"]["p95_ms"]
    return round(100 * (mixed / control - 1), 2) if control > 0 else None


def shortage_consistent(counts, available):
    # One seat per request on a fresh trip, no cancellations or expirations in the burst.
    return not counts.get("409", 0) or available == 0


def checks(burst, clients, regular, capacity):
    alone, mixed = burst["regular_alone"], burst["regular_mixed"]
    return {
        "shortage_consistent": shortage_consistent(burst["status_counts"], burst.get("available_seats")),
        "hot_inventory": (burst.get("available_seats") == capacity - burst["status_counts"].get("201", 0)
                          and 0 < burst["status_counts"].get("201", 0) <= capacity),
        "inventory_and_responses": all(
            group["pass"] and sum(group["status_counts"].values()) == count
            for group, count in ((burst, clients), (alone, regular), (mixed, regular))
        ) and not burst["unattributed_503"],
        "request_bindings": all(g.get("request_bindings_verified") is True for g in (burst, alone, mixed)),
        # Each regular request targets a fresh trip. Fast rejections are not successful holds.
        "regular_served": all(g["status_counts"].get("201", 0) == regular for g in (alone, mixed)),
        "regular_p95": regular_p95_pass(burst),
    }


def diagnostics(rows):
    return {
        "regular_p95_growth_pct": [growth_pct(r) for r in rows],
        "growth_over_20pct": [i for i, r in enumerate(rows, 1)
                              if r["regular_mixed"]["p95_ms"] > 1.2 * r["regular_alone"]["p95_ms"]],
        "hot_p99_over_2s": [i for i, r in enumerate(rows, 1) if r["p99_ms"] > 2000],
        "all_seats_held_ms": [r["all_seats_held_ms"] for r in rows],
        "not_filled": [i for i, r in enumerate(rows, 1) if r["all_seats_held_ms"] is None],
    }


def assess(data):
    report = {}
    for jvm, run in data["runs"].items():
        rows = run.get("bursts", [run])
        results = [checks(row, data["clients"], data["regular_clients"], data["capacity"]) for row in rows]
        report[jvm] = {
            "bursts": len(rows),
            "failed_bursts": {key: [i for i, r in enumerate(results, 1) if not r[key]]
                              for key in results[0]},
            "diagnostics": diagnostics(rows),
            "hot_final_unexpected": sum(sum(r.get("unexpected_responses", {}).values()) for r in rows),
            "regular_max_p95_ms": {group: max(r[group]["p95_ms"] for r in rows)
                                   for group in ("regular_alone", "regular_mixed")},
            "hot_first_503": sum(r["first_status_counts"].get("503", 0) for r in rows),
            "hot_final_503": sum(r["status_counts"].get("503", 0) for r in rows),
            "hot_max_p99_ms": max(r["p99_ms"] for r in rows),
            "regular_median_p95_ms": {group: median(r[group]["p95_ms"] for r in rows)
                                      for group in ("regular_alone", "regular_mixed")},
        }
    passed = all(not any(run["failed_bursts"].values()) for run in report.values())
    # Raw bursts remain useful for diagnostics, but cannot certify a steady-state pair.
    warm = data["runs"].get("1", {}).get("warmup", {})
    holds = warm.get("holds", {})
    eligible = (data.get("steady_state") is True and set(report) == {"1"}
                and report["1"]["bursts"] == 1 and data["clients"] == 160
                and data["regular_clients"] == 20 and data["capacity"] == 40 and data.get("retry") is True
                and warm.get("seconds") == 30 and warm.get("read_status") == {"200": 1500}
                and holds.get("status_counts") == {"201": 30} and holds.get("pass") is True
                and holds.get("inventory_verified") is True and holds.get("request_bindings_verified") is True)
    return {"jar_sha256": data["jar_sha256"], "profiles": data.get("profiles"), "runs": report,
            "burst_checks_pass": passed, "asr02_pair_pass": passed if eligible else None}


def compare(a, b):
    hashes = [d.get("jar_sha256", "") for d in (a, b)]
    if any(not isinstance(h, str) or not re.fullmatch(r"[0-9a-fA-F]{64}", h) for h in hashes):
        raise ValueError("Both reports must include a valid JAR SHA-256")
    if hashes[0].lower() == hashes[1].lower():
        raise ValueError("Paired Comparison requires two distinct JAR builds")
    if any(not isinstance(d.get("profiles"), list) for d in (a, b)):
        raise ValueError("Missing Spring profiles in benchmark report")
    if sorted(a["profiles"]) != sorted(b["profiles"]):
        raise ValueError("Spring profiles must match, including request-timing")
    if a.get("warm_regular", False) != b.get("warm_regular", False):
        raise ValueError("Regular HTTP warm-up must match")
    if a.get("cpu_layout") != b.get("cpu_layout") or a.get("admission_overrides") != b.get("admission_overrides"):
        raise ValueError("CPU layout and admission overrides must match")
    config = ("clients", "regular_clients", "capacity", "retry", "dispatch")
    if any(a[k] != b[k] for k in config) or not a["retry"] or not a["regular_clients"]:
        raise ValueError("Expected matching mixed workloads with retry")
    counts = {len(run.get("bursts", [run])) for data in (a, b) for run in data["runs"].values()}
    if len(counts) != 1 or 0 in counts or any(set(d["runs"]) != {"1", "2", "3"} for d in (a, b)):
        raise ValueError("Expected equal, nonempty bursts for 1, 2 and 3 JVMs")
    return {"cpu_layout": a.get("cpu_layout"), "workload": {k: a[k] for k in config}, "A": assess(a), "B": assess(b),
            "acceptance": {"regular_p95_ms": WRITE_P95_MS, "regular_success_required": True},
            "load_profile_rates": "not measured"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("summaries", nargs=2, type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = compare(*(json.loads(path.read_text(encoding="utf-8")) for path in args.summaries))
    except ValueError as exc:
        parser.error(str(exc))
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    raise SystemExit(0 if result["B"]["burst_checks_pass"] else 1)
