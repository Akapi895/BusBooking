"""Regression tests for architecture scenario selection and evidence."""
import json
import tempfile
import unittest
from unittest.mock import patch

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "comparison"))

import build_kit
import extended
import run
import suite


class ScenarioSuiteTest(unittest.TestCase):
    def test_full_plan_preserves_all_profiles_and_shortens_only_soak(self):
        plan = suite.plan(suite.PAIRED_PROFILES, False, diagnostics=True)
        profiles = [p for group in plan for p in group["profiles"]]
        self.assertCountEqual(profiles, [*run.PROFILES, "mixed", *extended.JOURNEYS])
        self.assertEqual([g["rounds"] for g in plan], [3, 3, 1])
        self.assertEqual(plan[-1]["profiles"], ["soak"])
        self.assertEqual(suite.paired_scenario("mixed"), "S3")
        self.assertIsNone(suite.paired_scenario("steady-hold"))
        self.assertEqual(set(suite.SCENARIOS) - set(suite.PAIRED_PROFILES), {"S6", "S7", "S8"})
        for key in suite.SCENARIOS:
            self.assertEqual(suite.describe(key)["load_profile"], "LP" + key[1:])

    def test_plan_traces_phase2_booking_decisions(self):
        expected = {
            "S1": ["ADR-002", "ADR-004", "ADR-008", "ADR-012"],
            "S2": ["ADR-004", "ADR-012"],
            "S3": ["ADR-002", "ADR-004", "ADR-012"],
            "S4": ["ADR-002", "ADR-004", "ADR-009", "ADR-012"],
            "S5": ["ADR-004", "ADR-012"],
            "S6": ["ADR-004", "ADR-012"],
            "S7": ["ADR-012"],
            "S8": ["ADR-002", "ADR-004", "ADR-012"],
        }
        self.assertEqual({key: suite.describe(key)["phase2_adrs"] for key in suite.SCENARIOS}, expected)
        with patch("builtins.print") as out:
            suite.main(["--plan"])
            report = json.loads(out.call_args.args[0])
            self.assertEqual(report["comparison"], {
                "objective": "Comparative Performance Testing", "method": "Paired Comparison",
            })
            catalog = report["catalog"]
            self.assertEqual({row["scenario"]: row["phase2_adrs"] for row in catalog}, expected)

    def test_smoke_defaults_to_high_journey_without_diagnostics(self):
        groups = suite.plan(["S2", "S3", "S4"], True)
        self.assertEqual(groups[0]["profiles"], ["hotspot"])
        self.assertEqual(groups[1]["profiles"], ["mixed", "journey-high"])
        self.assertEqual([g["rounds"] for g in groups], [1, 1])

    def test_incomplete_duplicate_mismatched_or_failed_is_not_comparable(self):
        group, = suite.plan(["S2"], True)
        pair = dict(profile="hotspot", round=1, schedule_match=True, comparable=True)
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            for rows, code, ok in [([pair], 0, True), ([], 0, False), ([pair, pair], 0, False),
                                   ([dict(pair, round=2)], 0, False), ([pair], 1, False),
                                   ([dict(pair, schedule_match=False)], 0, False),
                                   ([dict(pair, comparable=False)], 0, False)]:
                (folder / "comparison.json").write_text(json.dumps({"pairs": rows}))
                self.assertEqual(suite.collect(group, folder, code, smoke=True)[1], ok)

    def test_reduction_uses_pairs_and_excludes_smoke_and_invalid_samples(self):
        group, = suite.plan(["S2"], False)
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            rows = []
            for n, (a, b) in enumerate([(10, 1), (100, 120), (1000, 200)], 1):
                rows.append(dict(profile="hotspot", round=n, schedule_match=True, comparable=True))
                for phase, value in (("phase2", b), ("phase1", a)):
                    path = folder / f"round-{n}" / "hotspot" / phase
                    path.mkdir(parents=True)
                    metric = dict(count=20, p95_ms=value)
                    sample = dict(latency=dict(booking=metric, sold_out=metric, empty=dict(count=0),
                                               zero=dict(count=1, p95_ms=0)))
                    report = dict(phase=phase, profile="hotspot", round=n, clean_run=True,
                                  regular_alone=sample, warmup=sample, journey=dict(end_to_end=metric))
                    (path / "summary.json").write_text(json.dumps(report))
            (folder / "comparison.json").write_text(json.dumps(dict(pairs=rows)))
            result, ok = suite.collect(group, folder, 0)
            self.assertTrue(ok)
            metrics = result["S2"]["paired_p95"]["hotspot"]
            self.assertEqual(set(metrics), {"regular_alone.booking", "journey.end_to_end"})
            self.assertEqual(metrics["regular_alone.booking"]["median_reduction_pct"], 80)
            metric = metrics["regular_alone.booking"]
            self.assertAlmostEqual(metric["mean_reduction_pct"], sum(p["reduction_pct"] for p in metric["pairs"]) / 3)
            self.assertGreater(metric["sd_reduction_pct"], 0)
            self.assertNotIn("paired_p95", suite.collect(group, folder, 0, smoke=True)[0]["S2"])
            rows[0]["comparable"] = False
            rows[2]["schedule_match"] = False
            only = suite.paired_p95(folder, rows)["hotspot"]["regular_alone.booking"]
            self.assertEqual((only["count"], only["median_reduction_pct"]), (1, -20))
            self.assertIsNone(only["sd_reduction_pct"])

    def test_plan_needs_no_database_or_kit(self):
        with patch("builtins.print") as out, patch.object(suite, "verify") as check:
            self.assertEqual(suite.main(["--plan"]), 0)
            check.assert_not_called()
            plan = json.loads(out.call_args.args[0])
            self.assertEqual(len(plan["catalog"]), 8)
            self.assertEqual(plan["expected_pairs"], 18)
            self.assertEqual(plan["phase2_only"]["scalability"], ["S8"])
            self.assertEqual([s["scenario"] for s in plan["catalog"] if s["group"] == "core"],
                             ["S1", "S2", "S3", "S4"])
            self.assertEqual(plan["paired"][0]["profiles"], ["normal", "high", "peak", "hotspot"])
        self.assertIn("load-tests/runner/bbtest/scenarios.py", build_kit.FILES)
        self.assertIn("load-tests/comparison/suite.py", build_kit.FILES)

    def test_paired_scopes(self):
        for flags, count in [(["--smoke"], 6), (["--group", "supplementary"], 1),
                             (["--group", "all"], 19), (["--group", "all", "--diagnostics"], 31),
                             (["--group", "all", "--diagnostics", "--smoke"], 11),
                             (["--scenario", "S4", "--journey-levels", "normal", "peak"], 6),
                             (["--diagnostics", "--journey-levels", "high"], 24),
                             (["--scenario", "S1", "--diagnostics"], 15)]:
            with self.subTest(flags=flags), patch("builtins.print") as out:
                suite.main(["--plan", *flags])
                plan = json.loads(out.call_args.args[0])
                self.assertEqual(plan["expected_pairs"], count)
                self.assertEqual(sum(g["rounds"] * len(g["profiles"]) for g in plan["paired"]), count)

    def test_invalid_selection(self):
        for args in (["--journey-levels", "high", "high"], ["--scenario", "S2", "--journey-levels", "peak"],
                     ["--group", "supplementary", "--diagnostics"], ["--scenario", "S8"],
                     ["--scenario", "S2", "--group", "core"]):
            with patch("sys.stderr"), self.assertRaises(SystemExit):
                suite.main(["--plan", *args])
