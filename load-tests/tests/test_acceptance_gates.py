import copy
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from bbtest import fixed
from bbtest.common import append, save
from bbtest.configuration import select
from bbtest.contracts import ENDPOINTS, REQUIRED_CASES
from bbtest.report import build


class AcceptanceGatesTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.config = select(ROOT / "config", "acceptance")
        self.searches = {name: {"confirmed": True, "stable": True, "stop_reason": "BRACKETED"}
                         for name in self.config["workloads"]}
        stats = dict(complete=True, requests=100, pending=0, unexpected_errors=0, generator_limited=False)
        peak_stats = dict(stats, unexpected_errors=10)
        self.endurance = {
            "spike": {"status": "SLO_BREACH", "measured_seconds": 240, "stats": stats,
                      "oracle": {"status": "PASS"},
                      "segments": [dict(seconds=duration, target_reached=True, stats=window.copy())
                                   for duration, window in ((60, stats), (60, peak_stats), (120, stats))]},
            "recovery": {"status": "PASS"},
            "soak": {"status": "PASS", "seconds": 3600, "measured_seconds": 3600,
                     "oracle": {"status": "PASS"}, "stats": stats.copy()},
        }
        save(self.root / "config.json", self.config)
        save(self.root / "acceptance.json", [{"name": name, "status": "PASS"} for name in REQUIRED_CASES])
        save(self.root / "architecture.json", {"status": "PASS"})
        save(self.root / "endpoint-coverage.json", {"status": "PASS", "covered": len(ENDPOINTS)})
        save(self.root / "searches.json", self.searches)
        save(self.root / "endurance.json", self.endurance)
        save(self.root / "cleanup.json", {"status": "PASS"})
        append(self.root / "recovery.jsonl", {"status": "PASS"})
        self.assertEqual(build(self.root)["overall_status"], "PASS_WITH_DECLARED_LIMITATIONS")

    def test_open_model_correctness_failure_blocks_acceptance(self):
        save(self.root / "open-model.json", {
            "levels": [{"fraction": 1, "target_rps": 20, "status": "CORRECTNESS_FAILURE"}],
            "base_closed_successful_rps": 20, "scope": "Regression fixture",
        })
        report = build(self.root)
        self.assertTrue(report["workload_correctness_failure"])
        self.assertEqual(report["overall_status"], "FAIL_OR_INCOMPLETE")

    def test_any_stage_oracle_failure_blocks_acceptance(self):
        save(self.root / "stages.json", [{"workload": "read", "label": "diagnostic", "vu": 20,
                                        "status": "PASS", "oracle": {"status": "FAIL"}}])
        self.assertEqual(build(self.root)["overall_status"], "FAIL_OR_INCOMPLETE")

    def test_spike_blocks_incomplete_measurements_in_any_segment(self):
        for segment in range(3):
            for defect in ({"pending": 1}, {"complete": False}, {"generator_limited": True}):
                with self.subTest(segment=segment, defect=defect):
                    incomplete = copy.deepcopy(self.endurance)
                    incomplete["spike"]["segments"][segment]["stats"].update(defect)
                    save(self.root / "endurance.json", incomplete)
                    self.assertNotEqual(build(self.root)["endurance_status"], "PASS")

    def test_soak_requires_declared_minimum_and_observed_duration(self):
        self.endurance["soak"]["measured_seconds"] = 3599.9
        save(self.root / "endurance.json", self.endurance)
        self.assertNotEqual(build(self.root)["endurance_status"], "PASS")
        self.config["load"]["soak_seconds"] = 1
        self.endurance["soak"].update(seconds=1, measured_seconds=1)
        save(self.root / "config.json", self.config)
        save(self.root / "endurance.json", self.endurance)
        report = build(self.root)
        self.assertFalse(report["full_acceptance_profile"])
        self.assertEqual(report["overall_status"], "FAIL_OR_INCOMPLETE")

    def test_unstable_capacity_and_missing_cleanup_are_visible(self):
        self.searches["mixed"]["stable"] = False
        save(self.root / "searches.json", self.searches)
        self.assertEqual(build(self.root)["capacity_status"], "UNCONFIRMED")
        (self.root / "cleanup.json").unlink()
        result = build(self.root)
        self.assertEqual(result["cleanup_status"], "UNKNOWN")
        self.assertEqual(result["overall_status"], "FAIL_OR_INCOMPLETE")


class FixedReportTest(unittest.TestCase):
    def test_report_requires_each_named_trial_and_cleanup(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            trials = [dict(round=repeat, case=case, status="PASS", directory=f"round-{repeat}/{case}")
                      for repeat in range(1, fixed.REPEATS + 1) for case, _ in fixed.CASES]
            save(root / "fixed-trials.json", trials)
            self.assertEqual(fixed.build(root)["overall_status"], "FAIL_OR_INCOMPLETE")
            save(root / "cleanup.json", {"status": "PASS"})
            self.assertEqual(fixed.build(root)["overall_status"], "FIXED_PASS")
            trials[-1] = dict(trials[0])
            save(root / "fixed-trials.json", trials)
            self.assertEqual(fixed.build(root)["overall_status"], "FAIL_OR_INCOMPLETE")
