import sys
import unittest
from datetime import date
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

from run_read_mix import SEARCHES, paired_summary, search_case, summarize, valid_page


class ReadMixTest(unittest.TestCase):
    def test_comparison_keeps_failed_trials_and_reports_median_per_build(self):
        runs = {}
        for pair, latency in enumerate((12, 1001, 17), 1):
            for jar in ("A", "B"):
                value = latency if jar == "A" else 9
                runs[f"{pair}{jar}"] = dict(jar=jar, ready_s=pair, reconciled=True, cold=dict(
                    latency_pass=value <= 1000, throughput_pass=True, passed=value <= 1000,
                    metrics={"hold": {"p95": 5, "p99": value}}))
        report = paired_summary(runs)
        self.assertEqual(report["A"]["cold"]["median_ms"]["hold"]["p99"], 17)
        self.assertEqual(report["A"]["cold"]["latency_passes"], 2)
        self.assertEqual(report["B"]["passed"], 3)
        runs["3A"]["jar"] = "changed"
        with self.assertRaises(RuntimeError):
            paired_summary(runs)

    def test_page_ids_follow_time_and_route_order(self):
        day = date(2026, 12, 31)
        expected = {
            "pair": (500, [32, 132], 1932),
            "origin": (5000, [31, 32], 140),
            "destination": (5000, [2, 12], 192),
            "all": (50000, [1, 2], 20),
            "deep": (50000, [40001, 40002], 40020),
            "date": (600, [18601, 18602], 18620),
        }
        for kind in SEARCHES:
            path, total, ids = search_case(kind, 31, day)
            self.assertEqual((total, list(ids[:2]), ids[-1]), expected[kind])
            self.assertEqual(len(ids), 20)
        self.assertIn("departureDate=2027-01-01", search_case("date", 1, day)[0])

    def test_page_rejects_duplicate_ids_wrong_order_and_wrong_totals(self):
        response = SimpleNamespace(headers={"X-Total-Count": "50000", "X-Total-Pages": "2500"})
        body = [dict(id=i, routeId=i, price=150000, availableSeats=39, status="SCHEDULED") for i in range(1, 21)]
        ids = range(1, 21)
        self.assertTrue(valid_page(response, body, 50000, ids))
        self.assertFalse(valid_page(response, body[::-1], 50000, ids))
        self.assertFalse(valid_page(response, body[:-1] + body[:1], 50000, ids))
        self.assertFalse(valid_page(response, body, 500, ids))

    def test_latency_does_not_hide_backlog_or_generator_delay(self):
        samples = dict(pair=[12] * 300, locations=[5] * 100, detail=[6] * 100, hold=[11] * 10, lag=[1] * 510)
        def report(reads=500):
            return summarize(samples, {}, 1, reads, 10, ("pair",), 45)
        self.assertTrue(report()["passed"])
        samples["lag"][0] = -1
        self.assertFalse(report()["generator_valid"])
        samples["lag"][0] = 1
        self.assertFalse(report(499)["throughput_pass"])
        self.assertFalse(summarize(samples, {}, 1, 500, 10, ("pair",), 45, 510)["passed"])
        more = dict(samples, pair=[12] * 306, locations=[5] * 102, detail=[6] * 102, lag=[1] * 520)
        self.assertTrue(summarize(more, {}, 1, 505, 10, ("pair",), 45, 510)["passed"])
        samples["lag"][:26] = [101] * 26
        self.assertFalse(report()["generator_valid"])
        samples["pair"][:4] = [810] * 4
        self.assertFalse(report()["latency_pass"])


class PacingTest(unittest.IsolatedAsyncioTestCase):
    async def test_timer_waking_before_deadline_is_rearmed(self):
        from run_read_mix import wait_until
        with patch("run_read_mix.CLOCK", side_effect=[1, 1.5, 2]), \
                patch("run_read_mix.asyncio.sleep", new_callable=AsyncMock) as sleep:
            await wait_until(2)
        self.assertEqual([call.args for call in sleep.await_args_list], [(1,), (.5,)])
