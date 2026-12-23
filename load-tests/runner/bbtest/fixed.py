"""Run the single-JVM fixed-rate and paired hotspot tests on an owned cluster."""
import json
import os
from pathlib import Path
import platform
import subprocess
from importlib.metadata import version

from psycopg import sql

from .common import cgroup_snapshot, digest, effective_cpus, save
from .report import archive
from .scenarios import paired_scenario, describe


CASES = (("normal", 50), ("high", 200), ("peak", 500), ("hotspot", None))
REPEATS = 3


def run(rt):
    from assess_hotspot import assess
    from run_hotspot_scaling import main as hotspot
    from run_read_mix import main as read_mix

    rt.start_postgres()
    rt.install_java()
    with rt.admin() as conn:
        conn.execute(sql.SQL("CREATE ROLE busbooking_test LOGIN CREATEDB PASSWORD {}").format(
            sql.Literal(rt.password)))
        postgres = conn.execute("SHOW server_version").fetchone()[0]
        btree_gist = conn.execute("SELECT 1 FROM pg_available_extensions WHERE name='btree_gist'").fetchone()
        if not btree_gist:
            raise RuntimeError("Missing btree_gist extension in the owned PostgreSQL cluster")
    os.environ["PATH"] = str(rt.jdk / "bin") + os.pathsep + os.environ.get("PATH", "")
    os.environ["PGPASSWORD"] = rt.password
    os.environ["BUSBOOKING_TEST_STARTUP_SECONDS"] = str(rt.config["runtime"]["startup_timeout"])
    save(rt.root / "environment.json", {
        "jar_sha256": digest(rt.jar), "platform": platform.platform(),
        "java": subprocess.run(["java", "-version"], capture_output=True, check=True, text=True).stderr,
        "jdk_binary_sha256": digest(rt.jdk / "bin/java"),
        "postgres": postgres, "packages": {p: version(p) for p in ("aiohttp", "requests", "psycopg", "psutil")},
        "cpu": effective_cpus(), "cgroup": cgroup_snapshot(),
        "jvm_args": ["-Duser.timezone=Asia/Ho_Chi_Minh", "-Xmx512m"],
        "topology": "one JVM per trial; PostgreSQL and generator on the same host without explicit CPU affinity",
    })
    trials = []
    base_args = ["--jar", str(rt.jar), "--pg-port", str(rt.pg_port)]
    for repeat in range(1, REPEATS + 1):
        for case, rate in CASES:
            output = rt.root / f"round-{repeat}" / case
            args = [*base_args, "--output", str(output)]
            if rate is not None:
                code = read_mix([*args, "--read-rate", str(rate), "--seconds", "120"])
                result = json.loads((output / "summary.json").read_text(encoding="utf-8"))
                correctness_failure = (not result["reconciled"]
                                       or any(result[w]["correctness_failures"] for w in ("cold", "steady")))
                outcome = "PASS" if code == 0 else "FAIL"
            else:
                code = hotspot([*args, "--backends", "1", "--clients", "160", "--regular-clients", "20",
                                "--retry", "--steady-state"])
                result = json.loads((output / "summary.json").read_text(encoding="utf-8"))
                assessment = assess(result)
                save(output / "assessment.json", assessment)
                burst = result["runs"]["1"]
                correctness_failure = any(not all(group[field] for field in
                                                  ("inventory_verified", "request_bindings_verified", "shortage_consistent"))
                                          for group in (burst, burst["regular_alone"], burst["regular_mixed"],
                                                        burst["warmup"]["holds"]))
                verdict = assessment["asr02_pair_pass"]
                outcome = "PASS" if code == 0 and verdict else "FAIL"
                if verdict is None:
                    outcome = "INCOMPLETE"
            if correctness_failure:
                outcome = "CORRECTNESS_FAILURE"
            trials.append({"scenario": paired_scenario(case), "round": repeat, "case": case, "status": outcome, "exit_code": code,
                           "directory": output.relative_to(rt.root).as_posix()})
            save(rt.root / "fixed-trials.json", trials)
            build(rt.root)
            archive(rt.root)
            print(case, "round", repeat, outcome, flush=True)
            if correctness_failure:
                return


def build(root):
    def load(name, default):
        path = Path(root) / name
        return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else default

    trials = load("fixed-trials.json", [])
    cleanup = load("cleanup.json", {"status": "UNKNOWN"})
    fatal = load("fatal.json", None)
    expected = {(repeat, case) for repeat in range(1, REPEATS + 1) for case, _ in CASES}
    passed = {(t["round"], t["case"]) for t in trials if t["status"] == "PASS"}
    success = expected == passed and len(trials) == len(expected) and cleanup["status"] == "PASS" and not fatal
    summary = {"overall_status": "FIXED_PASS" if success else "FAIL_OR_INCOMPLETE", "mode": "fixed",
               "cleanup_status": cleanup["status"], "fatal": fatal, "trials": trials, "expected_trials": len(expected)}
    summary["scenarios"] = {}
    for key in ("S1", "S2"):
        required = {(n, p) for n, p in expected if paired_scenario(p) == key}
        rows = [t for t in trials if paired_scenario(t["case"]) == key]
        observed = {(t["round"], t["case"]) for t in rows}
        passed_all = (required == observed and len(rows) == len(required)
                      and all(t["status"] == "PASS" for t in rows)
                      and cleanup["status"] == "PASS" and not fatal)
        summary["scenarios"][key] = dict(**describe(key), expected_trials=len(required),
                                         observed_trials=len(rows), endpoint="HELD",
                                         status="PASS" if passed_all else "FAIL_OR_INCOMPLETE")
    save(root / "summary.json", summary)
    lines = ["# BusBooking · Fixed-rate and paired hotspot tests", "", f"**{summary['overall_status']}**",
             "", "Covers read and hold latency, throughput, and paired hotspot bursts on one JVM.",
             "Full booking lifecycle, data freshness and adaptive capacity are evaluated separately.",
             "", f"Cleanup {cleanup['status']}", "", "| Scenario | Round | Workload | Result | Evidence |",
             "|---|---:|---|---|---|"]
    lines.extend(f"| {paired_scenario(t['case'])} | {t['round']} | {t['case']} | {t['status']} | {t['directory']}/summary.json |" for t in trials)
    (root / "REPORT.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return summary
