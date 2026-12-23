import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/analysis"))

from evaluate_s8 import diagnostics
from export_metrics import collect, freshness, resource_window
from rescore_spike import confirm_three


class EvidenceTests(unittest.TestCase):
    def test_resource_boundaries_and_missing_samples(self):
        samples = [dict(epoch=n, processes=[dict(family="java", cpu_one_core_pct=n, rss=1048576)])
                   for n in (0, 599, 600)]
        samples[1].update(blocked_sessions=1, db_activity=[
            ["idle", "Client", "ClientRead", 10], ["active", "IO", "WALSync", 2]])
        first = resource_window(samples, 0)
        self.assertEqual(first["java_samples"], 2)
        self.assertEqual(first["rss_mib"], 1)
        self.assertEqual(first["active_waiting_mean"], 2)
        self.assertEqual(first["blocked_max"], 1)
        self.assertIsNone(resource_window(samples, 600)["blocked_max"])
        self.assertIsNone(resource_window(samples, 1200)["cpu_one_core_pct"])

    def test_mixed_retains_invalid_pairs_and_checks_receipt(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "evidence.zip"
            with ZipFile(path, "w") as z:
                pair = dict(round=1, profile="mixed", comparable=True, schedule_match=False)
                z.writestr("S3/comparison.json", json.dumps(dict(pairs=[pair])))
                for phase in ("phase1", "phase2"):
                    data = dict(fresh=False, stale=1, probe_errors={"timeout": 2},
                                oracle=dict(passed=True), first_fresh_response={
                                    "pair": dict(count=0), "detail": dict(count=1, p95_ms=7)})
                    z.writestr(f"S3/round-1/mixed/{phase}/summary.json", json.dumps(data))
            receipt = dict(job="mixed", nonce="run", sha256=hashlib.sha256(path.read_bytes()).hexdigest())
            path.with_name("receipt.json").write_text(json.dumps(receipt))
            rows = collect(path, "mixed", freshness)["s3-freshness"]
            self.assertEqual(len(rows), 2)
            self.assertFalse(rows[0]["comparable"])
            self.assertEqual(rows[1]["probe_errors"], 2)
            self.assertIsNone(rows[0]["pair_p95_ms"])
            path.write_bytes(b"changed")
            with self.assertRaises(ValueError):
                collect(path, "mixed", freshness)

    def test_s8_counters_are_not_imputed_or_double_counted(self):
        self.assertIsNone(diagnostics({})["jvm_http_db_timeouts"])
        row = diagnostics(dict(jvm_metrics={
            'http_db_connection_timeouts_total{phase="business"}': 1,
            'http_db_connection_timeouts_total{phase="authentication"}': 2,
            'hikaricp_connections_timeout_total{pool="HikariPool-1"}': 3,
            "trip_read_queue_timeouts_total": 0}))
        self.assertEqual(row["jvm_http_db_timeouts"], 3)
        self.assertEqual(row["jvm_read_queue_timeouts"], 0)

    def test_confirmations_require_distinct_repeats_and_same_harness(self):
        with self.assertRaises(ValueError):
            confirm_three([])
        with tempfile.TemporaryDirectory() as folder:
            paths = [Path(folder) / f"{i}.zip" for i in range(3)]
            for index, path in enumerate(paths):
                with ZipFile(path, "w") as z:
                    for key in ("anchor", "config", "harness-identity"):
                        z.writestr(key + ".json", json.dumps(key == "harness-identity" and index == 2))
            with patch("rescore_spike.rescore", return_value=dict(run="same", sha256="same")):
                with self.assertRaisesRegex(ValueError, "Duplicate"):
                    confirm_three([paths[0]] * 3)
                with self.assertRaisesRegex(ValueError, "Different"):
                    confirm_three(paths)
