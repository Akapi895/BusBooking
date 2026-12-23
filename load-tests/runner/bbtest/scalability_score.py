"""S8 evaluation shared by the live runner and read-only archive replay."""
from collections import Counter

# Per second, excluding the independently scheduled holds.
READS = dict(pair=20, origin=20, destination=20, date=20, all=20, deep=20,
             detail=40, locations=30, history=10)


def open_samples(window, holds_s, seconds):
    """Count terminal errors against their scheduled operation, not successful samples."""
    scheduled = dict(READS, hold=holds_s)
    failures = Counter()
    for message, count in window["errors"].items():
        failures[message.split(" ", 1)[0]] += count
    metrics = window["metrics"]
    valid = (window["seconds"] == seconds and window["generator_valid"]
             and metrics["lag"]["n"] == (sum(READS.values()) + holds_s) * seconds
             and not window.get("dispatch_aborted") and failures.keys() <= scheduled.keys())
    for group, rate in (("reads", sum(READS.values())), ("holds", holds_s)):
        successful = sum(metrics.get(name, {}).get("n", 0) for name in scheduled
                         if (name == "hold") == (group == "holds"))
        valid &= (window["offered_" + group] == window["started_" + group] == rate * seconds
                  and window["successful_" + group] == successful)
    samples = {}
    for name, rate in scheduled.items():
        metric = metrics.get(name, {})
        total = rate * seconds
        valid &= metric.get("n", 0) + failures[name] == total
        samples[name] = (failures[name], total, metric.get("p95"), name == "hold")
    return valid, samples


def evaluate(spec, result, load):
    """Keep data correctness, measurement validity, service objectives and strict checks separate."""
    original = result.get("strict_status", result["status"])
    if original not in ("PASS", "SLO_BREACH"):
        # A stopped or invalid trial may have no usable histogram or schedule.
        return dict(status=original, strict_status=original, valid=False,
                    correct=False if original == "CORRECTNESS_FAILURE" else None,
                    latency_pass=None, error_rate_pass=None, max_error_ratio=None, p99_ms={})
    if spec["vu"]:
        stats = result["stats"]
        oracle = result.get("oracle", {}).get("status")
        correct = oracle == "PASS" and not (stats["assertions"] or stats["all_phase_assertions"])
        if oracle not in ("PASS", "FAIL"):
            correct = None
        valid = (oracle == "PASS" and not stats.get("backend_exited") and not stats.get("fixture_exhausted")
                  and result["measured_seconds"] == 120
                  and result["schedule"]["target_vu"] == spec["vu"]
                  and stats["complete"] and not stats["generator_limited"]
                  and not stats.get("target_not_maintained") and not stats["pending"]
                  and stats["requests"] == stats["started"] > 0)
        samples = {name: (m["errors"], m["requests"], m["p95_ms"], not name.startswith("GET "))
                   for name, m in stats["endpoints"].items()}
        valid &= (sum(s[1] for s in samples.values()) == stats["requests"]
                  and sum(s[0] for s in samples.values()) == stats["unexpected_errors"])
        # Retain the existing aggregate read/write and dispatch checks as well.
        latency = all(stats[f"{family}_p95_ms"] is not None
                      and stats[f"{family}_p95_ms"] <= load[f"slo_{family}_p95_ms"]
                      for family in ("read", "write"))
        p99 = {name: m["p99_ms"] for name, m in stats["endpoints"].items()}
        rates = {"successful_rps": stats["successful_rps"]}
    else:
        cold, steady = result["cold"], result["steady"]
        correct = result["reconciled"] and not (cold["correctness_failures"] or steady["correctness_failures"])
        # An unexpected success status (e.g. 200 instead of 201) violates the contract.
        if any(" ValueError HTTP 2" in error for window in (cold, steady) for error in window["errors"]):
            correct = False
        complete, samples = open_samples(steady, spec["holds_s"], 120)
        valid = complete and "abort" not in result
        # The first 30 s do not contribute to the steady SLO. The planned traffic must still be sent.
        valid &= (cold["seconds"] == 30 and cold["started_reads"] == cold["offered_reads"] == sum(READS.values()) * 30
                  and cold["started_holds"] == cold["offered_holds"] == spec["holds_s"] * 30)
        latency = steady["latency_pass"]
        p99 = {name: m["p99"] for name, m in steady["metrics"].items() if name != "lag"}
        rates = {key: steady[key] for key in ("successful_reads_per_second", "successful_holds_per_second")}

    ratios = {}
    for name, (errors, total, p95, write) in samples.items():
        if not 0 <= errors <= total or total == 0:
            valid = False
            continue
        ratios[name] = errors / total
        limit = load["slo_write_p95_ms" if write else "slo_read_p95_ms"]
        latency &= p95 is not None and p95 <= limit
    peak = max(ratios.values(), default=None)
    error_pass = peak is not None and peak <= load["max_unexpected_error_ratio"]
    if correct is None:
        status = "INCOMPLETE"
    elif not correct:
        status = "CORRECTNESS_FAILURE"
    elif not valid:
        status = "INCOMPLETE"
    elif spec["vu"] and original == "SLO_BREACH":
        status = original
    else:
        status = "PASS" if latency and error_pass else "SLO_BREACH"
    return dict(status=status, strict_status=original, valid=valid, correct=correct,
                latency_pass=latency if valid else None, error_rate_pass=error_pass if valid else None,
                max_error_ratio=peak, error_ratios=ratios, p99_ms=p99, **rates)
