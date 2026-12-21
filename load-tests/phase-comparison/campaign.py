"""Prepare private Kaggle CPU jobs locally, then dispatch and collect them on explicit run."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import time
import zipfile

from build_kit import FILES, JARS, MANIFEST, sha256

JOBS = ("smoke", "acceptance", "scalability", "s12", "s34", "fixed", "adr")
SUCCESS = {"smoke": "SMOKE_PASS", "fixed": "FIXED_PASS", "scalability": "SCALABILITY_PASS",
           "acceptance": "SUPPLEMENTARY_PASS"}

# Bootstrap from byte-for-byte verified private inputs, outside /kaggle/working.
BOOTSTRAP = """
import hashlib, os, shutil, subprocess, sys, tempfile, zipfile
from pathlib import Path
with tempfile.TemporaryDirectory(prefix="bb-campaign-") as tmp:
    root = Path(tmp)
    for name, expected in hashes.items():
        src, = Path("/kaggle/input").rglob(name + ".bin")
        with src.open("rb") as f:
            if hashlib.file_digest(f, "sha256").hexdigest() != expected:
                raise ValueError("Wrong Kaggle dataset: " + name)
        if name == "hint":
            shutil.copyfile(src, root / "hint.bin")
            continue
        with zipfile.ZipFile(src) as z:
            z.extractall(root / name)
    source = root / "phase2/load-tests"
    venv = root / "venv"
    env = {k:v for k,v in os.environ.items() if k not in ("PYTHONPATH", "PYTHONHOME", "VIRTUAL_ENV")}
    env.update(PYTHONDONTWRITEBYTECODE="1", PYTHONNOUSERSITE="1", PYTHONUNBUFFERED="1")
    subprocess.run([sys.executable, "-B", source / "scripts/bootstrap_environment.py",
                    "--venv", venv, "--requirements", source / "requirements-kaggle.txt"], check=True, env=env)
    subprocess.run([venv / "bin/python", "-B", root / "comparison/load-tests/phase-comparison/kaggle_job.py",
                    job, root, "/kaggle/working", nonce], env=env, check=True)
"""


def save(path, value):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(value, indent=2), encoding="utf-8")
    tmp.replace(path)


def inventory(path, manifest):
    with zipfile.ZipFile(path) as archive:
        meta = json.loads(archive.read(manifest))
        hashes = meta["sha256"] if manifest == MANIFEST else meta
        if sorted(archive.namelist()) != sorted([manifest, *hashes]):
            raise ValueError("Unexpected kit inventory")
        for name, expected in hashes.items():
            if (name.startswith("/") or "\\" in name or ".." in name.split("/")
                    or not name.startswith(("load-tests/", "artifacts/"))):
                raise ValueError("Unexpected kit path")
            with archive.open(name) as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != expected:
                    raise ValueError("Kit digest mismatch: " + name)
        return hashes


def prepare(folder, dataset, comparison, phase2, hint=None):
    if not re.fullmatch(r"[a-z0-9_-]+/[a-z0-9-]+", dataset):
        raise ValueError("Expected owner/dataset")
    paired = inventory(comparison, MANIFEST)
    single = inventory(phase2, "kit-manifest.json")
    if (set(paired) != {*FILES, *JARS.values()} or paired[JARS["phase1"]] == paired[JARS["phase2"]]
            or paired[JARS["phase2"]] != single.get("artifacts/busbooking.jar")):
        raise ValueError("Use the same Phase 2 JAR and current comparison kit")
    for name in FILES:
        if name in single and paired[name] != single[name]:
            raise ValueError("Different shared tools: " + name)
    folder.mkdir(parents=True, exist_ok=False)
    inputs = folder / "dataset"
    inputs.mkdir()
    owner, slug = dataset.split("/")
    save(inputs / "dataset-metadata.json", dict(id=dataset, title=slug.replace("-", " "),
                                             licenses=[{"name": "other"}]))
    for name, path in (("comparison", comparison), ("phase2", phase2)):
        shutil.copyfile(path, inputs / (name + ".bin"))
    if hint:
        # Never upload a complete prior run (logs, traces, fixture and runtime output).
        with zipfile.ZipFile(hint) as src, zipfile.ZipFile(inputs / "hint.bin", "x", zipfile.ZIP_DEFLATED) as dst:
            if "fatal.json" in src.namelist():
                raise ValueError("A failed experiment cannot seed discovery")
            fields = {
                "environment": ("jar_sha256", "cpu", "cpu_split", "jvm_args", "jdk_binary_sha256",
                                "postgres", "packages", "cgroup"),
                "config": ("execution_mode", "fixture", "seed", "load"),
                "cleanup": ("status",),
            }
            for name, keys in fields.items():
                data = json.loads(src.read(name + ".json"))
                dst.writestr(name + ".json", json.dumps({key: data[key] for key in keys}))
            search = json.loads(src.read("searches.json"))["mixed"]
            dst.writestr("searches.json", json.dumps({"mixed": {
                k: search[k] for k in ("stable", "low_observed")}}))
            stages = []
            for stage in json.loads(src.read("stages.json")):
                stages.append({k: stage[k] for k in ("label", "workload", "vu", "status", "measured_seconds")
                               if k in stage})
                stages[-1]["oracle"] = {"status": stage.get("oracle", {}).get("status")}
            dst.writestr("stages.json", json.dumps(stages))
    hashes = {p.stem: sha256(p) for p in inputs.glob("*.bin")}
    nonce = secrets.token_hex(6)
    jobs = {}
    for job in JOBS:
        target = folder / job
        target.mkdir()
        slug = f"busbooking-{nonce}-{job}"
        ref = owner + "/" + slug
        jobs[job] = dict(ref=ref, state="pending")
        code = f"job = {job!r}\nnonce = {nonce!r}\nhashes = {hashes!r}\n" + BOOTSTRAP
        (target / "run.py").write_text(code, encoding="utf-8")
        save(target / "kernel-metadata.json", dict(id=ref, title=slug.replace("-", " "), code_file="run.py",
             language="python", kernel_type="script", is_private=True, enable_gpu=False, enable_tpu=False,
             enable_internet=True, dataset_sources=[dataset], competition_sources=[], kernel_sources=[]))
    save(folder / "campaign.json", dict(nonce=nonce, hashes=hashes, jobs=jobs))


def verify_output(folder, job, nonce):
    receipt = json.loads((folder / "receipt.json").read_text())
    path = folder / "evidence.zip"
    if (receipt["job"] != job or receipt["nonce"] != nonce or sha256(path) != receipt["sha256"]):
        raise ValueError("Stale or incomplete job output")
    with zipfile.ZipFile(path) as z:
        if job in ("s12", "s34"):
            report = json.loads(z.read("suite.json"))
            keys, count = ({"S1", "S2"}, 12) if job == "s12" else ({"S3", "S4"}, 6)
            metrics = {k: v["comparable_pairs"] for k, v in report["scenarios"].items()}
            passed = (report["status"] == "PAIRS_COMPARABLE" and report["expected_pairs"] == count
                      and metrics == {k: 9 if k == "S1" else 3 for k in keys})
        elif job == "adr":
            experiments = json.loads(z.read("adr.json"))["experiments"]
            metrics = {k: v["comparable_pairs"] for k, v in experiments.items()}
            passed = metrics == {"cache": 3, "login": 3}
        else:
            report = json.loads(z.read("summary.json"))
            metrics = {k: v["status"] for k, v in report.get("scenarios", {}).items()}
            passed = report["overall_status"] == SUCCESS[job] and report["cleanup_status"] == "PASS"
            if job == "acceptance":
                passed &= all(metrics.get(k) == "PASS" for k in ("S6", "S7", "S5"))
    return dict(state="pass" if passed and receipt["exit_code"] == 0 else "review",
                metrics=metrics, sha256=receipt["sha256"])


def kaggle(*args):
    result = subprocess.run(["kaggle", "kernels", *args], capture_output=True, text=True, timeout=300)
    if result.returncode:
        raise RuntimeError(f"Kaggle {args[0]} failed, check CLI access and the private job status")
    return result.stdout


def tick(folder, state, slots, cli=kaggle):
    jobs = state["jobs"]
    for name, job in jobs.items():
        if job["state"] not in ("submitted", "submitting"):
            continue
        text = cli("status", job["ref"])
        match = re.search(r'has status "(?:\w+\.)?(\w+)"', text, re.I)
        if not match:
            raise RuntimeError("Unknown Kaggle status")
        status = match.group(1).lower()
        if status in ("running", "queued", "pending"):
            job["state"] = "submitted"
            continue
        if status != "complete":
            job.update(state="failed", reason=status)
            continue
        dest = folder / name / "results"
        dest.mkdir(exist_ok=True)
        cli("output", job["ref"], "-p", str(dest), "--file-pattern", r"^(receipt\.json|evidence\.zip)$", "-o")
        job.update(verify_output(dest, name, state["nonce"]))
    gate = jobs["smoke"]["state"]
    if gate in ("failed", "review"):
        return True
    active = sum(j["state"] in ("submitting", "submitted") for j in jobs.values())
    for name in JOBS:
        job = jobs[name]
        if active >= slots or (name != "smoke" and gate != "pass"):
            break
        if job["state"] == "pending":
            # Record intent first. A restart checks status instead of duplicating an uncertain push.
            job["state"] = "submitting"
            save(folder / "campaign.json", state)
            cli("push", "-p", str(folder / name))
            job["state"] = "submitted"
            active += 1
    return all(j["state"] in ("pass", "review", "failed") for j in jobs.values())


def run(folder, slots, interval):
    if slots < 1 or interval < 10:
        raise ValueError("Use at least one slot and poll at intervals of at least 10 s")
    path = folder / "campaign.json"
    state = json.loads(path.read_text())
    while True:
        done = tick(folder, state, slots)
        save(path, state)
        print({name: job["state"] for name, job in state["jobs"].items()}, flush=True)
        if done:
            return 0 if all(j["state"] == "pass" for j in state["jobs"].values()) else 2
        time.sleep(interval)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    plan = commands.add_parser("prepare", help="Create local inputs and private job definitions only")
    plan.add_argument("--dataset", required=True, help="owner/new-dataset-slug")
    plan.add_argument("--comparison", required=True, type=Path)
    plan.add_argument("--phase2", required=True, type=Path)
    plan.add_argument("--capacity-hint", type=Path)
    launch = commands.add_parser("run", help="Submit or resume private jobs after uploading the dataset")
    launch.add_argument("--slots", type=int, default=2)
    launch.add_argument("--interval", type=int, default=45)
    for command in (plan, launch):
        command.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if args.command == "prepare":
        prepare(args.output, args.dataset, args.comparison, args.phase2, args.capacity_hint)
    else:
        raise SystemExit(run(args.output, args.slots, args.interval))
