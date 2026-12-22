"""Report only supported claims; preserve failed/incomplete trials in every export."""
import csv
import json
from pathlib import Path
import zipfile

from .common import save, read_journal
from .contracts import ENDPOINTS, REQUIRED_CASES
from .adaptive import classify
from .spike import recovery_gate
from .bottlenecks import inspect_stage
from .scenarios import describe, LOCUST_OP


MIN_SOAK_SECONDS = 3600


def has_correctness_failure(result):
    stats = result.get("stats", {})
    return (result.get("status") == "CORRECTNESS_FAILURE" or result.get("oracle", {}).get("status") == "FAIL"
            or bool(stats.get("assertions") or stats.get("all_phase_assertions")))


def complete_spike(spike, load):
    if not recovery_gate(spike.get("accounting", {}), load):
        return False
    segments = spike.get("segments", [])
    durations = [60, load.get("spike_seconds"), load.get("recovery_seconds")]
    if [s.get("seconds") for s in segments] != durations or any(not d or d <= 0 for d in durations):
        return False
    for index, segment in enumerate(segments):
        segment_stats = segment.get("stats", {})
        if not segment.get("target_reached") or segment_stats.get("pending") != 0:
            return False
        status = classify(segment_stats, load)
        if index == 2 and segment_stats["unexpected_errors"] > segment_stats["requests"] * load["max_unexpected_error_ratio"]:
            return False
        if status != "PASS" and not (index in (1, 2) and status == "SLO_BREACH"):
            return False
    stats = spike.get("stats", {})
    return (
        spike.get("measured_seconds", 0) >= sum(durations)
        and spike.get("oracle", {}).get("status") == "PASS"
        and stats.get("complete") is True and stats.get("pending") == 0
        and not stats.get("generator_limited", True) and not stats.get("fixture_exhausted")
        and not has_correctness_failure(spike)
    )


def build(root):
    root = Path(root)
    def read(name, default):
        path = root / name
        return json.loads(path.read_text(encoding="utf-8")) if path.exists() else default
    cases = read("acceptance.json", [])
    searches = read("searches.json", {})
    stages = read("stages.json", [])
    architecture = read("architecture.json", {"status": "UNKNOWN"})
    coverage = read("endpoint-coverage.json", {"status": "UNKNOWN"})
    fatal = read("fatal.json", None)
    endurance = read("endurance.json", {"status": "UNKNOWN"})
    missing_cases = sorted(REQUIRED_CASES - {c["name"] for c in cases})
    functional_ok = not missing_cases and all(c["status"] == "PASS" for c in cases)
    capacity_ok = bool(searches) and all(s.get("confirmed") and s.get("stable") for s in searches.values())
    config = read("config.json", {})
    expected_workloads = config.get("workloads", [])
    optional_write = config.get("profile") == "acceptance" and "write" not in expected_workloads
    open_model = read("open-model.json", {"status": "NOT_REQUESTED" if optional_write else "UNKNOWN"})
    scoped = "supplementary" in config
    requested = set(config.get("supplementary", ("S5", "S6", "S7")))
    capacity_ok = capacity_ok and set(expected_workloads) == set(searches)
    recovery_path = root / "recovery.jsonl"
    recoveries, invalid_recovery = read_journal(recovery_path)
    load = config.get("load", {})
    spike = endurance.get("spike", {})
    soak = endurance.get("soak", {})
    soak_seconds = load.get("soak_seconds", 0)
    soak_ok = (
        soak_seconds >= MIN_SOAK_SECONDS and soak.get("seconds") == soak_seconds
        and soak.get("measured_seconds", 0) >= soak_seconds and soak.get("status") == "PASS"
        and soak.get("oracle", {}).get("status") == "PASS"
        and classify(soak.get("stats", {}), load) == "PASS"
        and not has_correctness_failure(soak)
    )
    spike_ok = complete_spike(spike, load) and endurance.get("recovery", {}).get("status") == "PASS"
    workload = endurance.get("workload") or spike.get("workload") or soak.get("workload")
    anchor = searches.get(workload, {})
    # Older reports did not include an explicit anchor. New evidence must agree with the search.
    if scoped and (workload != "mixed" or "anchor_vu" not in endurance):
        spike_ok = soak_ok = False
    if "anchor_vu" in endurance:
        low = endurance["anchor_vu"]
        anchored = (workload in LOCUST_OP and anchor.get("confirmed") and anchor.get("stable")
                    and isinstance(low, int) and low > 0 and anchor.get("low_observed") == low)
        if anchored:
            base = max(1, int(low * 0.2))
            spike_ok = (spike_ok and spike.get("workload") == workload
                        and [s.get("vu") for s in spike["segments"]] == [base, 2 * low, base])
            soak_ok = (soak_ok and soak.get("workload") == workload
                       and soak.get("vu") == max(1, int(low * 0.65)))
        else:
            spike_ok = soak_ok = False
    endurance_ok = ("S7" not in requested or spike_ok) and ("S5" not in requested or soak_ok)
    correctness_ok = not any(has_correctness_failure(stage)
                             for stage in [*stages, *open_model.get("levels", []), spike, soak])
    recovery_ok = bool(recoveries) and not invalid_recovery and all(r["status"] == "PASS" for r in recoveries)
    valid_profile = (config.get("profile") == "acceptance" and config.get("concurrency", {}).get("rounds", 0) >= 100
                     and "S6" in requested and requested <= {"S5", "S6", "S7"}
                     and load.get("confirm_repeats", 0) >= 3
                     and ("S5" not in requested or soak_seconds >= MIN_SOAK_SECONDS))
    full_profile = (valid_profile and requested == {"S5", "S6", "S7"}
                    and set(expected_workloads) == {"read", "write", "mixed", "hotspot"})
    search_probes = [r for r in recoveries if r.get("scenario", "S6") == "S6"]
    search_ok = (capacity_ok and bool(search_probes) and not invalid_recovery
                 and all(r["status"] == "PASS" for r in search_probes)
                 and not any(has_correctness_failure(s) for s in stages if s.get("scenario") == "S6"))
    cleanup = read("cleanup.json", {"status": "UNKNOWN"})
    overall_ok = (functional_ok and correctness_ok and search_ok and endurance_ok and recovery_ok
                  and (full_profile or (scoped and valid_profile))
                  and architecture["status"] == "PASS" and coverage["status"] == "PASS" and not fatal
                  and cleanup["status"] == "PASS")
    smoke = read("smoke.json", {})
    smoke_mode = config.get("profile") == "smoke"
    smoke_ok = (smoke_mode and smoke.get("status") == "PASS" and not fatal and cleanup["status"] == "PASS"
                and architecture["status"] == "PASS"
                and {c["name"] for c in cases} == {"functional.auth", "functional.catalog_and_booking"}
                and all(c["status"] == "PASS" for c in cases)
                and len(stages) == 4 and {s["workload"] for s in stages} == {"read", "write", "mixed", "open-write"}
                and all(s["status"] == "PASS" and s.get("stats", {}).get("complete") for s in stages))
    passed = "PASS_WITH_DECLARED_LIMITATIONS" if full_profile else "SUPPLEMENTARY_PASS"
    overall = "SMOKE_PASS" if smoke_ok else (passed if overall_ok else "FAIL_OR_INCOMPLETE")
    evidence = {"functional_status": "SMOKE_ONLY" if smoke_mode else ("PASS" if functional_ok else "FAIL_OR_INCOMPLETE"),
                "missing_cases": missing_cases,
                "overall_status": overall, "mode": config.get("profile"),
                "smoke_status": "PASS" if smoke_ok else ("FAIL_OR_INCOMPLETE" if smoke_mode else "NOT_REQUESTED"),
                "full_acceptance_profile": full_profile,
                "endurance_status": "NOT_REQUESTED" if smoke_mode or not requested.intersection({"S5", "S7"})
                                    else ("PASS" if endurance_ok else "FAIL_OR_INCOMPLETE"),
                "recovery_status": "NOT_REQUESTED" if smoke_mode else ("PASS" if recovery_ok else "FAIL_OR_INCOMPLETE"),
                "invalid_recovery_rows": invalid_recovery, "cleanup_status": cleanup["status"],
                "workload_correctness_failure": not correctness_ok,
                "architecture_status": architecture["status"], "endpoint_coverage": coverage,
                "capacity_status": "NOT_MEASURED" if smoke_mode else ("CONFIRMED_COLOCATED_ONLY" if capacity_ok else "UNCONFIRMED"),
                "fatal": fatal, "searches": searches, "open_model": open_model,
                "known_gaps": ["One host: CPUs are split between backend and generator, but memory, disk and caches stay shared",
                    "Capacity search uses the closed-loop VU model; only the write open-model trials control the arrival rate",
                    "Pool occupancy unavailable unless independently exposed; no guessed pool size",
                    "JAR boundary scan does not prove every architectural property"]}
    evidence["scenarios"] = {}
    if not smoke_mode:
        for key, measured, ok in (("S6", searches, search_ok),
                                  ("S7", spike, spike_ok), ("S5", soak, soak_ok)):
            selected = workload if key != "S6" and workload in LOCUST_OP else None
            row = describe(key, workload=selected)
            if key == "S7" and measured:
                accounting = spike.get("accounting", {})
                steady = accounting.get("windows", {}).get("steady", {})
                row.update(time_to_recovery_s=accounting.get("time_to_recovery_s"),
                           steady_read_p95_ms=steady.get("read_p95_ms"),
                           steady_write_p95_ms=steady.get("write_p95_ms"))
            if key == "S6":
                row["operational_profiles"] = [LOCUST_OP[w] for w in expected_workloads]
            row["status"] = ("NOT_REQUESTED" if key not in requested else
                             "NOT_MEASURED" if not measured else
                             "PASS" if ok and valid_profile and cleanup["status"] == "PASS" and not fatal
                             else "FAIL_OR_INCOMPLETE")
            if key != "S6":
                row.update(workload=workload, anchor_vu=endurance.get("anchor_vu"))
                if not selected:
                    row["operational_profiles"] = []
            evidence["scenarios"][key] = row
    save(root / "summary.json", evidence)
    bottlenecks = [inspect_stage(root, stage) for stage in stages if stage.get("directory")]
    save(root / "bottlenecks.json", bottlenecks)
    with open(root / "stage-summary.csv", "w", newline="", encoding="utf-8") as stream:
        fields = ["scenario", "workload", "label", "vu", "status", "rps", "read_p95_ms", "write_p95_ms", "errors", "profiled"]
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        for stage in stages:
            stats = stage.get("stats", {})
            writer.writerow({"scenario": stage.get("scenario"), "workload": stage["workload"], "label": stage["label"], "vu": stage["vu"], "status": stage["status"],
                "rps": stats.get("completed_rps"), "read_p95_ms": stats.get("read_p95_ms"), "write_p95_ms": stats.get("write_p95_ms"),
                "errors": stats.get("unexpected_errors"), "profiled": stage.get("profiled", False)})
    lines = ["# BusBooking architecture acceptance", "", "## Authority", "",
             "Unchanged uploaded JAR; external test fixtures and fault schedules. All timings are environment/workload specific.",
             "No pass is inferred from a missing trial. Profiled replays are excluded from capacity bounds.", "",
             "## Functional, concurrency and failure contracts", "", "| Case | Result | Seconds |", "|---|---|---:|"]
    if not smoke_mode:
        rows = [f"| {key} | {s['name']} | {s['load_profile']} | {s['status']} |"
                for key, s in evidence["scenarios"].items()]
        lines[2:2] = ["## Phase 2 scenarios", "", "| Scenario | Objective | Load | Status |",
                      "|---|---|---|---|", *rows, ""]
        if "S7" in requested and spike:
            row = evidence["scenarios"]["S7"]
            start = lines.index("## Functional, concurrency and failure contracts")
            lines[start:start] = ["## S7 recovery", "",
                      f"Time to recovery (s): {row['time_to_recovery_s']}. "
                      f"Post-spike steady read/write P95 (ms): {row['steady_read_p95_ms']}/{row['steady_write_p95_ms']}. "
                      "The full recovery window includes ramp-down and is diagnostic for latency.", ""]
    if smoke_mode:
        lines[0] = "# BusBooking — sequential smoke check"
        lines[4:4] = ["**Smoke only:** checks startup, auth/business flow, one-VU load, data oracle and output export.",
                       "Full architecture/capacity/concurrency/fault/endurance acceptance was not requested.", ""]
    lines.extend(f"| {c['name']} | {c['status']} | {c.get('seconds', 0):.2f} |" for c in cases)
    lines += ["", f"Endpoint surface: {coverage.get('covered', 0)}/{coverage.get('expected', len(ENDPOINTS))} positive method/path observations.",
              f"JAR boundary check: {architecture['status']}.", "", "## Capacity brackets", "",
              "| Workload | Observed passing VU | Observed failing VU | Repeat-confirmed | Search stop |", "|---|---:|---:|---|---|"]
    for name, result in searches.items():
        lines.append(f"| {name} | {result.get('low_observed')} | {result.get('high_observed')} | {result.get('confirmed')} | {result['stop_reason']} |")
    for name, result in searches.items():
        pilot = result.get("calibration")
        if pilot:
            seed = result["start"]
            lines += ["", f"{name} pilot (excluded from capacity bounds): {pilot['vu']} VU, "
                      f"{pilot['workers']} workers, {pilot['status']}. Discovery: {seed['initial_vu']} VU, "
                      f"growth {seed['growth']}, source {seed['source']}."]
    lines += ["", "## Repeat variability", "",
              "Mean ± sample SD and relative standard deviation (RSD) across confirmation repeats. RSD above "
              f"{config.get('load', {}).get('max_rsd_pct', '?')}% marks the level unstable.", "",
              "| Workload | VU | Successful RPS | RPS RSD % | Read p95 (ms) | Write p95 (ms) | Stable |",
              "|---|---:|---:|---:|---:|---:|---|"]
    for name, result in searches.items():
        for level, metrics in (result.get("variability") or {}).items():
            def cell(metric, key):
                value = (metrics.get(metric) or {}).get(key)
                return "-" if value is None else f"{value:.1f}"
            def display(metric):
                data = metrics.get(metric) or {}
                if data.get("mean") is None:
                    return cell(metric, "median") + " (median)" if data else "—"
                if data.get("sd") is None:
                    return cell(metric, "mean")
                return f"{data['mean']:.2f} ± {data['sd']:.2f}"
            stable = result.get("stable") if str(result.get("low_observed")) == level else ""
            lines.append(f"| {name} | {level} | {display('successful_rps')} | {cell('successful_rps', 'rsd_pct')} | "
                         f"{display('read_p95_ms')} | {display('write_p95_ms')} | {stable} |")
    lines += ["", "## Open model (fixed arrival rate, booking)", ""]
    if open_model.get("status") == "NOT_REQUESTED":
        lines.append("Not requested. Select the write workload in S6 to enable these trials.")
    elif open_model.get("levels"):
        lines += [f"Rates are fractions of the confirmed closed-loop write throughput "
                  f"({open_model['base_closed_successful_rps']:.1f} req/s). {open_model['scope']}.", "",
                  "| Fraction | Target req/s | Offered req/s | Successful req/s | p95 ms | p99 ms | Late arrivals | Result |",
                  "|---:|---:|---:|---:|---:|---:|---:|---|"]
        for level in open_model["levels"]:
            values = [level.get(k) for k in ("offered_rps", "successful_rps", "write_p95_ms", "write_p99_ms")]
            text = ["-" if v is None else f"{v:.1f}" for v in values]
            lines.append(f"| {level['fraction']:g} | {level['target_rps']:.1f} | {' | '.join(text)} | "
                         f"{level.get('missed_arrivals')} | {level['status']} |")
    else:
        lines.append(f"Not measured: {open_model.get('reason', 'no open-model trials ran')}.")
    lines += ["", "## Interpreting bottlenecks", "",
              "Inspect each stage's resources.jsonl, worker history, latency histograms and separate diagnostic replay.",
              "DB Lock waits + blocked sessions support a contention hypothesis; Java CPU/JFR support a CPU/GC hypothesis.",
              "Neither CPU correlation nor increasing latency alone establishes causality.",
              "No global CPU percentage is inferred from one-core process CPU%. Quota/affinity are recorded separately.",
              "", "| Trial | Metric-backed hypotheses (not causal proof) |", "|---|---|"]
    lines.extend(f"| {item['directory']} | {', '.join(item['hypotheses']) or 'No supported attribution; inspect traces'} |" for item in bottlenecks)
    lines += [
              "", "## Endurance", "", f"Endurance {evidence['endurance_status']} · Recovery {evidence['recovery_status']}",
              f"Soak measured {soak.get('measured_seconds', 'unknown')} s of {soak_seconds} s configured.",
              "", f"Cleanup {cleanup['status']}",
              f"Recorded workload correctness failure {'YES' if not correctness_ok else 'NONE'}",
              "", f"Overall: **{evidence['overall_status']}** (declared topology/idempotency limitations still apply).",
              "", "## Residual limitations", ""]
    lines.extend("- " + item for item in evidence["known_gaps"])
    if fatal:
        lines += ["", "## Run interrupted", "", json.dumps(fatal)]
    (root / "REPORT.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    # Standalone SVG charts, no matplotlib dependency or hidden notebook state.
    chart = ["<svg xmlns='http://www.w3.org/2000/svg' width='960' height='500' viewBox='0 0 960 500'>",
             "<rect width='960' height='500' fill='white'/><text x='30' y='30'>Observed completed RPS by VU (unprofiled trials)</text>"]
    usable = [s for s in stages if s.get("stats", {}).get("complete") and not s.get("profiled")
              and s["stats"].get("completed_rps") is not None]
    max_vu = max([s["vu"] for s in usable] + [1])
    max_rps = max([s["stats"]["completed_rps"] for s in usable] + [1])
    colors = {"read": "#2563eb", "write": "#dc2626", "mixed": "#059669", "hotspot": "#9333ea", "open-write": "#d97706"}
    for stage in usable:
        x = 60 + stage["vu"] / max_vu * 830
        y = 430 - stage["stats"]["completed_rps"] / max_rps * 360
        chart.append(f"<circle cx='{x:.2f}' cy='{y:.2f}' r='4' fill='{colors[stage['workload']]}'><title>{stage['workload']} {stage['vu']} VU {stage['status']}</title></circle>")
    chart += [f"<text x='60' y='470'>0 VU</text><text x='800' y='470'>{max_vu} VU</text>", "</svg>"]
    (root / "throughput.svg").write_text("\n".join(chart), encoding="utf-8")
    return evidence


def archive(root):
    root = Path(root)
    target = root.parent / (root.name + ".zip")
    # Explicit evidence allowlist: never archive the DB dump, private state, tools or package caches.
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as bundle:
        for path in sorted(root.rglob("*")):
            relative = path.relative_to(root)
            if not path.is_file() or relative.parts[0] in {"jdk", "private"} or path.suffix == ".dump":
                continue
            if path.suffix in {".json", ".jsonl", ".csv", ".log", ".md", ".svg", ".jfr", ".txt", ".yaml", ".py"}:
                bundle.write(path, str(relative))
    return target
