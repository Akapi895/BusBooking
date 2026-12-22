"""One command for an owned Kaggle/Linux acceptance run. No application build/edit."""
import argparse
from pathlib import Path
import sys
import signal

import yaml

from bbtest.acceptance import Acceptance, architecture
from bbtest.common import digest, save, validate_config
from bbtest import fixed, scalability
from bbtest.fixtures import Fixtures
from bbtest.report import archive, build
from bbtest.runner import Runner
from bbtest.runtime import Runtime
from bbtest.smoke import run as run_smoke


def main():
    def terminate(_signal, _frame):
        raise KeyboardInterrupt()
    signal.signal(signal.SIGTERM, terminate)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--config", type=Path, default=Path(__file__).resolve().parents[1] / "config/acceptance.yaml")
    parser.add_argument("--output", type=Path, required=True, help="Absent result directory")
    parser.add_argument("--capacity-hint", type=Path, help="Previous acceptance ZIP, used for Mixed discovery only")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--fixed", action="store_true", help="Run the fixed-rate and paired hotspot tests.")
    modes.add_argument("--scalability", action="store_true", help="S8: user, transaction and data growth.")
    args = parser.parse_args()
    config = validate_config(yaml.safe_load(args.config.read_text(encoding="utf-8")))
    if not args.jar.is_file():
        parser.error("Upload the executable Spring Boot JAR as a Kaggle input")
    suite = fixed if args.fixed else scalability if args.scalability else None
    if args.capacity_hint and (suite or config["profile"] != "acceptance" or not args.capacity_hint.is_file()):
        parser.error("--capacity-hint requires an existing ZIP and acceptance mode")
    if suite and config["profile"] != "acceptance":
        parser.error("Fixed and scalability suites require the acceptance configuration")
    rt = Runtime(args.output, args.jar, config)
    build_report = suite.build if suite else build
    code = 0
    try:
        mode = "fixed" if args.fixed else "scalability" if args.scalability else config["profile"]
        save(rt.root / "config.json", {**config, "execution_mode": mode})
        sources = Path(__file__).resolve().parents[1]
        identity = {str(p.relative_to(sources)): digest(p) for p in sorted(sources.rglob("*"))
                    if p.is_file() and (p.suffix in (".py", ".yaml") or p.name == "requirements-kaggle.txt")
                    and not any(part in {"results", ".validation", "__pycache__"} for part in p.relative_to(sources).parts)}
        save(rt.root / "harness-identity.json", identity)
        if suite:
            suite.run(rt)
        else:
            save(rt.root / "architecture.json", architecture(args.jar))
            rt.setup()
            fixture = Fixtures(rt)
            fixture.prepare()
            if config["profile"] == "smoke":
                run_smoke(rt, fixture, Path(__file__).parent)
            else:
                Acceptance(rt, fixture).run()
                build(rt.root)
                archive(rt.root)
                runner = Runner(rt, fixture, Path(__file__).parent)
                for workload in config["workloads"]:
                    if runner.remaining() <= 0:
                        break
                    result = runner.search(workload, args.capacity_hint)
                    if result["stop_reason"] == "CORRECTNESS_FAILURE" or any(
                            s["status"] == "CORRECTNESS_FAILURE" for s in runner.stages):
                        raise RuntimeError("S6 correctness failure")
                    build(rt.root)
                    archive(rt.root)
                runner.endurance()
                if any(s["status"] == "CORRECTNESS_FAILURE" for s in runner.stages):
                    raise RuntimeError("Endurance correctness failure")
                build(rt.root)
                if "write" in config["workloads"]:
                    runner.open_model()
    except BaseException as error:
        code = 2
        save(rt.root / "fatal.json", {"type": type(error).__name__, "phase": "run",
                                    "message": "Run incomplete; inspect process logs and partial observations"})
        # Never serialize exception text which could contain DSN credentials.
        print("Acceptance interrupted:", type(error).__name__, flush=True)
    finally:
        try:
            rt.close()
        except Exception as error:
            save(rt.root / "cleanup.json", {"status": "UNKNOWN", "type": type(error).__name__})
            code = 2
        else:
            save(rt.root / "cleanup.json", {"status": "PASS"})
        summary = build_report(rt.root)
        if summary["overall_status"] not in ("PASS_WITH_DECLARED_LIMITATIONS", "SUPPLEMENTARY_PASS", "SMOKE_PASS", "FIXED_PASS", "SCALABILITY_PASS", "TRANSACTION20_PASS"):
            code = 2
        print("REPORT:", rt.root / "REPORT.md", flush=True)
        print("ARCHIVE:", archive(rt.root), flush=True)
    return code


if __name__ == "__main__":
    sys.exit(main())
