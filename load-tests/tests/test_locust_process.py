"""Exercise the real Locust hook/drain protocol against a local fake HTTP server.

This verifies the harness only, and makes no BusBooking performance claim.
"""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import itertools
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import time
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from bbtest.common import save
from bbtest.runner import aggregate
from bbtest.spike import analyze
import yaml


class Handler(BaseHTTPRequestHandler):
    forced_status = 200
    ids = itertools.count(1)
    confirmed = set()
    issued = {}
    cancelled = set()

    def do_POST(self):
        if self.path == "/api/bookings":
            data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            booking = next(self.ids)
            self.issued[booking] = self.headers["Idempotency-Key"]
            if self.server.delay:
                self.server.inflight.set()
                time.sleep(1.4)
            self.reply(dict(data, id=booking, status="HELD", unitPrice=150000, totalAmount=150000), 201)
        elif self.path.endswith("/confirm"):
            booking = int(self.path.split("/")[-2])
            if booking % 4 == 0:
                self.reply({"error": "HOLD_EXPIRED"}, 409)
                return
            self.confirmed.add(booking)
            self.reply(dict(id=booking, tripId=1, quantity=1, status="CONFIRMED",
                            unitPrice=150000, totalAmount=150000), 200)
        else:
            self.send_error(404)

    def do_DELETE(self):
        booking = int(self.path.split("/")[-1])
        self.cancelled.add(booking)
        self.reply(dict(id=booking, status="CANCELLED"), 200)

    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.path.startswith("/api/locations"):
            data = [{"id": 1}]
        else:
            data = {"id": 1, "routeId": 1, "departureTime": "2030-01-01T00:00:00",
                    "status": "SCHEDULED", "availableSeats": 40}
            if self.path.split("?")[0] == "/api/trips":
                data = [data]
        self.reply([] if self.path == "/api/users/me/bookings" else data, self.forced_status)

    def reply(self, data, status):
        body = json.dumps(data).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


class WorkerProcessTest(unittest.TestCase):
    def test_real_worker_ready_window_and_drained_failure_statistics(self):
        root = Path(os.environ.get("BB_VALIDATION_DIR", ROOT / ".validation"))
        root.mkdir(exist_ok=True)
        server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            for workload, status in (("spike", 200), ("read", 200), ("read", 503), ("mixed", 200), ("write", 200)):
                spike = workload == "spike"
                if spike:
                    workload = "read"
                server.delay = workload == "write"
                server.inflight = threading.Event()
                Handler.issued.clear()
                Handler.cancelled.clear()
                Handler.confirmed.clear()
                Handler.forced_status = status
                with tempfile.TemporaryDirectory(dir=root) as temp:
                    directory = Path(temp)
                    config = yaml.safe_load((ROOT / "config/acceptance.yaml").read_text())
                    load = dict(config["load"], think_min=0.01, think_max=0.02, drain_seconds=2,
                                connect_timeout=0.2, read_timeout=3)
                    fixture = {"users": [1, 2], "trips": [{"id": 1, "route": 1, "origin": 1, "destination": 2, "date": "2030-01-01"}],
                               "price": 150000, "capacity": 4000}
                    if spike:
                        fixture["users"] = list(range(1, 7))
                        load["spawn_rate"] = 2
                    save(directory / "fixture.json", fixture)
                    save(directory / "settings.json", {"fixture_path": str(directory / "fixture.json"), "load": load,
                        "directory": str(directory), "worker_index": 0, "workers": 1, "vu": 2,
                        "workload": workload, "seed": 1, "marker": "test"})
                    env = dict(os.environ, BB_SETTINGS=str(directory / "settings.json"), BB_JWT_SECRET="eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHg=",
                               PYTHONDONTWRITEBYTECODE="1")
                    with open(directory / "process.log", "w", encoding="utf-8") as log:
                        proc = subprocess.Popen([sys.executable, "-B", "-m", "locust", "-f", str(ROOT / "scripts/locust_workloads.py"),
                            "--headless", "--host", f"http://127.0.0.1:{server.server_port}", "-u", "2", "-r", "10",
                            "--only-summary", "--stop-timeout", "3"],
                            env=env, stdout=log, stderr=log)
                        try:
                            end = time.monotonic() + 30
                            while not (directory / "ready-0.json").exists() and time.monotonic() < end and proc.poll() is None:
                                time.sleep(0.1)
                            self.assertTrue((directory / "ready-0.json").exists(), (directory / "process.log").read_text())
                            now = time.time()
                            schedule = {"measure_start": now + 1.2, "measure_end": now + 3.2}
                            if spike:
                                schedule.update(measure_end=now + 13.2, sequence=[
                                    {"at": 0, "vu": 2}, {"at": 2, "vu": 6}, {"at": 7, "vu": 2}])
                            save(directory / "schedule.json", schedule)
                            if server.delay:
                                server.inflight.clear()
                                self.assertTrue(server.inflight.wait(5))
                                (directory / "drain").touch()
                            proc.wait(timeout=20)
                        finally:
                            if proc.poll() is None:
                                proc.kill()
                                proc.wait()
                    worker = json.loads((directory / "worker-0.json").read_text())
                    result = aggregate([worker], 12 if spike else 2, load)
                    if spike:
                        audit = analyze(directory, 1, schedule, result)
                        self.assertTrue(audit["valid"], audit["counts"])
                        self.assertEqual(audit["counts"]["completed"], result["started"])
                        self.assertTrue(7 < audit["steady_start_s"] < 12)
                        self.assertGreater(audit["windows"]["steady"]["counts"]["completed"], 0)
                        history = (directory / "worker-0-history.jsonl").read_text().splitlines()
                        self.assertEqual(max(json.loads(row)["user_count"] for row in history), 6)
                    self.assertTrue(result["complete"])
                    if workload in ("mixed", "write"):
                        lines = (directory / "bookings-0.csv").read_text().splitlines()
                        self.assertEqual(len(lines), worker["acknowledged"])
                        self.assertEqual({int(i): key for i, uid, phase, key in
                                          (line.split(",") for line in lines)}, Handler.issued)
                        self.assertNotIn("Traceback", (directory / "process.log").read_text())
                        if server.delay:
                            self.assertGreater(len(lines), 0)
                            continue
                        self.assertTrue(Handler.cancelled)
                        self.assertTrue(Handler.cancelled <= Handler.confirmed)
                        endpoint = result["endpoints"]["POST /api/bookings/{id}/confirm"]
                        self.assertGreater(endpoint["error_codes"]["HOLD_EXPIRED"], 0)
                    self.assertGreater(result["requests"], 0)
                    self.assertEqual(result["pending"], 0)
                    self.assertEqual(result["unexpected_errors"] == 0, status == 200 and workload == "read")
        finally:
            server.shutdown()
            server.server_close()


if __name__ == "__main__":
    unittest.main()
