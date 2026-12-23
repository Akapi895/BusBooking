import sys
import unittest
from datetime import date
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/diagnostics"))

from bbtest.configuration import select
from bbtest.slo import READ_P95_MS, WRITE_P95_MS, write_p95_pass
from run_read_mix import SEARCHES, paired_summary, search_case, summarize, valid_page


class ReadMixTest(unittest.TestCase):
    def test_local_budgets_match_acceptance_profile(self):
        config = select(Path(__file__).resolve().parents[2] / "config", "acceptance")
        self.assertEqual(READ_P95_MS, config["load"]["slo_read_p95_ms"])
        self.assertEqual(WRITE_P95_MS, config["load"]["slo_write_p95_ms"])

    def test_bookings_use_each_action_p95_and_report_the_tail_separately(self):
        for action in ("hold", "confirm", "cancel"):
            result = {k: {"p95": 500, "p99": 1500} for k in ("hold", "confirm", "cancel")}
            self.assertTrue(write_p95_pass(result))
            result[action]["p95"] = 500.01
            self.assertFalse(write_p95_pass(result))

    def test_comparison_keeps_failed_trials_and_reports_median_per_build(self):
        runs = {}
        for pair, latency in enumerate((12, 1001, 17), 1):
            for jar in ("A", "B"):
                value = latency if jar == "A" else 9
                runs[f"{pair}{jar}"] = dict(jar=jar, ready_s=pair, reconciled=True, cold=dict(
                    latency_pass=value <= 500, throughput_pass=True, passed=value <= 500,
                    metrics={"hold": {"p95": value, "p99": value}}))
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
        self.assertTrue(report(499)["passed"])
        self.assertFalse(report(499)["wall_clock_throughput_pass"])
        self.assertFalse(summarize(samples, {}, 1, 500, 10, ("pair",), 45, 510)["passed"])
        more = dict(samples, pair=[12] * 306, locations=[5] * 102, detail=[6] * 102, lag=[1] * 520)
        self.assertTrue(summarize(more, {}, 1, 505, 10, ("pair",), 45, 510)["passed"])
        samples["lag"][:26] = [101] * 26
        self.assertFalse(report()["generator_valid"])
        samples["pair"][:4] = [810] * 4
        self.assertTrue(report()["latency_pass"])
        self.assertEqual(report()["metrics"]["pair"]["p99"], 810)
        samples["pair"][:16] = [301] * 16
        self.assertFalse(report()["latency_pass"])
        samples["pair"].pop()
        self.assertFalse(report()["throughput_pass"])

    def test_profile_counts_and_p95_are_independent_of_p99(self):
        for reads, holds in [(50, 1), (200, 10), (500, 10)]:
            samples = dict(pair=[300] * (reads * 3 // 5), locations=[1] * (reads // 5),
                           detail=[1] * (reads // 5), hold=[500] * holds, lag=[1] * (reads + holds))
            def check(count):
                return summarize(samples, {}, 1, reads, count, ("pair",), 10, reads)
            self.assertTrue(check(holds)["passed"])
            self.assertTrue(check(holds - 1)["throughput_pass"])
            self.assertFalse(check(holds - 1)["wall_clock_throughput_pass"])
            samples["hold"][0] = 501
            self.assertFalse(check(holds)["latency_pass"])

    def test_fixed_response_time_after_boundary_counts_in_arrival_cohort(self):
        for read_rate, completed in ((200, 5999), (500, 14998)):
            with self.subTest(read_rate=read_rate):
                reads = read_rate * 30
                samples = dict(pair=[5] * (reads * 3 // 5), locations=[5] * (reads // 5),
                               detail=[5] * (reads // 5), hold=[5] * 300, lag=[0] * (reads + 300))
                summary = summarize(samples, {}, 30, completed, 300, ("pair",), 10, read_rate)
                self.assertTrue(summary["passed"])
                self.assertEqual(summary["successful_reads"], reads)
                self.assertEqual(summary["completed_reads"], completed)
                self.assertFalse(summary["wall_clock_throughput_pass"])


class PacingTest(unittest.IsolatedAsyncioTestCase):
    async def test_overload_stops_dispatch_and_keeps_both_windows(self):
        from aiohttp import web
        from run_read_mix import measure
        import time

        async def busy(request):
            return web.Response(status=503)

        app = web.Application()
        app.router.add_route("*", "/{path:.*}", busy)
        runner = web.AppRunner(app)
        await runner.setup()
        self.addAsyncCleanup(runner.cleanup)
        site = web.TCPSite(runner, "127.0.0.1", 0)
        await site.start()
        url = f"http://127.0.0.1:{runner.addresses[0][1]}"
        reports, acks, _ = await measure(url, [(1, "Bearer test")] * 150,
                                        date(2026, 12, 31), 120, ("pair",), time.perf_counter(), 50)
        abort = reports["abort"]
        self.assertTrue(abort["errors_at_stop"] > 100 or abort["in_flight"] > 2000)
        self.assertFalse(reports["cold"]["passed"])
        self.assertFalse(reports["steady"]["passed"])
        self.assertLess(reports["cold"]["started_reads"], reports["cold"]["offered_reads"])
        self.assertEqual(reports["steady"]["started_reads"], 0)
        self.assertEqual(acks, [])

    async def test_timer_waking_before_deadline_is_rearmed(self):
        from run_read_mix import wait_until
        with patch("run_read_mix.CLOCK", side_effect=[1, 1.5, 2]), \
                patch("run_read_mix.asyncio.sleep", new_callable=AsyncMock) as sleep:
            await wait_until(2)
        self.assertEqual([call.args for call in sleep.await_args_list], [(1,), (.5,)])
