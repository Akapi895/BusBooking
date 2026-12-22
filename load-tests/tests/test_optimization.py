"""No service, network or real wait is needed to exercise the scheduling gates."""
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import zipfile

import yaml

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from bbtest.capacity import starting_point
from bbtest.adaptive import Search
from bbtest.common import save
from bbtest.runner import Runner
from bbtest.scalability import measured_trial, retryable


class OptimizationTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.config = yaml.safe_load((ROOT / "config/acceptance.yaml").read_text())
        self.config["runtime"]["enable_jfr_diagnostic"] = False
        self.rt = SimpleNamespace(config=self.config, root=self.root)
        self.runner = Runner(self.rt, None, ROOT / "scripts")
        self.environment = dict(jar_sha256="current", cpu={"effective": 2}, cpu_split=True,
                                jvm_args=[], jdk_binary_sha256="jdk", postgres=[], packages={},
                                cgroup={"memory.max": "1"})
        save(self.root / "environment.json", self.environment)

    def history(self):
        path = self.root / "prior.zip"
        with zipfile.ZipFile(path, "w") as z:
            for k, v in dict(environment=self.environment, cleanup={"status": "PASS"},
                    config=dict(self.config, execution_mode="acceptance"),
                    searches={"mixed": {"low_observed": 248, "stable": True, "confirmed": False}},
                    stages=[dict(workload="mixed", label="confirm", vu=248, status="PASS",
                                 measured_seconds=300, oracle={"status": "PASS"})] * 3).items():
                z.writestr(k + ".json", json.dumps(v))
        return path

    def test_changed_jar_or_cpu_or_settings_restart_discovery(self):
        hint = self.history()
        for field in ("jar_sha256", "cpu", "cpu_split", "jdk_binary_sha256", "postgres"):
            save(self.root / "environment.json", dict(self.environment, **{field: "changed"}))
            self.assertEqual(starting_point(self.config, self.root, hint)["initial_vu"], 20)
        save(self.root / "environment.json", self.environment)
        self.config["seed"] += 1
        self.assertEqual(starting_point(self.config, self.root, hint)["initial_vu"], 20)

    def search(self, hint, pilot, boundary=267):
        observed = []
        def stage(workload, vu, seconds=None, label="discovery", worker_override=None):
            observed.append((label, vu, worker_override or self.runner.mixed_workers, seconds))
            status = next(pilot) if label == "calibration" else "PASS" if vu <= boundary else "SLO_BREACH"
            return dict(status=status, stats={"successful_rps": 500}, oracle={"status": "PASS"})
        with patch.object(self.runner, "stage", stage), patch.object(self.runner, "recovery_probe"), \
                patch("bbtest.runner.effective_cpus", return_value={"effective": 4}):
            result = self.runner.search("mixed", hint)
        return result, observed

    def test_hint_changes_only_discovery_and_workers_stay_fixed(self):
        result, calls = self.search(self.history(), iter(["GENERATOR_LIMITED", "PASS"]))
        self.assertEqual([c[2] for c in calls[:2]], [2, 4])
        self.assertEqual([c[1] for c in calls[2:5]], [200, 250, 313])
        self.assertTrue(all(c[2] == 4 for c in calls[2:]))
        self.assertTrue(result["confirmed"] and result["stable"])
        self.assertEqual([c[3] for c in calls if c[0] == "confirm"], [300] * 6)
        self.assertEqual(sum(c[0] == "overload" for c in calls), 2)
        self.assertLessEqual(result["high_observed"] - result["low_observed"], 14)

    def test_pilot_not_a_capacity_sample(self):
        result, calls = self.search(self.history(), iter(["SLO_BREACH"]), 120)
        self.assertEqual(calls[1][1], 20)
        self.assertTrue(result["confirmed"])
        self.assertEqual(result["history"][0]["vu"], 20)

    def test_invalid_pilot_cannot_start_long_tests(self):
        for statuses in (["GENERATOR_LIMITED"] * 2, ["CORRECTNESS_FAILURE"], ["INCOMPLETE"]):
            result, calls = self.search(None, iter(statuses))
            self.assertFalse(result["confirmed"])
            self.assertTrue(all(c[0] == "calibration" for c in calls))
            with patch.object(self.runner, "stage") as launch:
                self.runner.endurance()
                launch.assert_not_called()

    def test_user_generator_limit_cannot_hide_bad_latency_or_errors(self):
        stats = dict(complete=True, requests=2000, started=2000, unexpected_errors=0,
                     generator_limited=True, read_p95_ms=150, write_p95_ms=300)
        result = dict(status="GENERATOR_LIMITED", oracle={"status": "PASS"}, stats=stats)
        self.assertTrue(retryable(result, self.runner.load))
        for changes in (dict(read_p95_ms=301), dict(unexpected_errors=1), dict(all_phase_errors=1),
                        dict(pending=1), dict(assertions=1), dict(complete=False)):
            self.assertFalse(retryable(dict(result, stats=dict(stats, **changes)), self.runner.load))
        self.assertFalse(retryable(dict(result, oracle={"status": "UNKNOWN"}), self.runner.load))

    def test_all_search_stages_budget_the_same_warmup(self):
        self.runner.fx = SimpleNamespace(data={"users": [1]})
        self.assertEqual(self.runner.load["warmup_seconds"], 180)
        # One second short of the wall time required by the common warm-up.
        load = self.runner.load
        remaining = 180 + load["settle_seconds"] + 120 + load["drain_seconds"] + 90 - 1
        with patch.object(self.runner, "remaining", return_value=remaining):
            for label in ("calibration", "discovery", "refine", "overload", "generator-recheck", "confirm"):
                result = self.runner.stage("mixed", 1, 120, label, worker_override=1)
                self.assertEqual(result["status"], "BUDGET_EXHAUSTED")

    def test_bracket_never_rounds_above_five_percent(self):
        policy = Search(initial=195, precision=0.05)
        policy.observe(195, "PASS")
        self.assertEqual(policy.observe(205, "SLO_BREACH"), 200)
        self.assertEqual(policy.phase, "refine")

    def test_confirmed_pass_at_upper_reopens_and_reconfirms_both_ends(self):
        self.config["supplementary"] = ["S6", "S7", "S5"]
        calls = []
        def stage(workload, vu, seconds=None, label="discovery", **kwargs):
            calls.append((label, vu, seconds, kwargs))
            # The first short probe fails too early. Long repeats locate a higher limit.
            limit = 250 if len([c for c in calls if c[0] == "confirm"]) == 0 else 280
            return dict(status="PASS" if vu <= limit else "SLO_BREACH", stats={"successful_rps": vu},
                        oracle={"status": "PASS"})
        with patch.object(self.runner, "stage", stage), patch.object(self.runner, "recovery_probe", return_value={}):
            result = self.runner.search("mixed", self.history())
            self.runner.endurance()
        self.assertTrue(result["confirmed"] and result["stable"])
        old, = result["previous_brackets"]
        lo, hi = result["low_observed"], result["high_observed"]
        self.assertLessEqual(old["high"], lo)
        self.assertGreater(result["history"][old["history_end"]]["vu"], old["high"])
        self.assertLessEqual(lo, 280)
        self.assertGreater(hi, 280)
        self.assertLessEqual((hi - lo) / lo, 0.05)
        self.assertEqual(len(old["confirmations"]), 6)
        self.assertEqual([c["vu"] for c in result["confirmations"]], [lo, hi, hi, lo, lo, hi])
        self.assertEqual(result["variability"][str(lo)]["successful_rps"]["n"], 3)
        self.assertEqual(calls[-2][3]["sequence"][1]["vu"], 2 * lo)
        self.assertEqual(calls[-1][:3], ("soak", int(lo * 0.65), 3600))

    def test_inconsistent_or_invalid_confirmations_do_not_reopen_search(self):
        for status in ("SLO_BREACH", "GENERATOR_LIMITED", "CORRECTNESS_FAILURE", "BUDGET_EXHAUSTED"):
            def stage(workload, vu, seconds=None, label="discovery", **kwargs):
                if label == "confirm":
                    outcome = next(outcomes)
                else:
                    outcome = "PASS" if vu <= 250 else "SLO_BREACH"
                return dict(status=outcome, stats={"successful_rps": 500}, oracle={"status": "PASS"})
            outcomes = iter(["PASS", status, "PASS", "PASS", "PASS", "PASS"])
            with patch.object(self.runner, "stage", stage), patch.object(self.runner, "recovery_probe"):
                result = self.runner.search("mixed", self.history())
            self.assertFalse(result["confirmed"])
            self.assertFalse(result["previous_brackets"])

    def test_repeated_upper_pass_stops_after_one_retry_and_blocks_endurance(self):
        def stage(workload, vu, seconds=None, label="discovery", worker_override=None):
            ok = label in ("calibration", "confirm") or vu <= 250
            return dict(status="PASS" if ok else "SLO_BREACH", stats={"successful_rps": 500},
                        oracle={"status": "PASS"})
        with patch.object(self.runner, "stage", stage), patch.object(self.runner, "recovery_probe"):
            result = self.runner.search("mixed", self.history())
        self.assertFalse(result["confirmed"])
        self.assertTrue(result["stable"])
        self.assertEqual(len(result["previous_brackets"]), 1)
        with patch.object(self.runner, "stage") as launch:
            self.runner.endurance()
            launch.assert_not_called()

    def test_retry_once_only_for_invalid_generator_and_keep_both_files(self):
        window = dict(generator_valid=False, latency_pass=True, accounted=True, throughput_pass=True,
                      errors={}, correctness_failures=0)
        sample = dict(status="INCOMPLETE", cold=window, steady=window, reconciled=True)
        for status in ("PASS", "SLO_BREACH", "CORRECTNESS_FAILURE"):
            self.assertFalse(retryable(dict(sample, status=status), {}))
        for kwargs in (dict(abort={}), dict(reconciled=False),
                       dict(cold=dict(window, errors={"HTTP 503": 1})),
                       dict(steady=dict(window, latency_pass=False))):
            self.assertFalse(retryable(dict(sample, **kwargs), {}))
        with patch("bbtest.scalability.run_trial", return_value=sample) as run, \
                patch("bbtest.scalability.effective_cpus", return_value={"effective": 2}):
            result, path, previous = measured_trial(self.rt, self.runner, None, None, {"vu": None}, 5)
            self.assertEqual(run.call_count, 2)
            self.assertEqual(run.call_args_list[0], run.call_args_list[1])
            self.assertEqual(result["status"], "INCOMPLETE")
            self.assertTrue((self.root / previous).exists())
            self.assertEqual(json.loads((self.root / path).read_text())["previous"], previous)
