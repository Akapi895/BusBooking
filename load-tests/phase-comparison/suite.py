"""Plan S1-S8 or run paired scenarios from a verified kit. Default: core S1-S4."""
import argparse
import json
from pathlib import Path
import subprocess
import sys

from build_kit import ROOT, verify

sys.path.insert(0, str(ROOT / "load-tests/scripts"))
from bbtest.common import save
from bbtest.scenarios import AB_PROFILES, DIAGNOSTICS, GROUPS, SCENARIOS, ab_scenario, describe


def plan(selected, smoke, diagnostics=False):
    groups = []
    # Keep the long run independent. Smoke can share its short preflight with S1/S2.
    for runner, keys, rounds in (
        ("run.py", ("S1", "S2", "S5") if smoke else ("S1", "S2"), 3),
        ("extended.py", ("S3", "S4"), 3),
        ("run.py", () if smoke else ("S5",), 1),
    ):
        ids = [key for key in keys if key in selected]
        if ids:
            profiles = [p for key in ids for p in AB_PROFILES[key]]
            if diagnostics and "S1" in ids:
                profiles = [*DIAGNOSTICS, *profiles]
            groups.append(dict(scenarios=ids, runner=runner, rounds=1 if smoke else rounds,
                               profiles=profiles))
    return groups


def collect(group, folder, exit_code):
    path = folder / "comparison.json"
    pairs = json.loads(path.read_text(encoding="utf-8"))["pairs"] if path.exists() else []
    expected = {(n, p) for n in range(1, group["rounds"] + 1) for p in group["profiles"]}
    observed = {(row["round"], row["profile"]) for row in pairs}
    complete = expected == observed and len(pairs) == len(expected)
    results = {}
    for key in group["scenarios"]:
        rows = [r for r in pairs if ab_scenario(r["profile"]) == key]
        valid = sum(r["schedule_match"] is True and r["comparable"] is True for r in rows)
        planned = [p for p in group["profiles"] if ab_scenario(p) == key]
        results[key] = dict(**describe(key), profiles=planned, expected_pairs=group["rounds"] * len(planned),
                            observed_pairs=len(rows), comparable_pairs=valid,
                            evidence=f"{folder.name}/comparison.json")
    ok = complete and exit_code == 0 and all(r["observed_pairs"] == r["comparable_pairs"]
                                               for r in results.values())
    return results, ok


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    selection = parser.add_mutually_exclusive_group()
    selection.add_argument("--scenario", nargs="+", choices=AB_PROFILES)
    selection.add_argument("--group", choices=("core", "supplementary", "all"),
                           help="Paired tests only: S1-S4 (default), S5, or both. S8 uses the Phase 2 kit.")
    parser.add_argument("--diagnostics", action="store_true", help="Add read-only and write-only to S1.")
    parser.add_argument("--plan", action="store_true", help="Print the execution plan without starting a JVM.")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--pg-port", type=int, default=55433)
    parser.add_argument("--client-cpus", type=int, default=0)
    parser.add_argument("--smoke", action="store_true")
    args = parser.parse_args(argv)
    if not args.scenario:
        keys = AB_PROFILES if args.group == "all" else GROUPS[args.group or "core"]
        args.scenario = [key for key in keys if key in AB_PROFILES]
    if args.diagnostics and "S1" not in args.scenario:
        parser.error("--diagnostics requires S1")
    if len(set(args.scenario)) != len(args.scenario) or not 1 <= args.pg_port <= 65535 or args.client_cpus < 0:
        parser.error("Check scenario uniqueness, port and CPU count")
    groups = plan(args.scenario, args.smoke, args.diagnostics)
    pair_count = sum(g["rounds"] * len(g["profiles"]) for g in groups)
    if args.plan:
        print(json.dumps(dict(catalog=[describe(key) for key in sorted(SCENARIOS)], groups=GROUPS,
                              paired=groups, expected_pairs=pair_count,
                              phase2_only={"fixed": ["S1", "S2"], "scalability": ["S8"],
                                           "acceptance": ["S6", "S5"], "optional": ["S7"]},
                              smoke=args.smoke), indent=2))
        return 0
    if not args.output:
        parser.error("--output is required when running a kit")
    kit = verify(ROOT)
    args.output.mkdir(parents=True, exist_ok=False)
    report = dict(mode="smoke" if args.smoke else "paired", kit=kit, groups=groups, expected_pairs=pair_count, scenarios={},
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
        results, ok = collect(group, folder, code)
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
