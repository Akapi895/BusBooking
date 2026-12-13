from pathlib import Path
import sys
import unittest
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

from run_hotspot_scaling import backend_counters, group_report, hold, main, report_diagnostics, summarize


class HotspotSummaryTest(unittest.TestCase):
    def test_both_scenarios_receive_the_same_admission_overrides(self):
        with TemporaryDirectory() as tmp, patch.dict("os.environ", {"PGPASSWORD": "test"}), \
                patch("run_hotspot_scaling.scenario", return_value={"pass": True}) as scenario:
            args = ["hotspot", "--jar", __file__, "--output", str(Path(tmp) / "result"),
                    "--clients", "80", "--bursts", "5", "--per-trip", "4", "--wait-ms", "500",
                    "--max-waiting", "128", "--retry", "--regular-clients", "20"]
            with patch.object(sys, "argv", args):
                self.assertEqual(main(), 0)
            overrides = {"max-in-flight-per-trip": 4, "admission-wait-ms": 500, "max-waiting": 128}
            for call in scenario.call_args_list:
                self.assertEqual(call.kwargs, {"retry": True, "regular": 20})
            self.assertEqual([call.args[3:] for call in scenario.call_args_list],
                             [(80, 1, 5, overrides), (80, 2, 5, overrides)])

    def test_accounts_for_acknowledgements_and_expected_rejections(self):
        rows = [
            (201, None, 101, 10),
            (201, None, 102, 20),
            (409, "INSUFFICIENT_SEATS", None, 30),
            (503, "SERVICE_UNAVAILABLE", None, 40),
        ]
        report = summarize(rows, 2, 38, [101, 102])
        self.assertTrue(report["pass"])
        self.assertEqual(report["p95_ms"], 40)
        self.assertEqual(report["bookings_per_second"], 1)

    def test_fails_on_an_unacknowledged_booking_or_inconsistent_seats(self):
        rows = [(201, None, 101, 10)]
        self.assertFalse(summarize(rows, 1, 38, [101, 102])["pass"])
        self.assertFalse(summarize(rows, 1, 40, [101])["pass"])

    def test_fails_on_no_successes_or_on_an_unexpected_status(self):
        self.assertFalse(summarize([(503, "SERVICE_UNAVAILABLE", None, 10)], 1, 40, [])["pass"])
        rows = [(201, None, 101, 10), (409, "IDEMPOTENCY_CONFLICT", None, 20)]
        self.assertFalse(summarize(rows, 1, 39, [101])["pass"])

    @staticmethod
    def response(status, error=None, delay=None):
        reply = Mock(status_code=status, headers={"Retry-After": delay})
        reply.json.return_value = {"error": error, "id": 99 if status == 201 else None}
        return reply

    @patch("run_hotspot_scaling.time.sleep")
    def test_retry_keeps_the_request_and_key_and_only_waits_once(self, sleep):
        client = Mock()
        busy = self.response(503, "SERVICE_UNAVAILABLE", "1")
        client.post.side_effect = [busy, busy]
        result = hold(client, "http://localhost", {"tripId": 8}, {"Idempotency-Key": "same"}, True, 0.25)
        self.assertTrue(result["retried"])
        self.assertEqual(result["row"][0], 503)
        self.assertEqual(client.post.call_count, 2)
        self.assertEqual(*client.post.call_args_list)
        sleep.assert_called_once_with(1.25)

    def test_never_retries_sold_out_invalid_delay_or_when_disabled(self):
        for response, enabled in [(self.response(409, "INSUFFICIENT_SEATS"), True),
                                  (self.response(503, "SERVICE_UNAVAILABLE", "4"), True),
                                  (self.response(503, "SERVICE_UNAVAILABLE", "1"), False)]:
            client = Mock()
            client.post.return_value = response
            result = hold(client, "http://localhost", {}, {}, enabled, 0)
            self.assertFalse(result["retried"])
            client.post.assert_called_once()

    def test_mixed_checks_each_trip_and_key_not_only_aggregate_inventory(self):
        results = [{"row": (201, None, i, 40), "trip_id": i, "first": 201,
                    "first_ms": 40, "finished": 0.05, "retried": False} for i in (1, 2)]
        for inventory, linked, ok in [([(1, 39), (2, 39)], 2, True), ([(1, 38), (2, 40)], 2, False),
                                       ([(1, 39), (2, 39)], None, False)]:
            db = Mock()
            db.execute.side_effect = [inventory, Mock(fetchall=lambda: [(1, 1, 1, 1), (2, 2, 1, linked)])]
            self.assertEqual(group_report(db, results)["pass"], ok)

    def test_rejection_counters_are_summed_across_instances(self):
        with patch("run_hotspot_scaling.requests.Session") as session:
            client = session.return_value.__enter__.return_value
            client.get.return_value.text = ('booking_hold_rejections_total{reason="queue_full"} 2.0\n'
                                            'booking_hold_rejections_total{reason="db_lock"} 1.0\n')
            client.get.return_value.text += ('booking_admission_wait_seconds_count 5\n'
                                             'booking_admission_wait_seconds_sum 0.15\n'
                                             'hikaricp_connections_acquire_seconds_count{pool="primary"} 10\n'
                                             'hikaricp_connections_acquire_seconds_sum{pool="primary"} 0.02\n')
            report = {"pass": True, "regular_alone": {"p95_ms": 100}, "regular_mixed": {"p95_ms": 121}}
            report_diagnostics(report, backend_counters([1, 2]))
            self.assertEqual(report["rejections"], {"queue_full": 4, "db_lock": 2})
            self.assertEqual(report["timers"]["booking_admission_wait"], {"samples": 10, "mean_ms": 30})
            self.assertEqual(report["timers"]["hikaricp_connections_acquire"]["mean_ms"], 2)
            self.assertFalse(report["regular_p95_within_budget"])
            self.assertTrue(report["pass"])
