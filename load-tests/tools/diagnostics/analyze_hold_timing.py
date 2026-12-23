"""Attribute changes between paired nearest-rank P95 regular holds, in milliseconds."""
import argparse
import json
import math
from pathlib import Path
from statistics import mean

from assess_hotspot import regular_p95_pass
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import save


def p95_sample(group):
    samples = sorted(group["samples"], key=lambda row: row["client_ms"])
    row = samples[math.ceil(0.95 * len(samples)) - 1]
    if abs(row["client_ms"] - group["p95_ms"]) > 0.006:
        raise ValueError("P95 mismatch between timing samples and client report")
    if row["attempts"] != 1 or row["status"] != 201:
        raise ValueError("Retries or failures at P95 must be analyzed separately")
    result = {**row["stages_ms"], "total": row["client_ms"]}
    if row.get("http_ms"):
        # Headers may be sent before the filter returns, so the residual is signed.
        http = row["http_ms"]
        result.update(prepare=http["prepare"], read=http["read"],
                      residual=row["outside_filter_ms"] - http["prepare"] - http["read"])
    else:
        result["outside_filter"] = row["outside_filter_ms"]
    return result


def paired_changes(burst):
    alone = p95_sample(burst["regular_alone"])
    mixed = p95_sample(burst["regular_mixed"])
    return {k: round(mixed.get(k, 0) - alone.get(k, 0), 3) for k in sorted(alone.keys() | mixed.keys())}


def average(pairs):
    return {key: round(mean(p.get(key, 0) for p in pairs), 3)
            for key in sorted({k for p in pairs for k in p})}


def analyze(data):
    result = {}
    for jvm, run in data["runs"].items():
        bursts = run.get("bursts", [run])
        if not all(b["pass"] for b in bursts):
            raise ValueError("Invalid workload: check inventory and response counts")
        pairs = [paired_changes(b) for b in bursts]
        result[jvm] = {"pairs_ms": pairs, "mean_delta_ms": average(pairs),
                       "after_first_mean_delta_ms": average(pairs[1:]),
                       "passed_p95": sum(regular_p95_pass(b) for b in bursts)}
    return {"jar_sha256": data["jar_sha256"], "runs": result}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("summary", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    save(args.output, analyze(json.loads(args.summary.read_text(encoding="utf-8"))))
