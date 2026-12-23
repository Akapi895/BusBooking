"""S7 request accounting and recovery diagnostics. Never redefine the SLO window."""
import csv
import json
import math
from collections import Counter

from .common import histogram_percentile, save


def retiring(rank, elapsed, sequence, index, workers, rate):
    # Each worker keeps its first baseline users. Finish the current HTTP call
    # before retiring the highest ranks, in one-second batches like Locust.
    last = sequence[-1]
    if elapsed < last["at"]:
        return False

    def share(vu):
        return vu // workers + (index < vu % workers)

    batches = math.floor(elapsed - last["at"]) + 1
    return rank > max(share(last["vu"]), share(sequence[-2]["vu"]) - batches * max(1, rate / workers))


class RequestLog:
    def __init__(self, directory, index):
        self.file = (directory / f"requests-{index}.csv").open("w", encoding="utf-8", newline="")
        self.row = csv.writer(self.file).writerow
        self.index = index
        self.serial = 0
        self.active = set()

    def start(self, elapsed, family, name):
        self.serial += 1
        key = f"{self.index}-{self.serial}"
        self.active.add(key)
        self.row((key, "started", elapsed, family, name))
        return key

    def finish(self, key, outcome, ms, code):
        self.active.remove(key)
        self.row((key, outcome, ms, code))

    def cancel_if_open(self, key):
        if key in self.active:
            self.finish(key, "cancelled", "", "")

    def close(self):
        self.file.close()


RECOVERY_LIMIT = 30
CONSECUTIVE = 5


def recovery_time(seconds, load):
    """Elapsed seconds including the last qualifying second. Empty bins break the streak."""
    streak = 0
    for elapsed, row in enumerate(seconds, 1):
        ok = all(row.get(f + "_p95_ms") is not None and row[f + "_p95_ms"] <= load["slo_" + f + "_p95_ms"]
                 for f in ("read", "write"))
        counts = row["counts"]
        ok &= counts.get("errors", 0) <= counts.get("started", 0) * load["max_unexpected_error_ratio"]
        streak = streak + 1 if ok else 0
        if streak == CONSECUTIVE:
            return elapsed
    return None


def recovery_gate(accounting, load):
    elapsed = accounting.get("time_to_recovery_s")
    steady = accounting.get("windows", {}).get("steady", {})
    if not accounting.get("valid") or elapsed is None or not CONSECUTIVE <= elapsed <= RECOVERY_LIMIT:
        return False
    if accounting.get("steady_seconds", 0) < CONSECUTIVE:
        return False
    counts = steady["counts"]
    if counts.get("errors", 0) > counts["started"] * load["max_unexpected_error_ratio"]:
        return False
    for family in ("read", "write"):
        p95 = steady.get(family + "_p95_ms")
        if p95 is None or p95 > load["slo_" + family + "_p95_ms"]:
            return False
    return all(ms <= load["slo_read_p95_ms" if name.startswith("GET ") else "slo_write_p95_ms"]
               for name, ms in steady["endpoint_p95_ms"].items())


def analyze(directory, workers, schedule, stats, load=None):
    """Group completed results by dispatch second. Preserve unanswered starts."""
    steps = schedule["sequence"]
    down = steps[-1]["at"]
    end = round(schedule["measure_end"] - schedule["measure_start"])
    baseline = steps[-1]["vu"]
    arrivals = []
    for i in range(workers):
        history = directory / f"worker-{i}-history.jsonl"
        if not history.exists():
            continue
        target = baseline // workers + (i < baseline % workers)
        with history.open(encoding="utf-8") as stream:
            for line in stream:
                sample = json.loads(line)
                elapsed = sample["epoch"] - schedule["measure_start"]
                if down <= elapsed < end and sample["user_count"] == target:
                    arrivals.append(elapsed)
                    break
    steady = max(arrivals) if len(arrivals) == workers else end
    endpoints = {}

    def bucket():
        return {"read": Counter(), "write": Counter(), "counts": Counter()}

    seconds = [bucket() for _ in range(end)]
    windows = {k: bucket() for k in ("full_recovery", "ramp_down", "steady")}
    totals = Counter(started=0, completed=0, timeout=0, cancelled=0, pending=0)
    valid = steady < end
    for i in range(workers):
        path = directory / f"requests-{i}.csv"
        if not path.exists():
            valid = False
            continue
        active = {}
        serial = 0
        with path.open(encoding="utf-8", newline="") as stream:
            for key, kind, *fields in csv.reader(stream):
                if kind == "started":
                    serial += 1
                    t, family, name = fields
                    t = float(t)
                    valid &= key == f"{i}-{serial}" and 0 <= t < end
                    targets = [seconds[min(end-1, int(t))]]
                    if t >= down:
                        targets.extend([windows["full_recovery"], windows["ramp_down" if t < steady else "steady"]])
                    active[key] = (targets, family, name)
                elif key in active and kind in ("completed", "timeout", "cancelled"):
                    targets, family, name = active.pop(key)
                    if kind != "cancelled":
                        for group in targets:
                            group[family][fields[0]] += 1
                            if kind == "timeout" or fields[1] not in ("200", "201"):
                                group["counts"]["errors"] += 1
                        if targets[-1] is windows["steady"]:
                            endpoints.setdefault(name, Counter())[fields[0]] += 1
                else:
                    valid = False
                    continue
                totals[kind] += 1
                for group in targets:
                    group["counts"][kind] += 1
        totals["pending"] += len(active)
        for targets, _, _ in active.values():
            for group in targets:
                group["counts"]["pending"] += 1
    valid &= (totals["started"] == stats["started"] and totals["completed"] + totals["timeout"] == stats["requests"]
              and not totals["cancelled"] and not totals["pending"])
    for family in ("read", "write"):
        hist = sum((item[family] for item in seconds), Counter())
        valid &= hist == Counter(stats[family + "_histogram_ms"])
    for group in [*seconds, *windows.values()]:
        for family in ("read", "write"):
            group[family + "_p95_ms"] = histogram_percentile(group[family], .95)
    save(directory / "per-second.json", seconds)
    result = {"valid": valid, "counts": totals, "steady_start_s": steady if steady < end else None,
              "recovery_start_s": down, "windows": windows}
    windows["steady"]["endpoint_p95_ms"] = {k: histogram_percentile(v, .95) for k, v in endpoints.items()}
    if load is not None:
        result.update(time_to_recovery_s=recovery_time(seconds[down:], load),
                      steady_seconds=end-steady, recovery_limit_s=RECOVERY_LIMIT, consecutive_s=CONSECUTIVE)
    save(directory / "recovery-analysis.json", result)
    return result
