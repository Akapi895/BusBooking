"""Rescore standalone S7 ZIPs without editing original observations or running a backend."""
import argparse
import csv
import json
from pathlib import Path
import tempfile
import zipfile

import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "runner"))

from bbtest.common import digest
from bbtest.report import complete_spike
from bbtest.spike import analyze, RECOVERY_LIMIT, CONSECUTIVE


def rescore(path, *, confirm=False):
    sha = digest(path)
    receipt = json.loads(path.with_name("receipt.json").read_text())
    if receipt["sha256"] != sha or receipt["job"] != "spike":
        raise ValueError("Invalid spike receipt")
    with zipfile.ZipFile(path) as z, tempfile.TemporaryDirectory() as tmp:
        def read(name):
            return json.loads(z.read(name + ".json"))

        e = read("endurance")
        s = e["spike"]
        load = read("config")["load"]
        anchor = read("anchor")
        search = anchor["search"]
        low = e["anchor_vu"]
        if (not search["confirmed"] or not search["stable"] or search["low_observed"] != low
                or load != anchor["config"]["load"] or read("environment")["jar_sha256"] != anchor["jar_sha256"]
                or s["workers"] != search["calibration"]["workers"]
                or [x["vu"] for x in s["segments"]] != [max(1, int(low*.2)), low*2, max(1, int(low*.2))]):
            raise ValueError("Invalid S6 anchor or load")
        prefix = "stages/" + s["directory"] + "/"
        for i in range(s["workers"]):
            for file in (f"requests-{i}.csv", f"worker-{i}-history.jsonl"):
                (Path(tmp)/file).write_bytes(z.read(prefix + file))
        a = analyze(Path(tmp), s["workers"], s["schedule"], s["stats"], load)
        if (not a["valid"] or a["counts"] != s["accounting"]["counts"]
                or a["steady_start_s"] != s["accounting"]["steady_start_s"]):
            raise ValueError("Accounting mismatch")
        hist = json.loads((Path(tmp)/"per-second.json").read_text())
        original = read(prefix + "per-second")
        if len(hist) != len(original) or any(x[f] != y[f] for x,y in zip(hist, original) for f in ("read","write")):
            raise ValueError("Histogram mismatch")
        live = s["accounting"]
        s["accounting"] = a
        passed = complete_spike(s, load) and e["recovery"]["status"] == "PASS" and read("cleanup")["status"] == "PASS"
        steady = a["windows"]["steady"]
        row = dict(run=receipt["nonce"], anchor_vu=low, requests=s["stats"]["requests"],
                    full_read_ms=a["windows"]["full_recovery"]["read_p95_ms"],
                    ramp_s=round(a["steady_start_s"]-a["recovery_start_s"], 3),
                    recovery_s=a["time_to_recovery_s"], limit_s=RECOVERY_LIMIT, consecutive_s=CONSECUTIVE,
                    steady_read_ms=steady["read_p95_ms"], steady_write_ms=steady["write_p95_ms"],
                    original=e["status"], retrospective="PASS" if passed else "FAIL_OR_INCOMPLETE",
                    sha256=sha)
        if confirm:
            if any(key not in live or live[key] != a[key] for key in
                   ("valid", "recovery_limit_s", "consecutive_s", "time_to_recovery_s", "steady_seconds")):
                raise ValueError("Missing or inconsistent live recovery gate")
            if live["windows"]["steady"] != steady:
                raise ValueError("Live post-spike measurements differ from replay")
            row["replay"] = row.pop("retrospective")
            if row["original"] != row["replay"] or receipt["exit_code"] != (0 if passed else 2):
                raise ValueError("Live verdict, replay and exit status disagree")
            peak = s["segments"][1]["stats"]
            row.update(stage_status=s["status"], peak_read_ms=peak["read_p95_ms"],
                       peak_write_ms=peak["write_p95_ms"], steady_requests=steady["counts"]["started"],
                       started=a["counts"]["started"], completed=a["counts"]["completed"],
                       timeouts=a["counts"]["timeout"], pending=a["counts"]["pending"],
                       cancelled=a["counts"]["cancelled"], errors=s["stats"]["unexpected_errors"],
                       steady_errors=steady["counts"].get("errors", 0), oracle=s["oracle"]["status"],
                       bookings=s["oracle"]["committed"], recovery_probe=e["recovery"]["status"],
                       cleanup=read("cleanup")["status"], anchor_sha256=anchor["source_sha256"],
                       jar_sha256=anchor["jar_sha256"], workers=s["workers"])
        return row


def confirm_three(paths):
    if len(paths) != 3:
        raise ValueError("Confirmation requires three independent S7 runs")
    rows = []
    reference = None
    for path in paths:
        row = rescore(path, confirm=True)
        with zipfile.ZipFile(path) as archive:
            identity = [json.loads(archive.read(k + ".json")) for k in
                        ("anchor", "config", "harness-identity")]
        if reference is not None and identity != reference:
            raise ValueError("Different anchor, configuration or harness")
        reference = identity
        rows.append(row)
    if any(len({row[k] for row in rows}) != 3 for k in ("run", "sha256")):
        raise ValueError("Duplicate S7 run")
    return rows


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", nargs="+", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--confirm", action="store_true", help="Verify three matching live runs against replay")
    args = parser.parse_args()
    rows = confirm_three(args.archives) if args.confirm else [rescore(path) for path in args.archives]
    if len({r["sha256"] for r in rows}) != len(rows):
        parser.error("Duplicate evidence")
    with args.output.open("x", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=rows[0])
        writer.writeheader()
        writer.writerows(rows)
