from pathlib import Path
import sys
import unittest
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/diagnostics"))

from analyze_hold_timing import analyze
from run_hotspot_scaling import load_timings, timed_samples
from assess_hotspot import assess, compare
from run_hotspot_scaling import backend_counters, group_report, hold, main, report_diagnostics, summarize


class TimingTest(unittest.TestCase):
    def test_p95_is_one_observed_request_not_sum_of_stage_percentiles(self):
        def group(extra):
            samples = [{"client_ms": i + extra, "status": 201, "attempts": 1,
                        "stages_ms": {"admission": i if i < 19 else 0, "commit": i if i >= 19 else 0},
                        "outside_filter_ms": extra,
                        "http_ms": {"prepare": 1, "through_headers": i + extra - 2, "read": 1}}
                       for i in range(20, 0, -1)]
            return {"samples": samples, "p95_ms": 19 + extra}

        burst = {"pass": True, "regular_p95_within_budget": False,
                 "regular_alone": group(2), "regular_mixed": group(12)}
        result = analyze({"jar_sha256": "test", "runs": {"1": burst}})["runs"]["1"]
        self.assertEqual(result["passed_p95"], 1)
        self.assertEqual(result["mean_delta_ms"]["residual"], 10)
        self.assertEqual(result["mean_delta_ms"]["total"], 10)
        self.assertEqual(result["mean_delta_ms"]["commit"], 0)
        self.assertEqual(result["after_first_mean_delta_ms"], {})
        burst["regular_mixed"]["samples"][1]["attempts"] = 2
        with self.assertRaises(ValueError):
            analyze({"jar_sha256": "test", "runs": {"1": burst}})

    def test_join_requires_complete_matching_request(self):
        trace = "asr02-" + "1" * 32
        line = "asr02_ns " + trace + " {jwt=1000000, principal=2000000, principal_pool=2000000, " \
               "admission=2000000, tx_open_pool=1000000, inventory=1000000, commit=1000000, response=1000000}"
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "backend-1.log"
            path.write_text(line)
            row = {"row": (201, None, 1, 14), "trace": trace, "lag_ms": 1, "retried": False}
            sample = timed_samples([row], load_timings(Path(tmp)))[0]
            self.assertEqual(sample["outside_filter_ms"], 3)
            self.assertEqual(sample["stages_ms"]["principal_pool"], 2)
            for bad in ("", line + "\n" + line, line.replace("jwt", "missing")):
                path.write_text(bad)
                with self.assertRaises(RuntimeError):
                    timed_samples([row], load_timings(Path(tmp)))


class HotspotAcceptanceTest(unittest.TestCase):
    def setUp(self):
        regular = {"pass": True, "request_bindings_verified": True, "status_counts": {"201": 20}, "p95_ms": 100}
        self.row = {"pass": True, "available_seats": 0, "request_bindings_verified": True,
                    "status_counts": {"201": 40, "409": 120},
                    "first_status_counts": {"201": 40, "409": 120}, "unattributed_503": 0,
                    "all_seats_held_ms": 10000, "p99_ms": 2000, "regular_alone": regular,
                    "regular_mixed": dict(regular, p95_ms=120)}
        self.data = {"jar_sha256": "a" * 64, "profiles": [], "clients": 160, "capacity": 40, "dispatch": "local",
                     "regular_clients": 20, "retry": True,
                     "runs": {str(i): {"bursts": [self.row]} for i in (1, 2, 3)}}

        self.candidate = dict(self.data, jar_sha256="b" * 64)

    def test_only_measure_after_normal_warmup_counts_for_asr02(self):
        self.data["runs"] = {"1": self.row}
        self.assertIsNone(assess(self.data)["asr02_pair_pass"])
        self.data["steady_state"] = True
        self.assertIsNone(assess(self.data)["asr02_pair_pass"])
        self.row["warmup"] = {
            "seconds": 30, "read_status": {"200": 1500},
            "holds": {"pass": True, "status_counts": {"201": 30}, "p95_ms": 2000,
                      "inventory_verified": True, "request_bindings_verified": True},
        }
        self.assertTrue(assess(self.data)["asr02_pair_pass"])
        self.row["regular_mixed"]["p95_ms"] = 501
        self.assertFalse(assess(self.data)["asr02_pair_pass"])
        self.row["warmup"]["holds"]["inventory_verified"] = False
        self.assertIsNone(assess(self.data)["asr02_pair_pass"])

    def test_false_shortage_fails_even_if_old_report_marked_pass(self):
        self.row.update(available_seats=39, status_counts={"201": 1, "409": 159}, all_seats_held_ms=None)
        result = compare(self.data, self.candidate)["B"]
        self.assertFalse(result["burst_checks_pass"])
        self.assertEqual(result["runs"]["1"]["failed_bursts"]["shortage_consistent"], [1])
        self.row.update(status_counts={"201": 1, "503": 159})
        self.assertTrue(compare(self.data, self.candidate)["B"]["burst_checks_pass"])

    def test_unverified_request_bindings_cannot_pass(self):
        del self.row["regular_mixed"]["request_bindings_verified"]
        self.assertFalse(compare(self.data, self.candidate)["B"]["burst_checks_pass"])

    def test_comparison_requires_distinct_valid_hashes(self):
        for digest in ["a" * 64, "A" * 64, "", "x" * 64, None]:
            with self.subTest(digest=digest), self.assertRaises(ValueError):
                compare(self.data, dict(self.candidate, jar_sha256=digest))

    def test_comparison_requires_matching_profiles(self):
        with self.assertRaisesRegex(ValueError, "profiles"):
            compare(self.data, dict(self.candidate, profiles=["request-timing"]))
        with self.assertRaisesRegex(ValueError, "profiles"):
            compare(self.data, dict(self.candidate, profiles=None))
        with self.assertRaisesRegex(ValueError, "warm-up"):
            compare(self.data, dict(self.candidate, warm_regular=True))

    def test_growth_tail_and_fill_time_are_diagnostic_only(self):
        self.row.update(regular_p95_within_budget=False, all_seats_held_ms=11000, p99_ms=2001)
        self.row["regular_mixed"]["p95_ms"] = 500
        report = compare(self.data, self.candidate)["B"]
        self.assertTrue(report["burst_checks_pass"])
        diag = report["runs"]["1"]["diagnostics"]
        self.assertEqual(diag["growth_over_20pct"], [1])
        self.assertEqual(diag["hot_p99_over_2s"], [1])
        self.assertEqual(diag["all_seats_held_ms"], [11000])
        self.row["all_seats_held_ms"] = None
        self.assertEqual(compare(self.data, self.candidate)["B"]["runs"]["1"]["diagnostics"]["not_filled"], [1])

    def test_absolute_latency_checks_both_windows_and_ignores_saved_verdict(self):
        self.row["regular_p95_within_budget"] = True
        for group in ("regular_alone", "regular_mixed"):
            self.row[group]["p95_ms"] = 501
            self.assertFalse(compare(self.data, self.candidate)["B"]["burst_checks_pass"])
            self.row[group]["p95_ms"] = 500
        self.assertTrue(compare(self.data, self.candidate)["B"]["burst_checks_pass"])

    def test_fast_rejections_and_bad_inventory_cannot_pass(self):
        self.row["regular_mixed"]["status_counts"] = {"201": 19, "503": 1}
        self.assertFalse(compare(self.data, self.candidate)["B"]["burst_checks_pass"])
        self.row["regular_mixed"]["status_counts"] = {"201": 20}
        self.row["pass"] = False
        self.assertFalse(compare(self.data, self.candidate)["B"]["burst_checks_pass"])

    def test_rejects_different_affinity_or_admission(self):
        for field in ("cpu_layout", "admission_overrides"):
            with self.assertRaises(ValueError):
                compare(self.data, dict(self.candidate, **{field: {"other": 2}}))

    def test_rejects_incomplete_comparison(self):
        with self.assertRaises(ValueError):
            compare(self.data, dict(self.candidate, clients=80))
        del self.data["runs"]["3"]
        with self.assertRaises(ValueError):
            compare(self.data, self.candidate)


class HotspotSummaryTest(unittest.TestCase):
    def test_isolated_cpu_domains_cover_allowed_cpus_without_overlap(self):
        with TemporaryDirectory() as tmp, patch.dict("os.environ", {"PGPASSWORD": "test"}), \
                patch("run_hotspot_scaling.scenario", return_value={"pass": True}) as scenario, \
                patch("psutil.Process") as process:
            from zipfile import ZipFile
            jar = Path(tmp) / "app.jar"
            with ZipFile(jar, "w") as archive:
                archive.writestr("BOOT-INF/classes/com/example/busbooking/platform/internal/config/RequestTimingConfig.class", "")
            allowed = list(range(4, 20))
            process.return_value.cpu_affinity.return_value = allowed
            with patch.object(sys, "argv", ["hotspot", "--jar", str(jar), "--output", str(Path(tmp) / "out"),
                                            "--regular-clients", "20", "--isolate", "--request-timing"]):
                self.assertEqual(main(), 0)
            self.assertTrue(scenario.call_args.kwargs["timing"])
            layout = scenario.call_args.kwargs["layout"]
            self.assertEqual(sorted(layout["backend"] + layout["hot"] + layout["regular"]), allowed)
            self.assertTrue(all(layout.values()))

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
                self.assertEqual(call.kwargs, {"retry": True, "regular": 20, "layout": None, "timing": False,
                                               "warm_regular": False, "steady_state": False})
            self.assertEqual([call.args[3:] for call in scenario.call_args_list],
                             [(80, 1, 5, overrides), (80, 2, 5, overrides)])

    def test_accounts_for_acknowledgements_and_expected_rejections(self):
        rows = [
            (201, None, 101, 10),
            (201, None, 102, 20),
            (409, "INSUFFICIENT_SEATS", None, 30),
            (503, "SERVICE_UNAVAILABLE", None, 40),
        ]
        report = summarize(rows, 2, 0, [101, 102], capacity=2)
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

    @staticmethod
    def results(trips):
        return [{"row": (201, None, i, 40), "trip_id": trip, "first": 201,
                 "user_id": 10 + i, "request_key": f"key-{i}",
                 "first_ms": 40, "finished": 0.05, "retried": False} for i, trip in enumerate(trips, 1)]

    def test_mixed_checks_each_trip_and_key_not_only_aggregate_inventory(self):
        results = self.results([1, 2])
        for inventory, linked, ok in [([(1, 39), (2, 39)], "key-2", True), ([(1, 38), (2, 40)], "key-2", False),
                                       ([(1, 39), (2, 39)], None, False)]:
            db = Mock()
            db.execute.side_effect = [inventory, Mock(fetchall=lambda: [(1, 1, 1, 11, "key-1"), (2, 2, 1, 12, linked)])]
            self.assertEqual(group_report(db, results)["pass"], ok)

    def test_swapped_ids_users_or_keys_on_same_trip_fail(self):
        for field in ("row", "user_id", "request_key"):
            with self.subTest(field=field):
                results = self.results([1, 1])
                results[0][field], results[1][field] = results[1][field], results[0][field]
                db = Mock()
                db.execute.side_effect = [[(1, 38)], Mock(fetchall=lambda: [(1, 1, 1, 11, "key-1"),
                                                                            (2, 1, 1, 12, "key-2")])]
                report = group_report(db, results)
                self.assertFalse(report["request_bindings_verified"])
                self.assertFalse(report["pass"])

    def test_one_hold_and_159_false_rejections_fail_with_39_free_seats(self):
        results = self.results([1] * 160)
        for status, error, ok in [(409, "INSUFFICIENT_SEATS", False), (503, "SERVICE_UNAVAILABLE", True)]:
            for item in results[1:]:
                item.update(row=(status, error, None, 40), first=status)
            db = Mock()
            db.execute.side_effect = [[(1, 39)], Mock(fetchall=lambda: [(1, 1, 1, 11, "key-1")])]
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
            self.assertEqual(report["timers"]["hikaricp_connections_acquire"], {"samples": 20, "mean_ms": 2})
            self.assertTrue(report["regular_p95_within_budget"])
            self.assertEqual(report["regular_p95_growth_pct"], 21)
            self.assertTrue(report["pass"])
