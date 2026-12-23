"""Rebuild a partial/full evidence report and ZIP without restarting any service."""
import argparse
import json
from pathlib import Path

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest import fixed, scalability
from bbtest.report import archive, build


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    args = parser.parse_args()
    if not args.run.is_dir() or not (args.run / "config.json").is_file():
        parser.error("Select an existing acceptance run directory with config.json")
    config = json.loads((args.run / "config.json").read_text(encoding="utf-8"))
    build_report = {"fixed": fixed.build, "scalability": scalability.build}.get(config.get("execution_mode"), build)
    print("STATUS:", build_report(args.run)["overall_status"])
    print("ARCHIVE:", archive(args.run))
