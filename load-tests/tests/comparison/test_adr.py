"""Guard the boundary between optional diagnostics, smoke and actual comparisons."""
import json
import unittest
from unittest.mock import patch

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "comparison"))

import adr


def sample():
    window = dict(generator_valid=True, errors={}, sold_out=0, offered=12, started=12, schedule_sha256="same")
    return dict(window, warmup=window.copy(), metrics={"valid": True}, oracle={"passed": True},
                latency={op: {"p95_ms": 200} for op in (*adr.driver.READ_MIX, "booking")})


class DiagnosticsTest(unittest.TestCase):
    def test_plan_does_not_start_backends(self):
        with patch("builtins.print") as output, patch.object(adr.driver, "verify") as verify:
            self.assertEqual(0, adr.main(["--experiment", "all", "--plan"]))
            verify.assert_not_called()
            plan = json.loads(output.call_args.args[0])
        self.assertEqual([200, 10], plan["rates"])
        self.assertEqual(240, plan["experiments"]["login"]["expected_logins"])
        self.assertEqual(["on", "off"], plan["experiments"]["cache"]["orders"][1])

    def test_metrics_are_deltas_with_optional_sql(self):
        text = """catalogue_cache_requests_total{cache="a",result="hit"} 10.0
catalogue_cache_requests_total{cache="b",result="hit"} 2.0
catalogue_cache_requests_total{cache="b",result="miss"} 3.0
hikaricp_connections_acquire_seconds_sum{pool="foo"} 0.125
hikaricp_connections_acquire_seconds_count{pool="foo"} 30"""
        before = adr.counters(text)
        after = dict(before, count=40, sum=.25)
        off = adr.changes(before, after, False)
        self.assertTrue(off["valid"])
        self.assertIsNone(off["sql_calls"])
        self.assertEqual(12.5, off["mean_acquire_ms"])
        self.assertFalse(adr.changes(before, after, True)["valid"])
        self.assertFalse(adr.changes(before, dict(after, hits=13), False)["valid"])
        self.assertEqual(12, before["hits"])
        with self.assertRaises(ValueError):
            adr.counters("")

    def test_incomplete_login_and_invalid_warmup_are_rejected(self):
        report = sample()
        self.assertTrue(adr.valid(report, 0))
        self.assertFalse(adr.valid(report, 240))
        report["login"] = dict(generator_valid=True, errors={}, latency=dict(count=240))
        self.assertTrue(adr.valid(report, 240))
        report["login"]["errors"]["429"] = 1
        self.assertFalse(adr.valid(report, 240))
        report["warmup"]["generator_valid"] = False
        self.assertFalse(adr.valid(sample() | {"warmup": report["warmup"]}, 0))

    def test_order_smoke_and_slo(self):
        a, b = sample(), sample()
        a["clean_run"] = b["clean_run"] = True
        b["login"] = {"latency": {"p95_ms": 501}}
        b["latency"]["pair"]["p95_ms"] = 260
        trials = {"with_login": ([], b), "baseline": ([], a)}
        row = adr.compare("login", trials, False)
        self.assertTrue(row["comparable"])
        self.assertFalse(row["login_within_500ms"])
        self.assertEqual(60, row["p95_delta_ms"]["pair"])
        self.assertNotIn("login_within_500ms", adr.compare("login", trials, True))
        b["schedule_sha256"] = "different"
        self.assertFalse(adr.compare("login", trials, False)["comparable"])
        self.assertNotIn("p95_delta_ms", adr.compare("login", trials, False))
