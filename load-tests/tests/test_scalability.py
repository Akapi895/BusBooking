"""Protocol checks for the independent Phase 2 S8 runner."""
import json
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

from bbtest.common import save
from bbtest.scalability import build, plan
from run_read_mix import valid_history


class ScalabilityTest(unittest.TestCase):
    def test_only_one_factor_changes_and_reference_is_shared(self):
        rows = list(plan())
        self.assertEqual(len(rows), 24)
        for n in (1, 2, 3):
            levels = [(r["vu"], r["holds_s"], r["history"]) for r in rows if r["round"] == n]
            expected = [(vu, None, 100000) for vu in (50, 100, 200)]
            expected += [(None, rate, 100000) for rate in (5, 10, 20)]
            expected += [(None, 10, size) for size in (1000000, 5000000)]
            self.assertEqual(levels, expected if n != 2 else expected[::-1])

    def test_history_checks_owner_total_status_and_distinct_bookings(self):
        response = SimpleNamespace(headers={"X-Total-Count": "100"})
        data = [dict(id=i, bookingCode=f"S8-17-{i}", status="CONFIRMED") for i in range(20)]
        self.assertTrue(valid_history(response, data, 17, 100))
        self.assertFalse(valid_history(response, data, 1, 100))
        self.assertFalse(valid_history(response, data, 17, 500))
        self.assertFalse(valid_history(response, data[:1]*20, 17, 100))
        data[-1]["status"] = "CANCELLED"
        self.assertFalse(valid_history(response, data, 17, 100))

    def test_summary_needs_all_valid_rounds_and_cleanup(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            rows = [dict(**spec, metrics=dict(read=8, write=9, pair=4, history=7, hold=13),
                         throughput=10, errors=0, status="PASS") for spec in plan()]
            save(root / "scalability.json", rows)
            self.assertEqual(build(root)["overall_status"], "FAIL_OR_INCOMPLETE")
            save(root / "cleanup.json", {"status": "PASS"})
            self.assertEqual(build(root)["overall_status"], "SCALABILITY_PASS")
            rows[4]["status"] = "GENERATOR_LIMITED"
            save(root / "scalability.json", rows)
            series = build(root)["scenarios"]["S8"]["series"]
            self.assertFalse(series["Transaction"][10]["median_p95_ms"])
            self.assertFalse(series["Data"][100000]["median_p95_ms"])
            self.assertEqual(series["User"][50]["median_p95_ms"]["read"], 8)
            save(root / "scalability.json", rows[:-1])
            self.assertEqual(build(root)["overall_status"], "FAIL_OR_INCOMPLETE")

    def test_notebook_and_cli_select_s8(self):
        nb = json.loads((ROOT / "notebook/busbooking-architecture-acceptance.ipynb").read_bytes())
        cells = ["".join(c["source"]) for c in nb["cells"] if c["cell_type"] == "code"]
        for cell in cells:
            compile(cell, "notebook", "exec")
        self.assertIn("scalability", cells[0])
        self.assertTrue(any("scalability" in c and "command.append" in c for c in cells))
