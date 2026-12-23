"""Offline campaign and immutable evidence checks, without Kaggle credentials."""
import hashlib
import json
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock
from zipfile import ZipFile

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "comparison"))

import build_kit
import campaign


class CampaignTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.folder = self.root / "jobs"
        self.kit = self.root / "kit.zip"
        self.phase2 = self.root / "phase2.zip"
        self.pack(self.kit, [*build_kit.FILES, *build_kit.JARS.values()], True)
        self.pack(self.phase2, ["artifacts/busbooking.jar"], False)
        campaign.prepare(self.folder, "user/paired-tests", self.kit, self.phase2)
        self.state = json.loads((self.folder / "campaign.json").read_text())

    def pack(self, path, names, comparison):
        with ZipFile(path, "w") as z:
            hashes = {}
            for name in names:
                content = name.replace("busbooking.jar", "phase2.jar").encode()
                hashes[name] = hashlib.sha256(content).hexdigest()
                z.writestr(name, content)
            if comparison:
                z.writestr(build_kit.MANIFEST, json.dumps({"sha256": hashes}))
            else:
                z.writestr("kit-manifest.json", json.dumps(hashes))

    def result(self, job, passing=True):
        dest = self.folder / job / "results"
        dest.mkdir(exist_ok=True)
        with ZipFile(dest / "evidence.zip", "w") as z:
            if job in ("s12", "s34"):
                counts = {"S1": 9, "S2": 3} if job == "s12" else {"S3": 3, "S4": 3}
                z.writestr("suite.json", json.dumps(dict(status="PAIRS_COMPARABLE",
                    expected_pairs=sum(counts.values()),
                    scenarios={k: dict(comparable_pairs=v) for k, v in counts.items()})))
            elif job == "adr":
                z.writestr("adr.json", json.dumps({"experiments": {
                    key: dict(comparable_pairs=3) for key in ("cache", "login")}}))
            else:
                z.writestr("summary.json", json.dumps(dict(overall_status=campaign.SUCCESS[job],
                    cleanup_status="PASS" if passing else "FAIL",
                    scenarios={k: dict(status="PASS") for k in ("S5", "S6", "S7")})))
        campaign.save(dest / "receipt.json", dict(job=job, nonce=self.state["nonce"], exit_code=0,
                                                sha256=campaign.sha256(dest / "evidence.zip")))
        return dest

    def test_private_scripts_and_smoke_gate(self):
        for name in campaign.JOBS:
            job = self.folder / name
            meta = json.loads((job / "kernel-metadata.json").read_text())
            self.assertTrue(meta["is_private"])
            self.assertFalse(meta["enable_gpu"])
            compile((job / "run.py").read_text(), name, "exec")
        cli = Mock(return_value='kernel has status "KernelWorkerStatus.COMPLETE"')
        self.assertFalse(campaign.tick(self.folder, self.state, 4, cli))
        cli.assert_called_once_with("push", "-p", str(self.folder / "smoke"))
        self.result("smoke", False)
        self.assertTrue(campaign.tick(self.folder, self.state, 4, cli))
        self.assertEqual(self.state["jobs"]["smoke"]["state"], "review")
        self.assertTrue(all(self.state["jobs"][k]["state"] == "pending" for k in campaign.JOBS[1:]))

    def test_resume_and_collect_with_two_slots(self):
        jobs = self.state["jobs"]
        cli = Mock(return_value='kernel has status "complete"')
        for _ in range(10):
            if campaign.tick(self.folder, self.state, 2, cli):
                break
            active = [k for k in jobs if jobs[k]["state"] == "submitted"]
            self.assertLessEqual(len(active), 2)
            for key in active:
                self.result(key)
            campaign.save(self.folder / "campaign.json", self.state)
            self.state = json.loads((self.folder / "campaign.json").read_text())
            jobs = self.state["jobs"]
        self.assertTrue(all(v["state"] == "pass" for v in jobs.values()))
        self.assertEqual(sum(c.args[0] == "push" for c in cli.call_args_list), 7)

    def test_stale_or_corrupt_evidence_rejected(self):
        dest = self.result("fixed")
        with self.assertRaises(ValueError):
            campaign.verify_output(dest, "fixed", "another-run")
        (dest / "evidence.zip").write_bytes(b"invalid")
        with self.assertRaises(ValueError):
            campaign.verify_output(dest, "fixed", self.state["nonce"])

    def test_different_phase2_jar_rejected_before_upload(self):
        self.pack(self.phase2, ["artifacts/wrong.jar"], False)
        with self.assertRaises(ValueError):
            campaign.prepare(self.root / "new", "user/example", self.kit, self.phase2)
