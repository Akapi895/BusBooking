"""Contract tests for diagnostics, independent of PostgreSQL and Java."""
from datetime import datetime
from types import SimpleNamespace
import unittest
from unittest.mock import MagicMock, patch

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "comparison"))

from environment import Trip
import extended as ext
import run as driver


class Diagnostics(unittest.IsolatedAsyncioTestCase):
    def test_slow_bursts_are_diagnostic_only(self):
        sample = dict(success=20, generator_valid=True, errors={}, hold_latency=dict(count=20, p95_ms=750),
                      schedule_sha256="same", clean_run=True)
        for profile in ext.BURSTS:
            report = dict(profile=profile, round=1, clean_run=True, regular_during_hotspot=sample)
            result = ext.burst_diagnostic(report, sample, 20)
            self.assertTrue(result["clean"])
            self.assertIsNone(result["hold_target_met"])
            self.assertEqual(result["during_hold_p95_ms"], 750)
            self.assertFalse(ext.burst_diagnostic(report, dict(sample, schedule_sha256="other"), 20)["clean"])

    def setUp(self):
        self.trip = Trip(7, 1, 2, datetime(2027, 1, 1))
        self.booking = dict(id=12, tripId=7, quantity=1, totalAmount=driver.PRICE, status="HELD")

    def test_reference_profiles_unchanged(self):
        self.assertEqual(driver.PROFILES, {
            "normal": (50, 1), "high": (200, 10), "peak": (500, 10), "soak": (50, 10),
            "hotspot": (0, 0), "read": (50, 0), "write": (0, 10)})
        self.assertEqual(ext.PEAK_WRITE, (500, 25))
        self.assertEqual(ext.MIXED, (200, 10))

    def test_only_read_started_after_ack_can_be_stale(self):
        self.assertEqual(ext.observation(40, False), "before_or_during")
        self.assertEqual(ext.observation(40, True), "stale")
        self.assertEqual(ext.observation(39, True), "updated")
        self.assertEqual(ext.observation(38, False), "impossible")
        for seats in (-1, 41, None, True):
            with self.assertRaises(driver.InvalidResponse):
                ext.inventory(dict(id=7, availableSeats=seats), self.trip)

    def test_booking_must_match_owner_history_id_and_state(self):
        for status, booking in (("HELD", 11), ("CONFIRMED", 12)):
            with self.assertRaises(driver.InvalidResponse):
                ext.verify_booking(self.booking, self.trip, status, booking)

    def test_journey_or_early_staleness_invalidates_the_run(self):
        sample = dict(oracle={"passed": True}, generator_valid=True, errors={})
        self.assertTrue(ext.clean(sample))
        self.assertFalse(ext.clean(dict(sample, warmup=dict(sample, fresh=False))))
        self.assertFalse(ext.clean(dict(sample, journey=dict(valid=False))))
        self.assertFalse(ext.clean(dict(sample, fresh=False)))

    async def test_hold_only_never_calls_confirm(self):
        sample = driver.Sample()
        with patch.object(driver, "request", return_value=self.booking) as request, \
                patch.object(ext, "perf_counter", return_value=3.0):
            result, ack = await ext.hold(None, self.trip, 10, "token", "k", False, sample, 1.5, None)
        self.assertEqual((result, ack), ("success", (12, 10, 7, "k")))
        self.assertEqual(sample.hold_ms, [1500])
        self.assertEqual(sample.confirm_ms, [])
        self.assertEqual(request.await_count, 1)

    async def test_sold_out_only_valid_on_contested_trip(self):
        with patch.object(driver, "request", side_effect=driver.InvalidResponse(409, "INSUFFICIENT_SEATS")):
            for hot in (True, False):
                call = ext.hold(None, self.trip, 10, "token", "k", hot, driver.Sample(), 1.5, None)
                if hot:
                    self.assertEqual(await call, ("sold_out", None))
                else:
                    with self.assertRaises(driver.InvalidResponse):
                        await call

    def test_regular_sample_requires_all_holds_and_valid_dispatch(self):
        sample = dict(success=20, generator_valid=True, errors={}, hold_latency=dict(count=20, p95_ms=500))
        self.assertTrue(ext.regular_served(sample, 20))
        for failure in (dict(success=19), dict(generator_valid=False), dict(unexpected_regular_503=1),
                        dict(hold_latency=dict(count=19, p95_ms=501))):
            self.assertFalse(ext.regular_served(dict(sample, **failure), 20))

    def test_db_requires_owner_key_and_restored_inventory(self):
        def reconcile(state="CANCELLED", seat=40, key="k", user=10):
            conn = MagicMock()
            conn.execute.side_effect = [
                SimpleNamespace(fetchall=lambda: [(12, user, 7, 1, driver.PRICE, state, key, 10)]),
                SimpleNamespace(fetchall=lambda: [(7, seat, 40, 40)])]
            with patch.object(ext.psycopg, "connect") as factory:
                factory.return_value.__enter__.return_value = conn
                return ext.reconcile_states({}, [], [(12, 10, 7, "k")], state, [self.trip])["passed"]
        self.assertTrue(reconcile())
        self.assertTrue(reconcile("HELD", 39))
        self.assertFalse(reconcile("HELD", 40))
        self.assertFalse(reconcile(seat=39))
        self.assertFalse(reconcile(key="wrong"))
        self.assertFalse(reconcile(user=11))

    def test_journey_schedule_must_match_even_with_equal_background(self):
        group = dict(schedule_sha256="background", offered=10, started=10)
        report = dict(group, journey=dict(schedule_sha256="plan", offered=1, started=1))
        before = driver.schedule_signatures(report)
        report["journey"]["schedule_sha256"] = "different"
        self.assertNotEqual(before, driver.schedule_signatures(report))

    def test_phase1_cancel_checks_owner_and_seats_without_idempotency(self):
        for user, seats, expected in [(10, 40, True), (11, 40, False), (10, 39, False)]:
            with patch.object(ext.psycopg, "connect") as factory:
                conn = factory.return_value.__enter__.return_value
                conn.execute.side_effect = [
                    SimpleNamespace(fetchall=lambda: [(12, user, 7, 1, driver.PRICE, "CANCELLED")]),
                    SimpleNamespace(fetchall=lambda: [(7, seats, 40, 40)])]
                result = ext.reconcile_states({}, [], [(12, 10, 7, None)], "CANCELLED", [self.trip], "phase1")
                self.assertEqual(result["passed"], expected)
                self.assertNotIn("booking_idempotency", conn.execute.call_args_list[0].args[0])
