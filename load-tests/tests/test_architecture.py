from io import BytesIO
from pathlib import Path
import struct
import sys
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from bbtest.acceptance import architecture


class ArchitectureTest(unittest.TestCase):
    def scan(self, reference, omit=None):
        jar = BytesIO()
        modules = ("platform", "core", "identity", "catalogue", "discovery", "audit", "notification", "workflows")
        with zipfile.ZipFile(jar, "w") as archive:
            for module in modules:
                if module == omit:
                    continue
                # Minimal class header and UTF-8 constant pool read by the scanner.
                ref = reference if module == "discovery" else module + "/internal/Local"
                value = ("()Lcom/example/busbooking/" + ref + ";").encode()
                archive.writestr("BOOT-INF/classes/com/example/busbooking/" + module + "/internal/Local.class",
                                 struct.pack(">IHHHBH", 0xCAFEBABE, 0, 65, 2, 1, len(value)) + value)
        return architecture(jar)

    def test_discovery_reads_core(self):
        self.assertEqual("PASS", self.scan("core/api/read/TripSnapshot")["status"])

    def test_discovery_cannot_access_internals_or_commands(self):
        for ref in ("core/internal/trip/Trip", "core/api/commands/TripCommands", "unknown/api/Other"):
            with self.subTest(ref=ref):
                self.assertEqual("FAIL", self.scan(ref)["status"])

    def test_missing_module_cannot_pass(self):
        result = self.scan("core/api/read/TripSnapshot", omit="audit")
        self.assertEqual("UNKNOWN", result["status"])
        self.assertEqual(["audit"], result["missing_modules"])
