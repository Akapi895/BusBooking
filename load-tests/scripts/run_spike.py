"""Replay S7 only, with a previously confirmed S6 anchor on the same JAR."""
import argparse
import json
from pathlib import Path

from bbtest.common import digest, save
from bbtest.configuration import select
from bbtest.fixtures import Fixtures
from bbtest.report import archive, complete_spike
from bbtest.runner import Runner
from bbtest.runtime import Runtime


def check_anchor(config, anchor, jar):
    search = anchor["search"]
    if (not search["confirmed"] or not search["stable"] or anchor["jar_sha256"] != digest(jar)
            or any(anchor["config"][key] != config[key] for key in ("fixture", "seed", "load", "runtime"))):
        raise ValueError("Requires a confirmed, stable S6 anchor with matching workload and JAR")
    return search["low_observed"], search["calibration"]["workers"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("jar", "anchor", "output"):
        parser.add_argument("--" + name, required=True, type=Path)
    args = parser.parse_args()
    scripts = Path(__file__).resolve().parent
    config = select(scripts.parent / "config", "acceptance")
    anchor = json.loads(args.anchor.read_text(encoding="utf-8"))
    low, workers = check_anchor(config, anchor, args.jar)
    config["supplementary"] = ["S7"]
    rt = Runtime(args.output, args.jar, config)
    evidence = dict(anchor_vu=low, scope="S7 only, historical S6 anchor", status="INCOMPLETE")
    try:
        save(rt.root / "config.json", dict(config, execution_mode="spike"))
        save(rt.root / "anchor.json", anchor)
        save(rt.root / "harness-identity.json", {p.relative_to(scripts).as_posix(): digest(p)
                                               for p in scripts.rglob("*.py")})
        rt.setup()
        fixture = Fixtures(rt)
        fixture.prepare()
        runner = Runner(rt, fixture, scripts)
        runner.mixed_workers = workers
        evidence.update(runner.spike(low))
        spike = evidence["spike"]
        passed = (spike.get("accounting", {}).get("valid") and complete_spike(spike, config["load"])
                  and evidence["recovery"]["status"] == "PASS")
        evidence["status"] = "PASS" if passed else "FAIL_OR_INCOMPLETE"
    finally:
        try:
            rt.close()
            save(rt.root / "cleanup.json", {"status": "PASS"})
        finally:
            save(rt.root / "endurance.json", evidence)
            archive(rt.root)
    print("S7", evidence["status"], flush=True)
    return 0 if passed else 2


if __name__ == "__main__":
    raise SystemExit(main())
