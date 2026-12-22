"""Comparative Performance Testing: plan S1-S8 or run a Paired Comparison (default: S1-S4)."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
from statistics import mean, median, stdev
import subprocess
import sys

from build_kit import ROOT, verify

sys.path.insert(0, str(ROOT / "load-tests/scripts"))
from bbtest.common import save
from bbtest.scenarios import PAIRED_PROFILES, DIAGNOSTICS, GROUPS, JOURNEY_LEVELS, SCENARIOS, paired_scenario, describe


def plan(selected, smoke, diagnostics=False, journey_levels=None):
    levels = journey_levels or (JOURNEY_LEVELS if diagnostics else ("high",))
    journeys = tuple(f"journey-{level}" for level in levels)
    groups = []
    # Keep the long run independent. Smoke can share its short preflight with S1/S2.
    for runner, keys, rounds in (
        ("run.py", ("S1", "S2", "S5") if smoke else ("S1", "S2"), 3),
        ("extended.py", ("S3", "S4"), 3),
        ("run.py", () if smoke else ("S5",), 1),
    ):
        ids = [key for key in keys if key in selected]
        if ids:
            profiles = [p for key in ids for p in (journeys if key == "S4" else PAIRED_PROFILES[key])]
            if diagnostics and "S1" in ids:
                profiles = [*DIAGNOSTICS, *profiles]
            groups.append(dict(scenarios=ids, runner=runner, rounds=1 if smoke else rounds,
                               profiles=profiles))
    return groups


def measured_p95(report):
    """Use successful operations in the measured window, never warm-up or failed attempts."""
    metrics = {}
    for window in ("measure", "regular_alone", "regular_during_hotspot"):
        sample = report if window == "measure" else report.get(window, {})
        for operation, stats in sample.get("latency", {}).items():
            if operation != "sold_out" and stats["count"]:
                metrics[f"{window}.{operation}"] = stats["p95_ms"]
    # Individual journey steps differ between direct booking and hold/confirm.
    journey = report.get("journey", {}).get("end_to_end")
    if journey and journey["count"]:
        metrics["journey.end_to_end"] = journey["p95_ms"]
    return metrics


def paired_p95(folder, rows):
    by_profile = {}
    for row in rows:
        if row["schedule_match"] is not True or row["comparable"] is not True:
            continue
        profile, number = row["profile"], row["round"]
        path = folder / f"round-{number}" / profile
        reports = [json.loads((path / phase / "summary.json").read_text(encoding="utf-8"))
                   for phase in ("phase1", "phase2")]
        for phase, report in zip(("phase1", "phase2"), reports):
            if (report["phase"], report["profile"], report["round"], report["clean_run"]) != (
                    phase, profile, number, True):
                raise ValueError(f"Inconsistent paired evidence: {path / phase}")
        a, b = map(measured_p95, reports)
        metrics = by_profile.setdefault(profile, defaultdict(list))
        for key in sorted(a.keys() & b.keys()):
            if a[key] > 0:
                metrics[key].append(dict(round=number, phase1_ms=a[key], phase2_ms=b[key],
                                         reduction_pct=100 * (a[key] - b[key]) / a[key]))

    def aggregate(values):
        result = dict(pairs=values, count=len(values),
                      median_reduction_pct=median(item["reduction_pct"] for item in values))
        for field in ("phase1_ms", "phase2_ms", "reduction_pct"):
            samples = [item[field] for item in values]
            result["mean_" + field] = mean(samples)
            result["sd_" + field] = stdev(samples) if len(samples) > 1 else None
        return result

    return {profile: {key: aggregate(values)
                      for key, values in metrics.items()} for profile, metrics in by_profile.items()}


def collect(group, folder, exit_code, *, smoke=False):
    path = folder / "comparison.json"
    pairs = json.loads(path.read_text(encoding="utf-8"))["pairs"] if path.exists() else []
    expected = {(n, p) for n in range(1, group["rounds"] + 1) for p in group["profiles"]}
    observed = {(row["round"], row["profile"]) for row in pairs}
    complete = expected == observed and len(pairs) == len(expected)
    results = {}
    for key in group["scenarios"]:
        rows = [r for r in pairs if paired_scenario(r["profile"]) == key]
        valid = sum(r["schedule_match"] is True and r["comparable"] is True for r in rows)
        planned = [p for p in group["profiles"] if paired_scenario(p) == key]
        results[key] = dict(**describe(key), profiles=planned, expected_pairs=group["rounds"] * len(planned),
                            observed_pairs=len(rows), comparable_pairs=valid,
                            evidence=f"{folder.name}/comparison.json")
        if complete and not smoke:
            results[key]["paired_p95"] = paired_p95(folder, rows)
    ok = complete and exit_code == 0 and all(r["observed_pairs"] == r["comparable_pairs"]
                                               for r in results.values())
    return results, ok


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    selection = parser.add_mutually_exclusive_group()
    selection.add_argument("--scenario", nargs="+", choices=PAIRED_PROFILES)
    selection.add_argument("--group", choices=("core", "supplementary", "all"),
                           help="Paired tests only: S1-S4 (default), S5, or both. S8 uses the Phase 2 kit.")
    parser.add_argument("--diagnostics", action="store_true", help="Add read/write to S1 and all S4 levels unless explicitly selected.")
    parser.add_argument("--journey-levels", nargs="+", choices=JOURNEY_LEVELS,
                        help="S4 background levels (default: high).")
    parser.add_argument("--plan", action="store_true", help="Print the execution plan without starting a JVM.")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--client-cpus", type=int, default=0)
    parser.add_argument("--smoke", action="store_true")
    args = parser.parse_args(argv)
    if not args.scenario:
        keys = PAIRED_PROFILES if args.group == "all" else GROUPS[args.group or "core"]
        args.scenario = [key for key in keys if key in PAIRED_PROFILES]
    if args.journey_levels and ("S4" not in args.scenario or len(set(args.journey_levels)) != len(args.journey_levels)):
        parser.error("--journey-levels requires S4 and distinct levels")
    if args.diagnostics and "S1" not in args.scenario:
        parser.error("--diagnostics requires S1")
    if len(set(args.scenario)) != len(args.scenario) or not 1 <= args.pg_port <= 65535 or args.client_cpus < 0:
        parser.error("Check scenario uniqueness, port and CPU count")
    groups = plan(args.scenario, args.smoke, args.diagnostics, args.journey_levels)
    pair_count = sum(g["rounds"] * len(g["profiles"]) for g in groups)
    comparison = {"objective": "Comparative Performance Testing", "method": "Paired Comparison"}
    if args.plan:
        print(json.dumps(dict(comparison=comparison, catalog=[describe(key) for key in sorted(SCENARIOS)], groups=GROUPS,
                              paired=groups, expected_pairs=pair_count,
                              phase2_only={"fixed": ["S1", "S2"], "scalability": ["S8"],
                                           "acceptance": ["S6", "S5"], "optional": ["S7"]},
                              smoke=args.smoke), indent=2))
        return 0
    if not args.output:
        parser.error("--output is required when running a kit")
    kit = verify(ROOT)
    args.output.mkdir(parents=True, exist_ok=False)
    report = dict(mode="smoke" if args.smoke else "paired", comparison=comparison, kit=kit,
                  groups=groups, expected_pairs=pair_count, scenarios={},
                  status="INCOMPLETE")
    summary = args.output / "suite.json"
    save(summary, report)
    success = True
    for group in groups:
        folder = args.output / "-".join(group["scenarios"])
        command = [sys.executable, "-B", str(Path(__file__).with_name(group["runner"])),
                   "--output", str(folder), "--pg-port", str(args.pg_port),
                   "--client-cpus", str(args.client_cpus), "--rounds", str(group["rounds"]),
                   "--profile", *group["profiles"]]
        if args.smoke:
            command.append("--smoke")
        code = subprocess.run(command, check=False).returncode
        results, ok = collect(group, folder, code, smoke=args.smoke)
        group.update(exit_code=code, complete_and_comparable=ok)
        report["scenarios"].update(results)
        success &= ok
        save(summary, report)
        if not (folder / "comparison.json").exists():
            break
    if success:
        report["status"] = "SMOKE_PASS" if args.smoke else "PAIRS_COMPARABLE"
    else:
        report["status"] = "FAILED_OR_INCOMPLETE"
    save(summary, report)
    print(summary, report["status"])
    return 0 if success else 1


if __name__ == "__main__":
    raise SystemExit(main())
