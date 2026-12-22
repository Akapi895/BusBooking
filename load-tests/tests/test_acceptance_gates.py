import copy
import json
from types import SimpleNamespace
from unittest.mock import MagicMock, Mock, patch
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from bbtest import fixed
from bbtest.acceptance import Acceptance
from bbtest.common import append, save
from bbtest.configuration import select
from bbtest.contracts import ENDPOINTS, REQUIRED_CASES
from bbtest.report import build
from bbtest.runner import Runner


class AcceptanceEvidenceTest(unittest.TestCase):
    def setUp(self):
        runtime = SimpleNamespace(root=ROOT, connect=MagicMock())
        fixtures = SimpleNamespace(data={"principals": {"USER": {"id": 7}}})
        self.check = Acceptance(runtime, fixtures)
        self.query = runtime.connect.return_value.__enter__.return_value.execute.return_value

    @patch("bbtest.acceptance.requests.get")
    def test_resend_rejects_rate_limits_duplicate_jobs_and_duplicate_mail(self, get):
        pending = {"id": 7, "email": "pending@acceptance.example"}
        for second, jobs, messages, reason in (
            (429, 1, 1, "Cooldown"),
            (202, 2, 1, "one verification job"),
            (202, 1, 2, "one verification email"),
        ):
            with self.subTest(second=second, jobs=jobs, messages=messages):
                self.check.burst = Mock(return_value=([(202, {}), (second, {})], 0))
                self.query.fetchall.return_value = [(True,)] * jobs
                get.return_value.json.return_value = {"messages_count": messages}
                with self.assertRaisesRegex(AssertionError, reason):
                    self.check.single_resend(pending)

    def test_replay_requires_a_committed_hold_before_retry(self):
        hold = dict(id=12, tripId=3, quantity=1, status="HELD", unitPrice=10, totalAmount=10)
        self.check.counts = Mock(return_value=(2, 1, 1, "SCHEDULED"))
        self.check.book = Mock()
        for rows in ([], [(13,)], [(12,), (12,)]):
            with self.subTest(rows=rows):
                self.query.fetchall.return_value = rows
                with self.assertRaisesRegex(AssertionError, "committed before retry"):
                    self.check.check_hold_replay(3, "sample-key", hold)
                self.check.book.assert_not_called()

    def test_repeated_cancel_must_return_the_same_cancelled_booking(self):
        for booking in (dict(id=12, status="HELD"), dict(id=13, status="CANCELLED")):
            with self.subTest(booking=booking):
                self.check.request = Mock(return_value=(200, booking))
                with self.assertRaises(AssertionError):
                    self.check.cancel_once(12)


class AcceptanceGatesTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.config = select(ROOT / "config", "acceptance")
        # Historical full reports had no explicit scenario selection.
        self.config.pop("supplementary")
        self.config["workloads"] = ["read", "write", "mixed", "hotspot"]
        self.searches = {name: {"confirmed": True, "stable": True, "stop_reason": "BRACKETED"}
                         for name in self.config["workloads"]}
        stats = dict(complete=True, requests=100, pending=0, unexpected_errors=0, generator_limited=False)
        peak_stats = dict(stats, unexpected_errors=10)
        self.endurance = {
            "spike": {"status": "SLO_BREACH", "measured_seconds": 240, "stats": stats,
                      "accounting": {"valid": True, "time_to_recovery_s": 10, "steady_seconds": 110,
                                     "windows": {"steady": {"counts": {"started": 100}, "read_p95_ms": 10,
                                     "write_p95_ms": 15, "endpoint_p95_ms": {"GET /api/trips": 15}}}},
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

    def test_overload_and_replay_evidence_cannot_replace_each_other(self):
        for name in ("fault.db_lock_timeout", "fault.timeout_retry", "concurrency.cancel",
                     "concurrency.cancel_admission", "concurrency.otp"):
            with self.subTest(name=name):
                self.assertIn(name, REQUIRED_CASES)
                save(self.root / "acceptance.json",
                     [{"name": other, "status": "PASS"} for other in REQUIRED_CASES - {name}])
                report = build(self.root)
                self.assertEqual(report["missing_cases"], [name])
                self.assertEqual(report["functional_status"], "FAIL_OR_INCOMPLETE")

    def test_capacity_supports_optional_workloads(self):
        workloads = ["mixed", "write", "read", "hotspot"]
        config = select(ROOT / "config", "acceptance", {"workloads": workloads})
        self.assertEqual(config["workloads"], workloads)
        save(self.root / "config.json", config)
        self.assertEqual(build(self.root)["scenarios"]["S6"]["operational_profiles"],
                         ["OP6", "OP2", "OP1", "OP3"])

    def test_default_supplementary_requires_confirmed_mixed_soak_without_spike(self):
        config = select(ROOT / "config", "acceptance")
        self.assertEqual(config["workloads"], ["mixed"])
        self.assertEqual(config["supplementary"], ["S6", "S5"])
        searches = {w: dict(self.searches[w], low_observed=25) for w in config["workloads"]}
        runner = Runner(SimpleNamespace(config=config, root=self.root), None, ROOT / "scripts")
        runner.searches = searches
        runner.stage = Mock(return_value=dict(self.endurance["soak"], workload="mixed", vu=16))
        save(self.root / "config.json", config)
        save(self.root / "searches.json", searches)
        runner.endurance()
        runner.stage.assert_called_once_with("mixed", 16, 3600, "soak")
        result = build(self.root)
        self.assertEqual(result["overall_status"], "SUPPLEMENTARY_PASS")
        self.assertFalse(result["full_acceptance_profile"])
        self.assertEqual(result["scenarios"]["S7"]["status"], "NOT_REQUESTED")
        self.assertEqual(result["scenarios"]["S6"]["operational_profiles"], ["OP6"])
        self.assertEqual(result["open_model"]["status"], "NOT_REQUESTED")
        self.assertEqual(result["scenarios"]["S5"]["status"], "PASS")
        searches["mixed"]["stable"] = False
        save(self.root / "searches.json", searches)
        runner.endurance()
        self.assertEqual(runner.stage.call_count, 1)
        result = build(self.root)
        self.assertEqual(result["scenarios"]["S5"]["status"], "NOT_MEASURED")
        self.assertEqual(result["overall_status"], "FAIL_OR_INCOMPLETE")

    def test_capacity_only_does_not_claim_spike_or_soak(self):
        config = select(ROOT / "config", "acceptance", {"supplementary": ["S6"], "workloads": ["mixed"]})
        save(self.root / "config.json", config)
        save(self.root / "searches.json", {"mixed": self.searches["mixed"]})
        (self.root / "endurance.json").unlink()
        runner = Runner(SimpleNamespace(config=config, root=self.root), None, ROOT / "scripts")
        runner.endurance()
        self.assertFalse((self.root / "endurance.json").exists())
        result = build(self.root)
        self.assertEqual(result["overall_status"], "SUPPLEMENTARY_PASS")
        self.assertEqual(result["endurance_status"], "NOT_REQUESTED")
        for key in ("S5", "S7"):
            self.assertEqual(result["scenarios"][key]["status"], "NOT_REQUESTED")

    def test_spike_can_run_without_soak(self):
        config = select(ROOT / "config", "acceptance", {"supplementary": ["S6", "S7"], "workloads": ["mixed"]})
        runner = Runner(SimpleNamespace(config=config, root=self.root), None, ROOT / "scripts")
        runner.searches = {"mixed": dict(self.searches["mixed"], low_observed=25)}
        spike = self.endurance["spike"]
        spike["workload"] = "mixed"
        for segment, users in zip(spike["segments"], (5, 50, 5)):
            segment["vu"] = users
        runner.stage = Mock(return_value=spike)
        runner.recovery_probe = Mock(return_value={"status": "PASS"})
        save(self.root / "config.json", config)
        save(self.root / "searches.json", runner.searches)
        runner.endurance()
        self.assertEqual(runner.stage.call_count, 1)
        result = build(self.root)
        self.assertEqual(result["scenarios"]["S5"]["status"], "NOT_REQUESTED")
        self.assertEqual(result["scenarios"]["S7"]["status"], "PASS")
        self.assertEqual(result["overall_status"], "SUPPLEMENTARY_PASS")

    def test_invalid_supplementary_selections(self):
        for overrides in ({"supplementary": ["S7"]}, {"supplementary": ["S6", "S8"]},
                          {"workloads": ["write"]}, {"supplementary": ["S6", "S6"]}):
            with self.assertRaises(ValueError):
                select(ROOT / "config", "acceptance", overrides)

    def test_s6_selects_stable_mixed_anchor_and_preserves_s7_before_soak(self):
        runner = Runner(SimpleNamespace(config=self.config, root=self.root), None, ROOT / "scripts")
        runner.searches = {"read": dict(confirmed=True, stable=True, low_observed=100),
                           "mixed": dict(confirmed=True, stable=True, low_observed=25)}
        runner.stage = Mock(side_effect=[{"workload": "mixed"}, InterruptedError()])
        runner.recovery_probe = Mock(return_value={"status": "PASS"})
        with self.assertRaises(InterruptedError):
            runner.endurance()
        spike, soak = runner.stage.call_args_list
        self.assertEqual(spike.args, ("mixed", 5, 240, "spike"))
        self.assertEqual(spike.kwargs["sequence"], [
            {"at": 0, "vu": 5}, {"at": 60, "vu": 50}, {"at": 120, "vu": 5}])
        self.assertEqual(soak.args, ("mixed", 16, 3600, "soak"))
        runner.recovery_probe.assert_called_once_with("mixed", scenario="S7")
        saved = json.loads((self.root / "endurance.json").read_text())
        self.assertEqual(saved["anchor_vu"], 25)
        self.assertIn("spike", saved)
        self.assertNotIn("soak", saved)

    def test_s7_survives_missing_soak_without_claiming_full_acceptance(self):
        self.searches["mixed"]["low_observed"] = 25
        save(self.root / "searches.json", self.searches)
        self.endurance.update(workload="mixed", anchor_vu=25)
        self.endurance["spike"]["workload"] = "mixed"
        for segment, users in zip(self.endurance["spike"]["segments"], (5, 50, 5)):
            segment["vu"] = users
        del self.endurance["soak"]
        save(self.root / "endurance.json", self.endurance)
        result = build(self.root)
        self.assertEqual(result["scenarios"]["S7"]["status"], "PASS")
        self.assertEqual(result["scenarios"]["S5"]["status"], "NOT_MEASURED")
        self.assertEqual(result["scenarios"]["S6"]["status"], "PASS")
        self.assertEqual(result["overall_status"], "FAIL_OR_INCOMPLETE")
        self.endurance["anchor_vu"] = 26
        save(self.root / "endurance.json", self.endurance)
        self.assertEqual(build(self.root)["scenarios"]["S7"]["status"], "FAIL_OR_INCOMPLETE")

    def test_unconfirmed_capacity_does_not_produce_spike_or_soak_results(self):
        save(self.root / "searches.json", {})
        save(self.root / "endurance.json", {"status": "UNKNOWN"})
        report = build(self.root)
        self.assertEqual({v["status"] for v in report["scenarios"].values()}, {"NOT_MEASURED"})

    def test_failed_spike_does_not_erase_completed_endurance(self):
        self.endurance["recovery"]["status"] = "FAIL"
        append(self.root / "recovery.jsonl", {"scenario": "S7", "status": "FAIL"})
        save(self.root / "endurance.json", self.endurance)
        result = build(self.root)
        self.assertEqual(result["scenarios"]["S7"]["status"], "FAIL_OR_INCOMPLETE")
        self.assertEqual(result["scenarios"]["S5"]["status"], "PASS")
        self.assertEqual(result["scenarios"]["S6"]["status"], "PASS")
        self.assertEqual(result["overall_status"], "FAIL_OR_INCOMPLETE")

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

    def test_recovery_latency_uses_steady_window_but_retains_error_gate(self):
        spike = self.endurance["spike"]
        recovery = spike["segments"][2]["stats"]
        recovery["read_p95_ms"] = 670
        save(self.root / "endurance.json", self.endurance)
        self.assertEqual(build(self.root)["endurance_status"], "PASS")
        for key, value in (("read_p95_ms", 301), ("write_p95_ms", 501)):
            failed = copy.deepcopy(self.endurance)
            failed["spike"]["accounting"]["windows"]["steady"][key] = value
            save(self.root / "endurance.json", failed)
            self.assertNotEqual(build(self.root)["endurance_status"], "PASS")
        recovery["unexpected_errors"] = 1
        save(self.root / "endurance.json", self.endurance)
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
            result = fixed.build(root)
            self.assertEqual(result["overall_status"], "FIXED_PASS")
            self.assertEqual(result["scenarios"]["S1"]["expected_trials"], 9)
            self.assertEqual(result["scenarios"]["S2"]["expected_trials"], 3)
            self.assertEqual(result["scenarios"]["S2"]["endpoint"], "HELD")
            trials[-1] = dict(trials[0])
            save(root / "fixed-trials.json", trials)
            self.assertEqual(fixed.build(root)["scenarios"]["S2"]["status"], "FAIL_OR_INCOMPLETE")
            self.assertEqual(fixed.build(root)["overall_status"], "FAIL_OR_INCOMPLETE")
