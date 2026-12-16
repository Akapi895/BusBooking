"""Regression checks for the shared runner, without a database or a JVM."""

from datetime import date, datetime
from types import SimpleNamespace
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

import run
from environment import Trip, storage_start


class ComparisonTests(unittest.IsolatedAsyncioTestCase):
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

        async def book(client, phase, trip, user, token, key, hot, sample):
            if not hot:
                observed.append((user, trip.id, key))
            elif user == 1 and not sample.retries:
                busy = run.InvalidResponse(503, "SERVICE_UNAVAILABLE")
                busy.retry_after = 1
                raise busy
            return "success", (user, user, trip.id)

        with patch.object(run, "book", book), patch.object(run.asyncio, "sleep", new_callable=AsyncMock):
            params = ("http://localhost", "phase2", "hotspot", users, trips, "YWJj", args)
            control, _ = await run.workload(*params, control=True)
            mixed, _ = await run.workload(*params)
        self.assertEqual(observed[:2], [(42, 4, "ab-41"), (43, 6, "ab-42")])
        self.assertEqual(observed[:2], observed[2:])
        self.assertEqual(control["schedule_sha256"], mixed["regular_during_hotspot"]["schedule_sha256"])
        self.assertEqual(mixed["retries_after_initial_503"], {"attempted": 1, "success": 1})
        self.assertEqual(mixed["started"], 41)
