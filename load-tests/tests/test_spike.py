"""S7 replay invariants, independent of the live backend."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from bbtest.common import digest
from bbtest.configuration import select
from bbtest.report import complete_spike
from bbtest.spike import RequestLog, analyze, retiring, recovery_time, recovery_gate
from run_spike import check_anchor


class SpikeTest(unittest.TestCase):
    def test_recovery_requires_five_complete_consecutive_seconds(self):
        load = select(ROOT / "config", "acceptance")["load"]
        good = dict(read_p95_ms=300, write_p95_ms=500, counts={"started": 100})
        for bad in [dict(good, read_p95_ms=301), dict(good, write_p95_ms=None),
                    dict(good, counts={"started": 100, "errors": 1})]:
            self.assertIsNone(recovery_time([good]*4 + [bad] + [good]*4, load))
            self.assertEqual(recovery_time([bad]*25 + [good]*5, load), 30)
        steady = dict(good, endpoint_p95_ms={"GET /api/trips": 300})
        a = dict(valid=True, steady_seconds=110, time_to_recovery_s=30, windows={"steady": steady})
        self.assertTrue(recovery_gate(a, load))
        self.assertFalse(recovery_gate(dict(a, time_to_recovery_s=31), load))
        steady["endpoint_p95_ms"]["GET /api/trips"] = 301
        self.assertFalse(recovery_gate(a, load))
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.steps = [{"at": 0, "vu": 52}, {"at": 60, "vu": 528}, {"at": 120, "vu": 52}]
        self.schedule = dict(measure_start=0, measure_end=240, sequence=self.steps)

    def test_retirement_never_stops_base_users(self):
        for worker in (0, 1):
            for second, expected in ((119, 264), (120, 239), (121, 214), (129, 26), (239, 26)):
                self.assertEqual(sum(not retiring(rank, second, self.steps, worker, 2, 50)
                                     for rank in range(1, 265)), expected)

    def test_full_recovery_keeps_ramp_and_counts_starts_once(self):
        for worker in (0, 1):
            log = RequestLog(self.root, worker)
            for t, ms in ((119.9, 900), (120, 674), (130.5, 380), (131, 15)):
                key = log.start(t, "read", "GET /api/trips")
                log.finish(key, "completed", ms, 200)
                log.cancel_if_open(key)
            log.close()
            (self.root / f"worker-{worker}-history.jsonl").write_text(
                json.dumps(dict(epoch=130 + worker, user_count=26)))
        stats = dict(started=8, requests=8, read_histogram_ms={"900": 2, "674": 2, "380": 2, "15": 2},
                     write_histogram_ms={})
        result = analyze(self.root, 2, self.schedule, stats)
        self.assertTrue(result["valid"])
        self.assertEqual(result["steady_start_s"], 131)
        windows = result["windows"]
        self.assertEqual(windows["ramp_down"]["counts"]["started"], 4)
        self.assertEqual(windows["full_recovery"]["read_p95_ms"], 674)
        self.assertEqual(windows["steady"]["read_p95_ms"], 15)
        self.assertEqual(len(json.loads((self.root / "per-second.json").read_text())), 240)

    def test_unfinished_and_cancelled_requests_block_pass(self):
        log = RequestLog(self.root, 0)
        log.start(4, "read", "GET /api/trips")
        log.cancel_if_open(log.start(5, "read", "GET /api/trips"))
        log.finish(log.start(6, "write", "POST /api/bookings"), "timeout", 15000, 0)
        log.close()
        (self.root / "worker-0-history.jsonl").write_text(json.dumps(dict(epoch=131, user_count=52)))
        result = analyze(self.root, 1, self.schedule, dict(started=3, requests=1, read_histogram_ms={},
                                                       write_histogram_ms={"15000": 1}))
        self.assertEqual(result["counts"], dict(started=3, completed=0, pending=1, timeout=1, cancelled=1))
        self.assertFalse(result["valid"])
        self.assertFalse(complete_spike(dict(accounting=result), {}))

    def test_anchor_requires_same_slo_and_jar(self):
        cfg = select(ROOT / "config", "acceptance")
        jar = self.root / "test.jar"
        jar.write_bytes(b"test")
        anchor = dict(config=cfg, jar_sha256=digest(jar), search=dict(
            low_observed=264, stable=True, confirmed=True, calibration={"workers": 2}))
        self.assertEqual(check_anchor(cfg, anchor, jar), (264, 2))
        changed = select(ROOT / "config", "acceptance", {"load": {"slo_read_p95_ms": 301}})
        with self.assertRaises(ValueError):
            check_anchor(changed, anchor, jar)
        jar.write_bytes(b"changed")
        with self.assertRaises(ValueError):
            check_anchor(cfg, anchor, jar)
