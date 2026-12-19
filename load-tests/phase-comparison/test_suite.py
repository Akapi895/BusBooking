"""Regression tests for architecture scenario selection and evidence."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import build_kit
import extended
import run
import suite


class ScenarioSuiteTest(unittest.TestCase):
    def test_full_plan_preserves_all_profiles_and_shortens_only_soak(self):
        plan = suite.plan(suite.AB_PROFILES, False)
        profiles = [p for group in plan for p in group["profiles"]]
        self.assertCountEqual(profiles, [*run.PROFILES, "mixed", *extended.JOURNEYS])
        self.assertEqual([g["rounds"] for g in plan], [3, 3, 1])
        self.assertEqual(plan[-1]["profiles"], ["soak"])
        self.assertEqual(suite.ab_scenario("mixed"), "S3")
        self.assertIsNone(suite.ab_scenario("steady-hold"))
        self.assertEqual(set(suite.SCENARIOS) - set(suite.AB_PROFILES), {"S6", "S7"})
        for key in suite.SCENARIOS:
            self.assertEqual(suite.describe(key)["load_profile"], "LP" + key[1:])

    def test_smoke_keeps_all_levels_and_does_not_run_diagnostics(self):
        groups = suite.plan(["S2", "S3", "S4"], True)
        self.assertEqual(groups[0]["profiles"], ["hotspot"])
        self.assertEqual(groups[1]["profiles"], ["mixed", *extended.JOURNEYS])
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
                self.assertEqual(suite.collect(group, folder, code)[1], ok)

    def test_plan_needs_no_database_or_kit(self):
        with patch("builtins.print") as out, patch.object(suite, "verify") as check:
            self.assertEqual(suite.main(["--plan"]), 0)
            check.assert_not_called()
            self.assertEqual(len(json.loads(out.call_args.args[0])["catalog"]), 7)
        self.assertIn("load-tests/scripts/bbtest/scenarios.py", build_kit.FILES)
        self.assertIn("load-tests/phase-comparison/suite.py", build_kit.FILES)
