"""Adaptive execution, isolated snapshots, phase-aware statistics, bounded evidence."""
from collections import Counter
import json
import math
import os
from pathlib import Path
import secrets
import statistics
import subprocess
import sys
import time

from .adaptive import Search, classify, INVALID
from .spike import analyze
from .capacity import calibrate, starting_point
from .common import append, effective_cpus, histogram_percentile, save
from .telemetry import Collector, diagnostic


def spread(values):
    values = [v for v in values if v is not None]
    if not values:
        return None
    mean = statistics.fmean(values)
    return {"n": len(values), "mean": mean, "sd": statistics.stdev(values) if len(values) > 1 else None,
            "median": statistics.median(values), "min": min(values), "max": max(values),
            "rsd_pct": statistics.stdev(values) / mean * 100 if len(values) > 1 and mean else None}


def aggregate(workers, seconds, load, phase_name="measure"):
    result = {"requests": 0, "unexpected_errors": 0, "assertions": 0, "expected_rejections": 0, "missed_arrivals": 0,
              "completions_in_window": 0, "started": 0, "bytes": 0, "acknowledged": 0,
              "successful_in_window": 0, "rejected_in_window": 0,
              "complete": bool(workers) and all(w.get("complete") for w in workers),
              "fixture_exhausted": any(w.get("fixture_exhausted") for w in workers),
              "generator_limited": False, "status_codes": Counter(), "endpoints": {}}
    histograms = {"read": Counter(), "write": Counter()}
    for worker in workers:
        phase = worker.get("phases", {}).get(phase_name, {})
        for key in ("requests", "unexpected_errors", "assertions", "expected_rejections", "missed_arrivals", "completions_in_window", "started", "bytes", "successful_in_window", "rejected_in_window"):
            result[key] += phase.get(key, 0)
        result["all_phase_assertions"] = result.get("all_phase_assertions", 0) + sum(
            worker.get("phases", {}).get(key, {}).get("assertions", 0) for key in ("ramp", "warmup", "measure"))
        result["all_phase_errors"] = result.get("all_phase_errors", 0) + sum(
            worker.get("phases", {}).get(key, {}).get("unexpected_errors", 0)
            for key in ("ramp", "warmup", "measure"))
        result["acknowledged"] += worker.get("acknowledged", 0)
        result["status_codes"].update(phase.get("status_codes", {}))
        for family in histograms:
            histograms[family].update(phase.get(family, {}))
        for name, endpoint in phase.get("endpoints", {}).items():
            dest = result["endpoints"].setdefault(name, {"requests": 0, "errors": 0, "histogram_ms": Counter(),
                                                        "error_codes": Counter()})
            dest["error_codes"].update(endpoint.get("error_codes", {}))
            dest["requests"] += endpoint["requests"]
            dest["errors"] += endpoint["errors"]
            dest["histogram_ms"].update(endpoint["histogram_ms"])
        validity = worker.get("validity", {}).get(phase_name, {})
        samples = validity.get("samples", 0)
        fraction = load["generator_max_lag_fraction"]
        if not samples or validity.get("lag_bad", 0) / max(samples, 1) > fraction or validity.get("cpu_bad", 0) / max(samples, 1) > fraction:
            result["generator_limited"] = True
        if phase_name == "measure" and validity.get("vu_bad", 0) / max(samples, 1) > fraction:
            result["target_not_maintained"] = True
    for family, histogram in histograms.items():
        result[family + "_p95_ms"] = histogram_percentile(histogram, 0.95)
        result[family + "_p99_ms"] = histogram_percentile(histogram, 0.99)
        result[family + "_histogram_ms"] = histogram
    for endpoint in result["endpoints"].values():
        endpoint["p95_ms"] = histogram_percentile(endpoint["histogram_ms"], 0.95)
        endpoint["p99_ms"] = histogram_percentile(endpoint["histogram_ms"], 0.99)
    result["pending"] = result["started"] - result["requests"]
    result["completed_rps"] = result["completions_in_window"] / seconds
    result["successful_rps"] = result["successful_in_window"] / seconds
    result["expected_rejection_rps"] = result["rejected_in_window"] / seconds
    result["start_rps"] = result["started"] / seconds
    result["error_ratio"] = result["unexpected_errors"] / max(1, result["requests"])
    result["latency_scope"] = "requests starting in measure; includes drained completions/timeouts; right-censored requests remain pending"
    return result


class Runner:
    def __init__(self, rt, fixtures, scripts):
        self.rt, self.fx, self.scripts = rt, fixtures, Path(scripts)
        self.load = rt.config["load"]
        self.stages, self.searches = [], {}
        self.mixed_workers = None
        self.deadline = time.monotonic() + self.load["total_budget_seconds"]
        self.phase_deadline = None

    def remaining(self):
        return min(self.deadline, self.phase_deadline or self.deadline) - time.monotonic()

    def reconcile(self, directory, marker, acknowledged):
        idle = 0
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            with self.rt.connect() as conn:
                active = conn.execute("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() "
                    "AND application_name<>'acceptance_observer' AND state IN ('active','idle in transaction')").fetchone()[0]
            idle = idle + 1 if active == 0 else 0
            if idle >= 3:
                break
            time.sleep(0.2)
        if idle < 3:
            return {"status": "UNKNOWN", "reason": "Server transactions still active after drain"}
        oracle = self.fx.verify(marker, acknowledged)
        # The oracle checks acknowledged IDs/owners, not just aggregate counts.
        with self.rt.connect() as conn:
            conn.execute("CREATE TEMP TABLE acceptance_acks(id bigint PRIMARY KEY,user_id bigint,request_key text)")
            with conn.cursor().copy("COPY acceptance_acks(id,user_id,request_key) FROM STDIN") as copy:
                for path in directory.glob("bookings-*.csv"):
                    with open(path, encoding="utf-8") as stream:
                        for line in stream:
                            booking_id, uid, _phase, key = line.strip().split(",")
                            copy.write_row((int(booking_id), int(uid), key))
            oracle["acknowledgements_missing_or_wrong_owner"] = conn.execute(
                "SELECT count(*) FROM acceptance_acks a LEFT JOIN bookings b ON b.id=a.id "
                "WHERE b.id IS NULL OR b.user_id<>a.user_id OR b.passenger_name NOT LIKE %s", (marker + "%",)).fetchone()[0]
            oracle["idempotency_mismatches"] = conn.execute(
                "SELECT count(*) FROM acceptance_acks a LEFT JOIN booking_idempotency i "
                "ON i.user_id=a.user_id AND i.request_key=a.request_key "
                "WHERE i.booking_id IS DISTINCT FROM a.id").fetchone()[0]
            oracle["booking_states"] = dict(conn.execute(
                "SELECT b.status, count(*) FROM bookings b JOIN acceptance_acks a ON a.id=b.id GROUP BY b.status"))
            if oracle["acknowledgements_missing_or_wrong_owner"] or oracle["idempotency_mismatches"]:
                oracle["status"] = "FAIL"
            oracle["journal_acknowledgements"] = conn.execute("SELECT count(*) FROM acceptance_acks").fetchone()[0]
            if oracle["status"] != "FAIL" and (oracle["journal_acknowledgements"] != acknowledged
                                               or oracle["committed"] != acknowledged):
                oracle["status"] = "UNKNOWN"
                oracle["reason"] = "Committed bookings, acknowledgements and journal do not match"
        return oracle

    def stage(self, workload, vu, seconds=None, label="discovery", profiled=False, sequence=None, worker_override=None, pacing=None):
        seconds = seconds or self.load["measure_seconds"]
        max_vu = max([vu] + [step["vu"] for step in sequence or []])
        if max_vu > len(self.fx.data["users"]):
            return {"workload": workload, "vu": vu, "label": label, "status": "FIXTURE_EXHAUSTED",
                    "reason": "Not enough distinct fixture accounts; increase fixture.users for a NEW experiment"}
        calibrated = self.mixed_workers if workload == "mixed" else None
        workers = min(vu, worker_override or calibrated or max(1, int(effective_cpus()["effective"] // 2)))
        warmup = self.load["warmup_seconds"]
        expected_wall = vu / self.load["spawn_rate"] + warmup + self.load["settle_seconds"] + seconds + self.load["drain_seconds"] + 90
        if self.remaining() < expected_wall:
            return {"workload": workload, "vu": vu, "label": label, "status": "BUDGET_EXHAUSTED"}
        directory = self.rt.root / "stages" / f"{len(self.stages):03d}-{workload}-{label}-u{vu}"
        directory.mkdir(parents=True)
        self.rt.restore()
        marker = "lt" + secrets.token_hex(6)
        processes, handles = [], []
        collector = Collector(self.rt, directory).start()
        start = time.monotonic()
        schedule = None
        reason = None
        profiling = None
        try:
            if profiled and label == "s8-diagnostic":
                # Attach before dispatch. Starting JFR at peak load can itself saturate the JVM.
                profiling = diagnostic(self.rt, directory / "diagnostic", 100, settings="default")
            for index in range(workers):
                target = vu // workers + (index < vu % workers)
                settings = {"fixture_path": str(self.rt.root / "fixture.json"), "load": self.load,
                    "directory": str(directory), "worker_index": index, "workers": workers, "vu": target,
                    "workload": workload, "seed": self.rt.config["seed"], "marker": marker, "pacing": pacing}
                path = directory / f"settings-{index}.json"
                save(path, settings)
                env = os.environ.copy()
                env.update(BB_SETTINGS=str(path), BB_JWT_SECRET=self.rt.secret, PYTHONUNBUFFERED="1")
                handle = open(directory / f"locust-{index}.log", "w", encoding="utf-8")
                handles.append(handle)
                processes.append(subprocess.Popen([sys.executable, "-m", "locust", "-f", str(self.scripts / "locust_workloads.py"),
                    "--headless", "--host", self.rt.url, "-u", str(target),
                    "-r", str(max(1, self.load["spawn_rate"] / workers)), "--only-summary",
                    "--stop-timeout", str(self.load["drain_seconds"])], env=env, stdout=handle, stderr=handle))
            ramp_deadline = time.monotonic() + vu / self.load["spawn_rate"] + 60
            while not all((directory / f"ready-{i}.json").exists() for i in range(workers)):
                if any(p.poll() is not None for p in processes) or time.monotonic() > ramp_deadline:
                    reason = "INCOMPLETE"
                    break
                time.sleep(1)
            if not reason:
                now = time.time()
                begin = now + warmup + self.load["settle_seconds"]
                schedule = {"measure_start": begin, "measure_end": begin + seconds,
                            "sequence": sequence, "target_vu": vu}
                save(directory / "schedule.json", schedule)
                bad_windows = 0
                previous = (0, 0)
                while any(p.poll() is None for p in processes):
                    if self.rt.app.poll() is not None:
                        reason = "OVERLOAD"
                        break
                    if time.monotonic() - start > expected_wall or self.remaining() <= 0:
                        reason = "INCOMPLETE"
                        break
                    if profiled and profiling is None and time.time() >= begin:
                        profiling = diagnostic(self.rt, directory / "diagnostic", min(60, int(seconds)))
                    snapshots = self.worker_files(directory, workers)
                    if any(s.get("fixture_exhausted") for s in snapshots):
                        reason = "FIXTURE_EXHAUSTED"
                        break
                    totals = (sum(s.get("phases", {}).get("measure", {}).get("requests", 0) for s in snapshots),
                              sum(s.get("phases", {}).get("measure", {}).get("unexpected_errors", 0) for s in snapshots))
                    if totals[0] - previous[0] >= 20:
                        ratio = (totals[1] - previous[1]) / (totals[0] - previous[0])
                        bad_windows = bad_windows + 1 if ratio >= self.load["abort_error_ratio"] else 0
                        previous = totals
                    if bad_windows >= self.load["abort_error_windows"] and not sequence:
                        reason = "OVERLOAD"
                        break
                    time.sleep(2)
        finally:
            # Let all workers stop dispatching and drain together before forced termination.
            if any(proc.poll() is None for proc in processes):
                (directory / "drain").touch()
                deadline = time.monotonic() + self.load["drain_seconds"] + 5
                while any(proc.poll() is None for proc in processes) and time.monotonic() < deadline:
                    time.sleep(0.1)
            for proc in processes:
                self.rt.stop(proc)
            for handle in handles:
                handle.close()
            collector.stop()
        snapshots = self.worker_files(directory, workers)
        stats = aggregate(snapshots, seconds, self.load)
        drained = len(snapshots) == workers and all(
            w.get("complete") and all(p["started"] == p["requests"] for p in w["phases"].values())
            for w in snapshots)
        stats["drained"] = drained
        measured_seconds = 0
        if schedule is not None and len(snapshots) == workers:
            finished_at = min(worker["epoch"] for worker in snapshots)
            measured_seconds = max(0, min(seconds, finished_at - schedule["measure_start"]))
        stats["complete"] = drained and measured_seconds >= seconds
        if sequence:
            # Shaped stages intentionally include ramp intervals; verify each segment below instead.
            stats.pop("target_not_maintained", None)
        if reason:
            stats["complete"] = False
        try:
            oracle = self.reconcile(directory, marker, stats["acknowledged"])
        except Exception as error:
            oracle = {"status": "UNKNOWN", "error": type(error).__name__}
        status = classify(stats, self.load, oracle)
        if reason == "OVERLOAD" and drained and not stats["generator_limited"] and oracle.get("status") == "PASS" and not stats.get("all_phase_assertions", 0):
            status = "OVERLOAD"  # Incomplete latency remains explicit; this is not an SLO pass.
        elif reason in INVALID and status != "CORRECTNESS_FAILURE":
            status = reason
        if oracle.get("status") == "UNKNOWN" and status in {"PASS", "SLO_BREACH", "OVERLOAD"}:
            status = "INCOMPLETE"
        segments = []
        for i, step in enumerate(sequence or []):
            duration = (sequence[i + 1]["at"] if i + 1 < len(sequence) else seconds) - step["at"]
            reached = []
            for worker in range(workers):
                target = step["vu"] // workers + (worker < step["vu"] % workers)
                found = False
                history = directory / f"worker-{worker}-history.jsonl"
                if history.exists() and schedule:
                    with open(history, encoding="utf-8") as stream:
                        for line in stream:
                            sample = json.loads(line)
                            elapsed = sample["epoch"] - schedule["measure_start"]
                            if step["at"] <= elapsed < step["at"] + duration and sample["user_count"] == target:
                                found = True
                reached.append(found)
            segment_stats = aggregate(snapshots, duration, self.load, f"segment-{i}")
            segment_stats["complete"] &= stats["complete"]
            segments.append({"at": step["at"], "vu": step["vu"], "seconds": duration,
                             "target_reached": all(reached),
                             "stats": segment_stats})
        if segments and not all(s["target_reached"] for s in segments) and status != "CORRECTNESS_FAILURE":
            status = "GENERATOR_LIMITED"
        if not stats["complete"]:
            # A planned-duration denominator on an aborted run would fabricate throughput.
            for key in ("completed_rps", "successful_rps", "expected_rejection_rps", "start_rps"):
                stats[key] = None
        scenario = {"spike": "S7", "soak": "S5", "scalability": "S8"}.get(label, "S6")
        if self.rt.config.get("profile") == "smoke" or workload == "open-write" or profiled:
            scenario = None
        result = {"scenario": scenario, "workload": workload, "vu": vu, "workers": workers, "label": label,
                  "warmup_seconds": warmup,
                  "status": status, "seconds": seconds, "measured_seconds": measured_seconds,
                  "wall_seconds": time.monotonic() - start,
                  "stats": stats, "oracle": oracle, "schedule": schedule, "directory": directory.name,
                  "stop_reason": reason, "profiled": profiled, "profiling": profiling,
                  "segments": segments,
                  "model": (f"open: one arrival every {pacing}s per VU, target {vu / pacing:.1f} req/s; late starts counted"
                            if pacing else "closed-loop fixed think time; not independently offered arrival rate")}
        if label == "spike" and schedule and sequence:
            result["accounting"] = analyze(directory, workers, schedule, stats, self.load)
            if not result["accounting"]["valid"] and status != "CORRECTNESS_FAILURE":
                result["status"] = status = "INCOMPLETE"
        save(directory / "result.json", result)
        self.stages.append(result)
        save(self.rt.root / "stages.json", self.stages)
        print(workload, label, "VU", vu, status, "RPS", stats["completed_rps"], flush=True)
        return result

    @staticmethod
    def worker_files(directory, workers):
        snapshots = []
        for i in range(workers):
            path = directory / f"worker-{i}.json"
            if path.exists():
                try:
                    snapshots.append(json.loads(path.read_text()))
                except (ValueError, OSError):
                    pass
        return snapshots

    def _discover(self, workload, policy, pilot):
        vu = policy.next
        while vu is not None and self.remaining() > 0:
            result = self.stage(workload, vu, label=policy.phase)
            if (not pilot and result["status"] == "GENERATOR_LIMITED"
                    and result.get("workers", 1) < int(effective_cpus()["effective"])):
                result = self.stage(workload, vu, label="generator-recheck",
                                    worker_override=int(effective_cpus()["effective"]))
            vu = policy.observe(vu, result["status"])
            if result["status"] in ("SLO_BREACH", "OVERLOAD"):
                self.recovery_probe(workload)
            if result["status"] == "CORRECTNESS_FAILURE":
                break
        if policy.stopped is None:
            policy.stopped = "BUDGET_EXHAUSTED"

    def _confirm(self, workload, policy):
        confirmations = []
        # Alternate order to expose drift instead of always running the failing level last.
        for repeat in range(self.load["confirm_repeats"]):
            if confirmations and confirmations[-1]["status"] in INVALID | {"CORRECTNESS_FAILURE"}:
                break
            for target in ((policy.low, policy.high) if repeat % 2 == 0 else (policy.high, policy.low)):
                if self.remaining() <= 0:
                    break
                result = self.stage(workload, target, self.load["confirm_seconds"], "confirm")
                stats = result.get("stats", {})
                confirmations.append({"vu": target, "status": result["status"], "repeat": repeat,
                                      "successful_rps": stats.get("successful_rps"),
                                      "read_p95_ms": stats.get("read_p95_ms"), "write_p95_ms": stats.get("write_p95_ms")})
                if result["status"] in INVALID or result["status"] == "CORRECTNESS_FAILURE":
                    break
        return confirmations

    def search(self, workload, hint=None):
        options = starting_point(self.rt.config, self.rt.root, hint if workload == "mixed" else None)
        pilot = None
        if workload == "mixed":
            target = min(self.rt.config["fixture"]["users"], options.get("previous_vu", 250))
            pilot = calibrate(self, target, effective_cpus())
            self.mixed_workers = pilot["workers"]
            if pilot["status"] in ("SLO_BREACH", "OVERLOAD") and options["source"] != "config":
                options = dict(starting_point(self.rt.config, self.rt.root), reason="pilot_below_prior_level")
        policy = Search(options["initial_vu"], options["growth"], self.load["relative_precision"],
                        self.load["overload_probes"], self.load["overload_factor"])
        started = time.monotonic()
        deadline = started + self.load["workload_budget_seconds"]
        discovery_left = self.load["discovery_budget_seconds"]
        if pilot and pilot["status"] not in ("PASS", "SLO_BREACH", "OVERLOAD"):
            policy.stopped, policy.next = pilot["status"], None
        previous_brackets = []
        repeats = self.load["confirm_repeats"]
        confirmed = False
        while True:
            before = time.monotonic()
            self.phase_deadline = min(deadline, before + discovery_left)
            self._discover(workload, policy, pilot)
            discovery_left -= time.monotonic() - before
            self.phase_deadline = deadline
            confirmations = []
            if policy.stopped != "BRACKETED":
                break
            confirmations = self._confirm(workload, policy)
            low = [c["status"] for c in confirmations if c["vu"] == policy.low]
            high = [c["status"] for c in confirmations if c["vu"] == policy.high]
            if policy.contradictions or low != ["PASS"] * repeats or len(high) != repeats:
                break
            confirmed = all(status in ("SLO_BREACH", "OVERLOAD") for status in high)
            if confirmed or previous_brackets or high != ["PASS"] * repeats:
                break
            # Only unanimous passes reopen the search. Never pool samples across brackets.
            previous_brackets.append({"low": policy.low, "high": policy.high, "confirmations": confirmations,
                                      "history_end": len(policy.history), "reason": "UPPER_PASSED"})
            policy.promote_upper()
        variability = {str(level): {metric: spread([c[metric] for c in confirmations if c["vu"] == level])
                                    for metric in ("successful_rps", "read_p95_ms", "write_p95_ms")}
                       for level in (policy.low, policy.high) if level is not None}
        throughput = (variability.get(str(policy.low)) or {}).get("successful_rps") or {}
        summary = {"start": options, "calibration": pilot, "low_observed": policy.low, "high_observed": policy.high, "confirmed": confirmed,
                   "variability": variability,
                   # Repeats beyond this relative spread are reported as unstable, not averaged into one number.
                   "stable": throughput.get("rsd_pct") is not None and throughput["rsd_pct"] <= self.load["max_rsd_pct"],
                   "stop_reason": policy.stopped, "history": policy.history, "confirmations": confirmations,
                   "previous_brackets": previous_brackets, "non_monotonic_observations": policy.contradictions,
                   "capacity_authority": "colocated environment only"}
        self.searches[workload] = summary
        save(self.rt.root / "searches.json", self.searches)
        self.phase_deadline = None
        if (policy.high and policy.stopped != "CORRECTNESS_FAILURE"
                and not any(c["status"] == "CORRECTNESS_FAILURE" for c in confirmations)
                and self.rt.config["runtime"]["enable_jfr_diagnostic"] and self.remaining() > 400):
            self.stage(workload, policy.high, 60, "diagnostic", profiled=True)
        return summary

    def open_model(self):
        """Fixed arrival rates around the confirmed closed-loop write throughput (k6 constant-arrival-rate style)."""
        search = self.searches.get("write", {})
        rates = [c["successful_rps"] for c in search.get("confirmations", [])
                 if c["vu"] == search.get("low_observed") and c["status"] == "PASS" and c["successful_rps"]]
        if not search.get("confirmed") or not rates:
            result = {"status": "UNKNOWN", "reason": "No repeat-confirmed write level to anchor the arrival rates"}
            save(self.rt.root / "open-model.json", result)
            return result
        base, pacing, levels = statistics.median(rates), self.load["open_pacing_seconds"], []
        for fraction in self.load["open_rate_fractions"]:
            vu = max(1, math.ceil(base * fraction * pacing))
            stage = self.stage("open-write", vu, self.load["confirm_seconds"], f"open-{fraction:g}", pacing=pacing)
            stats = stage.get("stats", {})
            levels.append({"fraction": fraction, "target_rps": vu / pacing, "status": stage["status"],
                           "offered_rps": stats.get("start_rps"), "successful_rps": stats.get("successful_rps"),
                           "write_p95_ms": stats.get("write_p95_ms"), "write_p99_ms": stats.get("write_p99_ms"),
                           "missed_arrivals": stats.get("missed_arrivals"), "error_ratio": stats.get("error_ratio")})
            if stage["status"] == "CORRECTNESS_FAILURE":
                break
        result = {"base_closed_successful_rps": base, "pacing_seconds": pacing, "levels": levels,
                  "scope": "Per-user pacing with a late-arrival budget. Compare started and successful rates with the target."}
        save(self.rt.root / "open-model.json", result)
        return result

    def recovery_probe(self, workload, scenario="S6"):
        """No restart/restore between overload and recovery observation."""
        import requests
        from .common import jwt
        start = time.monotonic()
        path = self.rt.root / "recovery.jsonl"
        samples = []
        healthy = 0
        collector = Collector(self.rt, self.rt.root / "recovery-metrics").start()
        try:
            while time.monotonic() - start < self.load["recovery_seconds"]:
                if self.rt.app.poll() is not None:
                    break
                before = time.monotonic()
                try:
                    token = jwt(self.fx.data["users"][0], self.rt.secret)
                    response = requests.get(self.rt.url + "/api/users/me", headers={"Authorization": "Bearer " + token}, timeout=(2, 3))
                    ms = (time.monotonic() - before) * 1000
                    ok = response.status_code == 200 and ms <= self.load["slo_read_p95_ms"]
                except requests.RequestException:
                    ms, ok = (time.monotonic() - before) * 1000, False
                samples.append({"elapsed": time.monotonic() - start, "ms": ms, "healthy": ok})
                healthy = healthy + 1 if ok else 0
                if healthy >= 5:
                    break
                time.sleep(1)
        finally:
            collector.stop()
        result = {"scenario": scenario, "workload": workload, "status": "PASS" if healthy >= 5 else "FAIL",
                  "elapsed": time.monotonic() - start, "samples": samples,
                  "scope": "five consecutive authenticated probes; no restart; not a full queue-drain proof"}
        append(path, result)
        return result

    def endurance(self):
        selected = self.rt.config.get("supplementary", ("S6", "S7", "S5"))
        if not {"S5", "S7"}.intersection(selected):
            return
        workload = "mixed"
        search = self.searches.get(workload, {})
        if not (search.get("confirmed") and search.get("stable")):
            save(self.rt.root / "endurance.json", {"status": "UNKNOWN", "reason": "No stable mixed capacity"})
            return
        low = search["low_observed"]
        evidence = {"workload": workload, "anchor_vu": low, "scope": "confirmed mixed lower bound"}
        if "S7" in selected:
            evidence.update(self.spike(low))
            save(self.rt.root / "endurance.json", evidence)
        if "S5" in selected and evidence.get("spike", {}).get("status") != "CORRECTNESS_FAILURE":
            evidence["soak"] = self.stage(workload, max(1, int(low * 0.65)), self.load["soak_seconds"], "soak")
            save(self.rt.root / "endurance.json", evidence)

    def spike(self, low):
        base = max(1, int(low * 0.2))
        down = 60 + self.load["spike_seconds"]
        spike = self.stage("mixed", base, down + self.load["recovery_seconds"], "spike", sequence=[
            {"at": 0, "vu": base}, {"at": 60, "vu": low * 2}, {"at": down, "vu": base}])
        return dict(spike=spike, recovery=self.recovery_probe("mixed", scenario="S7"))
