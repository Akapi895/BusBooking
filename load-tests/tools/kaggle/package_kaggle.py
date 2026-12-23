"""Create a clean upload kit, excluding historical output, caches and validation data."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile


LOCAL_ONLY = {"tools/diagnostics/run_soak.py", "tools/diagnostics/soak_locust.py", "tools/diagnostics/run_write_comparison.py",
              "tools/recovery/check_asr_recovery.py", "tools/recovery/check_asr_transition.py"}


def package(root, destination, jar=None):
    root, destination = Path(root).resolve(), Path(destination).resolve()
    destination.parent.mkdir(parents=True, exist_ok=True)
    files = []
    for folder in ("runner", "tests/runner", "config", "tools/kaggle", "tools/analysis", "tools/diagnostics"):
        files.extend(p for p in (root / folder).rglob("*") if p.is_file()
                     and p.suffix in (".py", ".yaml") and "__pycache__" not in p.parts
                     and p.relative_to(root).as_posix() not in LOCAL_ONLY)
    files.extend(root / name for name in ("requirements.txt", "TEST-PLAN.md", "README.md",
                                        "notebook/busbooking-architecture-acceptance.ipynb"))
    identities = {}
    with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as bundle:
        for path in sorted(files):
            # Match git-show bytes in the paired kit even on a Windows checkout.
            content = path.read_bytes().replace(b"\r\n", b"\n")
            name = "load-tests/" + path.relative_to(root).as_posix()
            identities[name] = hashlib.sha256(content).hexdigest()
            bundle.writestr(name, content)
        if jar:
            jar = Path(jar).resolve()
            with zipfile.ZipFile(jar) as candidate:
                if "BOOT-INF/classes/com/example/busbooking/BusBookingApplication.class" not in candidate.namelist():
                    raise ValueError("Not the executable BusBooking Spring Boot JAR")
            bundle.write(jar, "artifacts/busbooking.jar")
            with open(jar, "rb") as stream:
                identities["artifacts/busbooking.jar"] = hashlib.file_digest(stream, "sha256").hexdigest()
        bundle.writestr("kit-manifest.json", json.dumps(identities, indent=2))
    return destination


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, help="Optional unchanged executable JAR to include")
    parser.add_argument("--output", type=Path, default=root / "local-runs/busbooking-kaggle-kit.zip")
    args = parser.parse_args()
    print(package(root, args.output, args.jar))
