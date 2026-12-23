"""Protocol checks for the independent Phase 2 S8 runner."""
import json
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "runner"))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools/diagnostics"))

from bbtest.common import save
from bbtest.scalability import build, early_status, plan, read_metrics
from bbtest.scalability_score import evaluate, READS
from run_read_mix import valid_history


class EvaluationTest(unittest.TestCase):
    load = dict(slo_read_p95_ms=300, slo_write_p95_ms=500, max_unexpected_error_ratio=0.001)
    spec = dict(vu=None, holds_s=20, history=100000)

    def open_trial(self, errors):
        metrics = {k: dict(n=rate * 120 - errors.get(k, 0), p95=300, p99=955)
                   for k, rate in dict(READS, hold=20).items()}
        metrics["hold"]["p95"] = 500
        metrics["lag"] = dict(n=26400)
        successful = 24000 - sum(errors.values()) + errors.get("hold", 0)
        steady = dict(metrics=metrics, seconds=120, generator_valid=True, latency_pass=True,
                      errors={k + " ValueError HTTP 503": v for k, v in errors.items()},
                      correctness_failures=0, offered_reads=24000, started_reads=24000,
                      successful_reads=successful, successful_reads_per_second=successful / 120,
                      offered_holds=2400, started_holds=2400, successful_holds=metrics["hold"]["n"],
                      successful_holds_per_second=metrics["hold"]["n"] / 120)
        cold = dict(seconds=30, offered_reads=6000, started_reads=6000, offered_holds=600,
                    started_holds=600, errors={"detail ValueError HTTP 503": 36}, correctness_failures=0)
        return dict(status="SLO_BREACH" if errors else "PASS", reconciled=True, cold=cold, steady=steady)

    def test_four_read_errors_are_visible_without_losing_offered_load_or_rewriting_strict_result(self):
        trial = self.open_trial(dict(date=1, detail=1, origin=1, destination=1))
        score = evaluate(self.spec, trial, self.load)
        self.assertEqual(score["strict_status"], "SLO_BREACH")
        self.assertEqual(score["status"], "PASS")
        self.assertEqual(score["max_error_ratio"], 1 / 2400)
        self.assertEqual(score["p99_ms"]["detail"], 955)
        self.assertEqual(score["successful_reads_per_second"], 23996 / 120)
        self.assertEqual(trial["status"], "SLO_BREACH")

    def test_global_average_cannot_hide_hot_operation_or_latency_breach(self):
        for name in ("origin", "hold"):
            self.assertEqual(evaluate(self.spec, self.open_trial({name: 3}), self.load)["status"], "SLO_BREACH")
        trial = self.open_trial({})
        trial["steady"]["metrics"]["hold"]["p95"] = 501
        self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "SLO_BREACH")

    def test_missing_load_invalid_generator_and_unaccounted_requests_never_pass(self):
        for field, value in (("started_reads", 23999), ("offered_holds", 2399),
                             ("generator_valid", False), ("successful_holds", 2399)):
            trial = self.open_trial({})
            trial["steady"][field] = value
            self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "INCOMPLETE")
        trial = self.open_trial({})
        trial["steady"]["metrics"]["origin"]["n"] -= 1
        self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "INCOMPLETE")

    def test_corrupt_data_even_during_startup_always_fails(self):
        for phase in ("cold", "steady"):
            trial = self.open_trial({})
            trial[phase]["correctness_failures"] = 1
            self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "CORRECTNESS_FAILURE")
        trial = self.open_trial({})
        trial["cold"]["errors"] = {"hold ValueError HTTP 200": 1}
        self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "CORRECTNESS_FAILURE")
        trial = self.open_trial({})
        trial["reconciled"] = False
        self.assertEqual(evaluate(self.spec, trial, self.load)["status"], "CORRECTNESS_FAILURE")

    def test_user_error_limit_is_inclusive_and_per_endpoint(self):
        spec = dict(vu=50)
        stats = dict(assertions=0, all_phase_assertions=0, complete=True, pending=0,
                     generator_limited=False, requests=11000, started=11000, successful_rps=90,
                     unexpected_errors=1, read_p95_ms=20, write_p95_ms=25,
                     endpoints={"GET /trips": dict(requests=10000, errors=0, p95_ms=20, p99_ms=30),
                                "POST /bookings": dict(requests=1000, errors=1, p95_ms=25, p99_ms=32)})
        trial = dict(stats=stats, oracle=dict(status="PASS"), measured_seconds=120,
                     schedule=dict(target_vu=50), status="PASS")
        self.assertEqual(evaluate(spec, trial, self.load)["status"], "PASS")
        stats["endpoints"]["POST /bookings"]["errors"] = stats["unexpected_errors"] = 2
        self.assertEqual(evaluate(spec, trial, self.load)["status"], "SLO_BREACH")
        stats["target_not_maintained"] = True
        self.assertEqual(evaluate(spec, trial, self.load)["status"], "INCOMPLETE")

    def test_incomplete_evidence_never_becomes_a_pass(self):
        for status in ("OVERLOAD", "CORRECTNESS_FAILURE", "GENERATOR_LIMITED", "INCOMPLETE"):
            self.assertEqual(evaluate(self.spec, {"status": status}, self.load)["status"], status)


class ScalabilityTest(unittest.TestCase):
    def test_diagnostics_only_keep_read_and_connection_aggregates(self):
        values = read_metrics("""trip_read_queue_timeouts_total 2
trip_read_query_seconds_count{kind="later"} 123
hikaricp_connections_timeout_total{pool="HikariPool-1"} 1
http_db_connection_timeouts_total{phase="authentication"} 3
http_db_connection_timeouts_total{phase="business"} 0
http_server_requests_seconds_count{uri="/anything"} 200
""")
        self.assertEqual(sorted(values.values()), [0, 1, 2, 3, 123])
        self.assertEqual(read_metrics(""), {})

    def test_early_errors_exclude_measured_requests_and_missing_workers_are_unknown(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            fixed = {"cold": {"errors": {"all ValueError HTTP 503": 4, "detail ValueError HTTP 500": 2}}}
            self.assertEqual(early_status(root, fixed, 503), 4)
            self.assertEqual(early_status(root, fixed, 500), 2)
            user = {"directory": "test", "workers": 2}
            for i in range(2):
                self.assertIsNone(early_status(root, user, 503))
                save(root / "stages/test" / f"worker-{i}.json", {"phases": {
                    p: {"status_codes": {"503": n, "500": n + 1}} for p, n in (("ramp", 1), ("warmup", 2), ("measure", 5))}})
            self.assertEqual(early_status(root, user, 503), 6)
            self.assertEqual(early_status(root, user, 500), 10)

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

    def test_transaction20_is_scoped_and_uses_sample_sd(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            with self.assertRaises(ValueError):
                list(plan(transaction20="false"))
            specs = list(plan(transaction20=True))
            self.assertEqual(specs, [s for s in plan() if s["holds_s"] == 20])
            rows = [dict(**spec, metrics=dict(pair=4, history=7, hold=spec["round"]),
                         throughput=20, errors=0, status="PASS") for spec in specs]
            save(root / "config.json", {"runtime": {"s8_transaction20": True}})
            save(root / "cleanup.json", {"status": "PASS"})
            save(root / "scalability.json", rows)
            result = build(root)
            self.assertEqual(result["overall_status"], "TRANSACTION20_PASS")
            scope = result["scenarios"]["S8"]
            self.assertEqual(scope["status"], "PARTIAL_SCOPE")
            self.assertEqual(list(scope["series"]), ["Transaction"])
            group = scope["series"]["Transaction"][20]
            self.assertEqual(group["mean_p95_ms"]["hold"], 2)
            self.assertEqual(group["sd_p95_ms"]["hold"], 1)
            rows[0]["status"] = "INCOMPLETE"
            save(root / "scalability.json", rows)
            failed = build(root)
            self.assertFalse(failed["scenarios"]["S8"]["series"]["Transaction"][20]["mean_p95_ms"])
            self.assertEqual(failed["overall_status"], "FAIL_OR_INCOMPLETE")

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

    def test_shared_reference_only_counted_once_and_strict_status_kept(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            rows = []
            for i, spec in enumerate(plan()):
                strict = "SLO_BREACH" if i == 4 else "PASS"
                score = dict(status="PASS", valid=True, correct=True, strict_status=strict,
                             max_error_ratio=1/2400 if i == 4 else 0, p99_ms={"origin": 955})
                rows.append(dict(**spec, metrics=dict(read=8, write=9, pair=4, history=7, hold=13),
                                 throughput=10, errors=int(i == 4), status="PASS", evaluation=score,
                                 early_500=0, early_503=36 if i == 4 else 0))
            save(root / "cleanup.json", {"status": "PASS"})
            save(root / "scalability.json", rows)
            summary = build(root)
            self.assertEqual(summary["overall_status"], "SCALABILITY_PASS")
            self.assertEqual(summary["counts"], dict(trials=24, passed=24, strict_passed=23,
                                                     measured_errors=1, early_500=0, early_503=36))
            series = summary["scenarios"]["S8"]["series"]
            self.assertEqual(series["Transaction"][10]["strict_passed"], 2)
            self.assertEqual(series["Data"][100000]["max_p99_ms"], 955)
            self.assertIn("0.0417%", (root / "REPORT.md").read_text(encoding="utf-8"))

    def test_notebook_and_cli_select_s8(self):
        nb = json.loads((ROOT / "notebook/busbooking-architecture-acceptance.ipynb").read_bytes())
        cells = ["".join(c["source"]) for c in nb["cells"] if c["cell_type"] == "code"]
        for cell in cells:
            compile(cell, "notebook", "exec")
        self.assertIn("scalability", cells[0])
        self.assertTrue(any("scalability" in c and "command.append" in c for c in cells))
