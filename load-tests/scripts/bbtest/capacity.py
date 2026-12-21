"""Choose a starting point only. No previous measurement counts toward S6."""
import json
import math
import zipfile

from .common import digest


def starting_point(config, root, evidence=None):
    load = config["load"]
    fallback = dict(initial_vu=load["initial_vu"], growth=load["growth"], source="config")
    if evidence is None:
        return fallback
    fallback["hint_sha256"] = digest(evidence)
    try:
        with zipfile.ZipFile(evidence) as bundle:
            def read(name):
                return json.loads(bundle.read(name + ".json"))

            previous = read("environment")
            current = json.loads((root / "environment.json").read_text(encoding="utf-8"))
            keys = ("jar_sha256", "cpu", "cpu_split", "jvm_args", "jdk_binary_sha256", "postgres", "packages")
            if (any(previous[k] != current[k] for k in keys)
                    or previous["cgroup"]["memory.max"] != current["cgroup"]["memory.max"]):
                return dict(fallback, reason="environment_changed")
            old = read("config")
            if (old["execution_mode"] != "acceptance" or read("cleanup")["status"] != "PASS"
                    or "fatal.json" in bundle.namelist()
                    or any(old[k] != config[k] for k in ("fixture", "seed", "load"))):
                return dict(fallback, reason="experiment_changed")
            search = read("searches")["mixed"]
            low = search["low_observed"]
            stages = read("stages")
            # Even an unconfirmed upper bound can supply a useful lower starting hint.
            clean = [s for s in stages if s["workload"] == "mixed" and s["label"] == "confirm"
                     and s["vu"] == low and s["status"] == "PASS" and s["oracle"]["status"] == "PASS"
                     and s["measured_seconds"] >= load["confirm_seconds"]]
            if (type(low) is not int or not 0 < low <= config["fixture"]["users"]
                    or len(clean) != load["confirm_repeats"] or not search["stable"]
                    or any(s["status"] == "CORRECTNESS_FAILURE" for s in stages)):
                return dict(fallback, reason="invalid_history")
            # Round 80% of a previously sustained level to the nearest ten VUs.
            initial = max(load["initial_vu"], round(low * 0.08) * 10)
            if initial >= low:
                return dict(fallback, reason="low_start")
            return dict(initial_vu=initial, growth=1.25, source="previous_lower_level",
                        previous_vu=low, hint_sha256=fallback["hint_sha256"])
    except (KeyError, ValueError, TypeError, zipfile.BadZipFile):
        return dict(fallback, reason="invalid_history")


def calibrate(runner, target, cpus):
    """Run fresh, unscored pilot stages. Never switch workers during measurement."""
    cap = max(1, math.floor(cpus["effective"]))
    workers = min(cap, 2, target)
    while True:
        pilot = runner.stage("mixed", target, 30, "calibration", worker_override=workers)
        status = pilot["status"]
        if status == "GENERATOR_LIMITED" and workers < min(target, cap) and pilot.get("oracle", {}).get("status") == "PASS":
            workers = min(target, cap, workers * 2)
            continue
        if status in {"SLO_BREACH", "OVERLOAD"}:
            runner.recovery_probe("mixed")
        if status in {"PASS", "SLO_BREACH", "OVERLOAD"} and pilot.get("oracle", {}).get("status") != "PASS":
            status = "INCOMPLETE"
        return dict(workers=workers, vu=target, status=status, cpus=cpus)
