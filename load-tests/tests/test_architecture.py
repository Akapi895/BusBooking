from io import BytesIO
from pathlib import Path
import struct
import sys
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from bbtest.acceptance import architecture


class ArchitectureTest(unittest.TestCase):
    def scan(self, reference, omit=None, source="discovery"):
        jar = BytesIO()
        modules = ("platform", "reservation", "identity", "catalogue", "discovery", "audit", "notification", "workflows", "reporting")
        with zipfile.ZipFile(jar, "w") as archive:
            for module in modules:
                if module == omit:
                    continue
                # Minimal class header and UTF-8 constant pool read by the scanner.
                ref = reference if module == source else module + "/internal/Local"
                value = ("()Lcom/example/busbooking/" + ref + ";").encode()
                archive.writestr("BOOT-INF/classes/com/example/busbooking/" + module + "/internal/Local.class",
                                 struct.pack(">IHHHBH", 0xCAFEBABE, 0, 65, 2, 1, len(value)) + value)
        return architecture(jar)

    def test_discovery_reads_reservation(self):
        self.assertEqual("PASS", self.scan("reservation/api/read/TripSnapshot")["status"])

    def test_discovery_cannot_access_internals_or_commands(self):
        for ref in ("reservation/internal/trip/Trip", "reservation/api/commands/TripCommands", "unknown/api/Other"):
            with self.subTest(ref=ref):
                self.assertEqual("FAIL", self.scan(ref)["status"])

    def test_dashboard_reads_counts_without_command_access(self):
        stats = "reservation/api/reporting/BookingStatistics"
        self.assertEqual("PASS", self.scan(stats, source="reporting")["status"])
        self.assertEqual("FAIL", self.scan(stats, source="workflows")["status"])
        self.assertEqual("FAIL", self.scan("reservation/api/commands/TripCommands", source="reporting")["status"])

    def test_missing_module_cannot_pass(self):
        result = self.scan("reservation/api/read/TripSnapshot", omit="audit")
        self.assertEqual("UNKNOWN", result["status"])
        self.assertEqual(["audit"], result["missing_modules"])
