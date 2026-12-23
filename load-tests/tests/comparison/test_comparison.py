"""Regression checks for the shared runner, without a database or a JVM."""

from datetime import date, datetime
from contextlib import closing
import json
import sqlite3
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "comparison"))

import build_kit
import run
from environment import Trip, backend, reconcile, storage_start


class ComparisonTests(unittest.IsolatedAsyncioTestCase):
    async def test_hold_includes_retry_wait_but_excludes_confirmation_and_phase1(self):
        trip = Trip(7, 1, 2, datetime(2027, 1, 1))
        held = dict(tripId=7, id=12, quantity=1, totalAmount=run.PRICE, status="HELD")
        confirmed = dict(held, status="CONFIRMED")
        sample = run.Sample()
        direct = run.Sample()
        busy = run.InvalidResponse(503, "SERVICE_UNAVAILABLE")
        with patch.object(run, "request", side_effect=[busy, held, confirmed, confirmed]), \
                patch.object(run, "perf_counter", side_effect=[2.25, 3.0]):
            with self.assertRaises(run.InvalidResponse):
                await run.book(None, "phase2", trip, 1, "token", "key", True, sample, due=1.0)
            await run.book(None, "phase2", trip, 1, "token", "key", True, sample, due=1.0)
            await run.book(None, "phase1", trip, 1, "token", "key", True, direct, due=1.0)
        self.assertEqual(sample.hold_ms, [1250])
        self.assertEqual(sample.confirm_ms, [750])
        self.assertNotIn("hold_latency", direct.summary(0, 1, False))

    async def test_hold_is_recorded_even_when_confirmation_fails(self):
        sample = run.Sample()
        trip = Trip(7, 1, 2, datetime(2027, 1, 1))
        held = dict(tripId=7, id=12, quantity=1, totalAmount=run.PRICE, status="HELD")
        with patch.object(run, "request", side_effect=[held, TimeoutError()]), \
                patch.object(run, "perf_counter", return_value=2.125), self.assertRaises(TimeoutError):
            await run.book(None, "phase2", trip, 1, "token", "key", False, sample, due=2.0)
        self.assertEqual(sample.hold_ms, [125])
        self.assertEqual(sample.summary(0, 1, False)["confirm_latency"]["count"], 0)

    async def test_probe_waits_for_up_without_falling_back_to_locations(self):
        for phase, states, path in (
            ("phase1", [(200, [])], "/api/locations"),
            ("phase2", [(503, {}), (200, {"status": "DOWN"}), (200, {"status": "UP"})], "/readyz"),
        ):
            with (tempfile.TemporaryDirectory() as work, patch("environment.subprocess.Popen") as app,
                  patch("environment.aiohttp.ClientSession") as session, patch("environment.asyncio.sleep", AsyncMock())):
                app.return_value.poll.return_value = None
                client = session.return_value.__aenter__.return_value
                responses = []
                for status, body in states:
                    context = MagicMock()
                    response = context.__aenter__.return_value
                    response.status = status
                    response.json = AsyncMock(return_value=body)
                    response.read = AsyncMock()
                    responses.append(context)
                client.get = MagicMock(side_effect=responses)
                db = dict(port=5432, dbname="test", user="test", password="test")
                async with backend("app.jar", db, "key", Path(work) / "log", 5, [], phase=phase) as url:
                    self.assertEqual([call.args[0] for call in client.get.call_args_list],
                                     [url + path] * len(states))
                app.return_value.terminate.assert_called_once()

    def test_reconcile_reads_the_correct_capacity_for_each_schema(self):
        with closing(sqlite3.connect(":memory:")) as conn, patch("environment.psycopg.connect") as connect:
            conn.executescript("""
                CREATE TABLE bookings(id, user_id, trip_id, quantity, total_amount, status);
                CREATE TABLE vehicles(id, seat_capacity);
                CREATE TABLE trips(id, vehicle_id, available_seats);
                INSERT INTO vehicles VALUES (1, 40);
                INSERT INTO trips VALUES (1, 1, 40);
            """)
            # Use the same reconciliation query with SQLite's parameter markers.
            connect.return_value.__enter__.return_value.execute.side_effect = (
                lambda query, args=(): conn.execute(query.replace("%s", "?"), args))
            def check(phase="phase2", ack=()):
                return reconcile({}, ack, phase, {1})

            self.assertTrue(check("phase1")["passed"])
            self.assertIsNone(check("phase1")["idempotency_mismatches"])
            conn.execute("ALTER TABLE trips ADD COLUMN seat_capacity INTEGER DEFAULT 40")
            conn.execute("CREATE TABLE booking_idempotency(booking_id,user_id,request_key)")
            self.assertTrue(check()["passed"])
            conn.execute("UPDATE trips SET seat_capacity=41")
            self.assertEqual(check()["seat_violations"], 1)
            conn.execute("UPDATE trips SET available_seats=41")
            self.assertFalse(check()["passed"])
            conn.execute("UPDATE trips SET id=2, available_seats=40, seat_capacity=40")
            self.assertEqual((check()["missing_trips"], check()["unexpected_trips"]), (1, 1))
            self.assertFalse(check()["passed"])
            conn.execute("UPDATE trips SET id=1, available_seats=39")
            conn.execute("INSERT INTO bookings VALUES(8,10,1,1,150000,'CONFIRMED')")
            ack = [(8, 10, 1, "pc-9")]
            self.assertFalse(check(ack=ack)["passed"])
            conn.execute("INSERT INTO booking_idempotency VALUES(8,10,'wrong')")
            self.assertFalse(check(ack=ack)["passed"])
            conn.execute("UPDATE booking_idempotency SET request_key='pc-9'")
            self.assertTrue(check(ack=ack)["passed"])

    def test_rates_are_capped_only_for_smoke(self):
        self.assertEqual(run.rates("normal", True), (5, 1))
        self.assertEqual(run.rates("peak", True), (5, 1))
        self.assertEqual(run.rates("read", True), (5, 0))
        self.assertEqual(run.rates("write", True), (0, 1))
        for profile, expected in run.PROFILES.items():
            self.assertEqual(run.rates(profile, False), expected)

    async def test_burst_counts_first_transmission_and_rejects_missing_or_spread_samples(self):
        sample = run.Sample(group="hot")
        sample.started = 2
        sample.lag = [0, 1]
        sample.first_attempt = [1, 2]
        sample.latencies["booking"] = sample.all_latencies["booking"] = [1, 2]
        sample.dispatch = [run.Dispatch(0, reused=True), run.Dispatch(0, reused=True)]
        with patch.object(run, "perf_counter", side_effect=[.001, .005, .010, .014]):
            for timing in sample.dispatch:
                await run.TimedBooking({}, timing).write_with_length(AsyncMock(), None)
        report = sample.summary(2, 2, False)
        self.assertTrue(report["generator_valid"])
        self.assertEqual(report["dispatch_lag"]["count"], 2)
        self.assertAlmostEqual(report["dispatch_span_ms"], 9)
        sample.dispatch[1].sent = .156
        self.assertFalse(sample.summary(2, 2, False)["generator_valid"])
        sample.group = "regular"
        sample.dispatch[1].due = .15
        self.assertTrue(sample.summary(2, 2, False)["generator_valid"])
        sample.dispatch.clear()
        self.assertFalse(sample.summary(2, 2, False)["generator_valid"])

    async def test_all_latency_includes_rejections_and_timeouts_once(self):
        trips = [Trip(i, i, i + 1, datetime(2027, 1, 1)) for i in range(1, 7)]
        args = SimpleNamespace(smoke=False, hot_clients=3, regular_clients=1)

        async def book(client, phase, trip, user, token, key, hot, sample, *, due, timing=None):
            if user == 2:
                return "sold_out", None
            if user == 3:
                raise TimeoutError()
            return "success", (user, user, trip.id)

        with patch.object(run, "book", book), patch.object(run, "warm_connections", new_callable=AsyncMock):
            report, _ = await run.workload("http://localhost", "phase1", "hotspot", [1, 2, 3, 4],
                                           trips, "YWJj", args)
        self.assertEqual(report["latency_all"]["booking"]["count"], 3)
        self.assertEqual(report["latency"]["booking"]["count"], 1)
        self.assertEqual(report["latency"]["sold_out"]["count"], 1)
        self.assertEqual(report["errors"], {"booking:TimeoutError": 1})
        self.assertEqual(report["scheduler_lag"]["count"], 3)

    def test_manifest_rejects_tampered_jar_and_missing_runner(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            hashes = {}
            for name in (*build_kit.FILES, *build_kit.JARS.values()):
                path = root / name
                path.parent.mkdir(exist_ok=True, parents=True)
                path.write_text(name)
                hashes[name] = build_kit.sha256(path)
            manifest = dict(commits={"phase1": "a", "phase2": "b"}, sha256=hashes)
            path = root / build_kit.MANIFEST
            path.write_text(json.dumps(manifest))
            self.assertEqual(build_kit.verify(root), manifest)
            for script in ("extended.py", "test_extended.py"):
                runner = root / ("load-tests/tests/comparison" if script.startswith("test_") else "load-tests/comparison") / script
                original = runner.read_bytes()
                runner.write_bytes(b"changed")
                with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                    build_kit.verify(root)
                runner.write_bytes(original)
            (root / build_kit.JARS["phase1"]).write_text("changed")
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                build_kit.verify(root)
            del hashes["load-tests/comparison/run.py"]
            path.write_text(json.dumps(manifest))
            with self.assertRaisesRegex(ValueError, "Incomplete"):
                build_kit.verify(root)

    def test_midnight_rolls_back_only_in_phase_one_storage(self):
        day = date(2027, 1, 1)
        self.assertEqual(storage_start(day, "phase1"), datetime(2026, 12, 31, 17))
        self.assertEqual(storage_start(day, "phase2"), datetime(2027, 1, 1))

    async def test_preflight_rejects_shift_even_when_ids_match(self):
        trip = Trip(1, 1, 2, datetime(2027, 1, 1, 20))
        shifted = dict(id=1, departureTime="2027-01-02T03:00:00", arrivalTime="2027-01-02T05:00:00",
                       availableSeats=40, price=150000, status="SCHEDULED")
        with patch.object(run, "read", side_effect=[[], [shifted]]):
            with self.assertRaisesRegex(ValueError, "departureTime"):
                await run.preflight("http://localhost", [trip])

    async def test_preflight_rejects_wrong_ids_with_same_result_count(self):
        trip = Trip(1, 1, 2, datetime(2027, 1, 1))
        detail = dict(id=1, departureTime="2027-01-01T00:00:00", arrivalTime="2027-01-01T02:00:00",
                      availableSeats=40, price=150000, status="SCHEDULED")
        locations = [dict(id=i, name=f"Benchmark Station {i}") for i in range(1, run.LOCATION_COUNT + 1)]
        with patch.object(run, "request", side_effect=[locations, detail, [dict(detail, id=2)]]):
            with self.assertRaisesRegex(run.InvalidResponse, "search_ids"):
                await run.preflight("http://localhost", [trip])

    async def test_http_and_business_windows_count_different_events(self):
        sample = run.Sample(deadline=2)
        client = MagicMock()
        response = client.request.return_value.__aenter__.return_value
        response.headers = {"Retry-After": "1"}
        response.json = AsyncMock(return_value={})
        with patch.object(run, "perf_counter", side_effect=[0.2, 0.5, 1.5, 2.1]):
            response.status = 503
            with self.assertRaises(run.InvalidResponse):
                await run.request(client, "POST", "/api/bookings", 201, sample=sample)
            response.status = 201
            await run.request(client, "POST", "/api/bookings", 201, sample=sample)
            response.status = 200
            await run.request(client, "POST", "/api/bookings/1/confirm", 200, sample=sample)
            await run.request(client, "GET", "/api/locations", 200, sample=sample)
        sample.successful_in_window = 1
        summary = sample.summary(2, 2, False)
        self.assertEqual(summary["http_calls"], {"create": 2, "confirm": 1, "read": 1})
        self.assertEqual(summary["http_completed"], 4)
        self.assertEqual(summary["http_throughput_rps"], 1.5)
        self.assertEqual(summary["business_throughput_ops_s"], 0.5)

    async def test_hotspot_replays_control_and_keeps_retries_out_of_schedule(self):
        args = SimpleNamespace(smoke=False, hot_clients=41, regular_clients=2)
        trips = [Trip(i, i, i + 1, datetime(2027, 1, 1)) for i in range(1, 7)]
        users = list(range(1, 44))
        observed = []

        async def book(client, phase, trip, user, token, key, hot, sample, *, due, timing=None):
            if not hot:
                observed.append((user, trip.id, key))
            elif user == 1 and not sample.retries:
                busy = run.InvalidResponse(503, "SERVICE_UNAVAILABLE")
                busy.retry_after = 1
                raise busy
            return "success", (user, user, trip.id)

        with patch.object(run, "book", book), patch.object(run, "warm_connections", new_callable=AsyncMock):
            params = ("http://localhost", "phase2", "hotspot", users, trips, "YWJj", args)
            control, _ = await run.workload(*params, control=True)
            mixed, _ = await run.workload(*params)
        self.assertEqual(observed[:2], [(42, 4, "pc-41"), (43, 6, "pc-42")])
        self.assertEqual(observed[:2], observed[2:])
        self.assertEqual(control["schedule_sha256"], mixed["regular_during_hotspot"]["schedule_sha256"])
        self.assertEqual(mixed["retries_after_initial_503"], {"attempted": 1, "success": 1})
        self.assertEqual(mixed["started"], 41)
        self.assertEqual(mixed["latency_all"]["booking"]["count"], 41)
        self.assertEqual(mixed["latency_first_attempt"]["count"], 41)
        self.assertGreater(mixed["latency_all"]["booking"]["p99_ms"], 990)
        self.assertLess(mixed["latency_first_attempt"]["p99_ms"], 990)

    async def test_regular_busy_recovery_cannot_hide_initial_503(self):
        args = SimpleNamespace(smoke=False, hot_clients=41, regular_clients=1)
        trips = [Trip(i, i, i + 1, datetime(2027, 1, 1)) for i in range(1, 5)]

        async def book(client, phase, trip, user, token, key, hot, sample, *, due, timing=None):
            if timing is not None:
                timing.status, timing.sent, timing.reused = 503, timing.due, True
                error = run.InvalidResponse(503, "SERVICE_UNAVAILABLE")
                error.retry_after = 1
                raise error
            return "success", (1, user, trip.id, key)

        with patch.object(run, "book", book), patch.object(run, "warm_connections", new_callable=AsyncMock):
            for phase in run.PHASES:
                report, _ = await run.workload("http://localhost", phase, "hotspot", list(range(1, 43)),
                                               trips, "YWJj", args, control=True)
                self.assertEqual(report["unexpected_regular_503"], 1)
                self.assertEqual(report["success"], int(phase == "phase2"))
                self.assertTrue(report["generator_valid"])
                self.assertFalse(run.valid_sample(report))
