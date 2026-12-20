"""Build the two committed backends in isolation and package only the shared Comparative Performance Testing tools."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile, ZIP_DEFLATED


ROOT = Path(__file__).resolve().parents[2]
PHASES = ("phase1", "phase2")
JARS = {phase: f"artifacts/{phase}.jar" for phase in PHASES}
FILES = tuple("load-tests/phase-comparison/" + name for name in (
    "campaign.py", "test_campaign.py", "kaggle_job.py",
    "adr.py", "test_adr.py", "suite.py", "test_suite.py", "run.py", "extended.py", "test_extended.py", "build_kit.py", "environment.py", "test_comparison.py", "requirements.txt", "README.md",
)) + ("load-tests/extended-scenarios.md", "load-tests/scripts/bbtest/__init__.py", "load-tests/scripts/bbtest/common.py",
      "load-tests/scripts/bbtest/scenarios.py")
MANIFEST = "phase-comparison-manifest.json"


def sha256(path):
    with path.open("rb") as src:
        return hashlib.file_digest(src, "sha256").hexdigest()


def verify(root):
    manifest = json.loads((root / MANIFEST).read_text(encoding="utf-8"))
    hashes = manifest["sha256"]
    if set(hashes) != {*FILES, *JARS.values()} or set(manifest["commits"]) != set(PHASES):
        raise ValueError("Incomplete phase comparison manifest")
    if len({hashes[name] for name in JARS.values()}) != 2:
        raise ValueError("Identical JARs")
    for name, expected in hashes.items():
        if sha256(root / name) != expected:
            raise ValueError(f"SHA-256 mismatch for {name}")
    return manifest


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def build_jar(commit, work, destination):
    work.mkdir()
    source = work / "source.zip"
    git("archive", "--format=zip", "-o", str(source), commit, "pom.xml", "src/main")
    with ZipFile(source) as archive:
        archive.extractall(work)
    timestamp = git("log", "-1", "--format=%ct", commit, "--", "pom.xml", "src/main").decode().strip()
    subprocess.run([shutil.which("mvn") or "mvn", "-B", "-ntp", "-Dmaven.test.skip=true",
                    f"-Dproject.build.outputTimestamp={timestamp}", "package"], cwd=work, check=True)
    jar, = (work / "target").glob("busbooking-*.jar")
    with ZipFile(jar) as archive:
        archive.getinfo("BOOT-INF/classes/com/example/busbooking/BusBookingApplication.class")
    destination.parent.mkdir(exist_ok=True)
    jar.replace(destination)


def package(refs, output):
    commits = {phase: git("rev-parse", "--verify", "--end-of-options", ref + "^{commit}").decode().strip()
               for phase, ref in refs.items()}
    if len(set(commits.values())) != 2:
        raise ValueError("Provide two distinct source commits")
    output = output.resolve()
    if output.exists():
        raise FileExistsError(f"Choose a new --output to preserve {output}")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temporary:
        work = Path(temporary)
        kit = work / "kit"
        for name in FILES:
            content = git("show", f"{commits['phase1']}:{name}")
            if content != git("show", f"{commits['phase2']}:{name}"):
                raise ValueError(f"Different performance comparison tools between branches: {name}")
            path = kit / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)
        for phase, name in JARS.items():
            build_jar(commits[phase], work / phase, kit / name)
        hashes = {name: sha256(kit / name) for name in (*FILES, *JARS.values())}
        (kit / MANIFEST).write_text(json.dumps(dict(commits=commits, sha256=hashes), indent=2), encoding="utf-8")
        verify(kit)
        bundle = work / "kit.zip"
        with ZipFile(bundle, "w", ZIP_DEFLATED) as archive:
            for name in (*hashes, MANIFEST):
                archive.write(kit / name, name)
        bundle.rename(output)
    print(output, sha256(output))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--phase1", default="upstream-loadtest")
    parser.add_argument("--phase2", default="dev")
    parser.add_argument("--output", type=Path, default=ROOT / "load-tests/local-runs/busbooking-phase-comparison.zip")
    parser.add_argument("--verify", action="store_true", help="Check the extracted kit instead of building.")
    args = parser.parse_args()
    if args.verify:
        print(verify(ROOT)["commits"])
    else:
        package({"phase1": args.phase1, "phase2": args.phase2}, args.output)
