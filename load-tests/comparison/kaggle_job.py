"""One isolated campaign job. Executed inside the verified Kaggle CPU kit."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile


def paired(job, root, result, config):
    from bbtest.runtime import Runtime
    from psycopg import sql
    from build_kit import verify

    kit = root / "comparison"
    verify(kit)
    scripts = kit / "load-tests/comparison"
    rt = Runtime(root / "services", kit / "artifacts/phase2.jar", config)
    try:
        rt.start_postgres()
        with rt.admin() as conn:
            version = conn.info.server_version
            if not 160000 <= version < 170000:
                raise RuntimeError("Comparisons require PostgreSQL 16")
            conn.execute(sql.SQL("CREATE ROLE busbooking_test LOGIN CREATEDB PASSWORD {}")
                         .format(sql.Literal(rt.password)))
        rt.install_java()
        env = dict(os.environ, JAVA_HOME=str(rt.jdk), PGPASSWORD=rt.password,
                   PATH=str(rt.jdk / "bin") + os.pathsep + os.environ["PATH"])
        py = [sys.executable, "-B"]
        subprocess.run([*py, "-m", "unittest", "discover", "-s", str(kit / "load-tests/tests/comparison")], check=True, env=env)
        if job == "adr":
            args = [scripts / "adr.py", "--experiment", "all"]
        else:
            cpus = len(os.sched_getaffinity(0))
            if cpus < 2:
                raise RuntimeError("Insufficient CPU for comparison")
            args = [scripts / "suite.py", "--scenario", *{"s12": ["S1", "S2"], "s34": ["S3", "S4"]}[job],
                    "--client-cpus", str(min(2, cpus // 2))]
        process = subprocess.run([*py, *args, "--pg-port", str(rt.pg_port), "--output", str(result)],
                                 cwd=kit, env=env)
        with rt.admin() as conn:
            if conn.execute("SELECT count(*) FROM pg_database WHERE datname LIKE 'bb_phase_comparison_%'").fetchone()[0]:
                raise RuntimeError("Trial databases were not released")
        return process.returncode
    finally:
        rt.close()


def execute(job, root, output):
    scripts = root / "phase2/load-tests/runner"
    sys.path.insert(0, str(scripts))
    from bbtest.configuration import select
    import yaml

    result = root / "results"
    py = [sys.executable, "-B"]
    config = select(scripts.parent / "config", "smoke" if job == "smoke" else "acceptance")
    if job in ("s12", "s34", "adr"):
        code = paired(job, root, result, config)
        with zipfile.ZipFile(output, "x", zipfile.ZIP_DEFLATED) as archive:
            for path in sorted(result.rglob("*.json")):
                archive.write(path, path.relative_to(result).as_posix())
        return code

    if job == "acceptance":
        config["supplementary"] = ["S6", "S7", "S5"]
    if job in ("acceptance", "scalability"):
        os.environ["BB_VALIDATION_DIR"] = str(root / "validation")
        subprocess.run([*py, "-m", "unittest", "discover", "-s", scripts.parent / "tests/runner"], check=True)
    cfg = root / "config.yaml"
    cfg.write_text(yaml.safe_dump(config), encoding="utf-8")
    args = [*py, scripts / "run_acceptance.py", "--jar", root / "phase2/artifacts/busbooking.jar",
            "--config", cfg, "--output", result]
    if job in ("scalability", "fixed"):
        args.append("--" + job)
    if job == "acceptance" and (root / "hint.bin").exists():
        args.extend(["--capacity-hint", root / "hint.bin"])
    process = subprocess.run(args)
    subprocess.run([*py, scripts.parent / "tools/analysis/export_results.py", result], check=True)
    shutil.copyfile(result.with_suffix(".zip"), output)
    return process.returncode


if __name__ == "__main__":
    job, directory, working, nonce = sys.argv[1:]
    output = Path(working) / "evidence.zip"
    if output.exists():
        raise FileExistsError(output)
    code = execute(job, Path(directory), output)
    from bbtest.common import digest, save
    save(output.with_name("receipt.json"), dict(job=job, nonce=nonce, exit_code=code, sha256=digest(output)))
