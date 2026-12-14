"""Check package boundaries in the executable JAR, with no application or harness dependencies."""
import argparse
from collections import Counter
import json
import re
import struct
import zipfile


def class_strings(data):
    """Read class constant-pool UTF8 strings without loading target bytecode."""
    if data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("Not a Java class")
    count = struct.unpack_from(">H", data, 8)[0]
    i, offset, strings = 1, 10, []
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
             15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while i < count:
        tag = data[offset]
        offset += 1
        if tag == 1:
            length = struct.unpack_from(">H", data, offset)[0]
            offset += 2
            strings.append(data[offset:offset + length].decode("utf-8", errors="replace"))
            offset += length
        else:
            offset += sizes[tag]
            if tag in (5, 6):
                i += 1
        i += 1
    return strings


# Mirror the published named interfaces in the module descriptors for JAR-only runs.
# Maven runs the authoritative Spring Modulith verification on the source build.
ALLOWED_PACKAGES = {
    "platform": set(),
    "audit": {"platform/api"},
    "notification": {"platform/api"},
    "catalogue": {"platform/api", "audit/api"},
    "reservation": {"platform/api", "audit/api"},
    "identity": {"platform/api", "audit/api", "notification/api"},
    "discovery": {"platform/api", "reservation/api/read", "catalogue/api/read"},
    "reporting": {"reservation/api/reporting", "catalogue/api/read"},
    "workflows": {"platform/api", "audit/api", "notification/api", "identity/api", "discovery/api",
                  "reservation/api/commands", "reservation/api/read", "reservation/api/coordination",
                  "catalogue/api/read", "catalogue/api/coordination"},
}
APP_REFERENCE = re.compile(r"com/example/busbooking/([\w$/]+)")


def architecture(jar):
    counts, violations = Counter(), []
    prefix = "BOOT-INF/classes/com/example/busbooking/"
    with zipfile.ZipFile(jar) as archive:
        for name in archive.namelist():
            if not name.startswith(prefix) or not name.endswith(".class"):
                continue
            path = name[len(prefix):-6]
            if path.split("$")[0] == "BusBookingApplication" or path.endswith("/package-info"):
                continue
            module = path.split("/")[0]
            if module not in ALLOWED_PACKAGES:
                violations.append({"class": path, "reference": "outside agreed modules"})
                continue
            counts[module] += 1
            references = {ref for value in class_strings(archive.read(name)) for ref in APP_REFERENCE.findall(value)}
            for ref in sorted(references):
                if ref.split("/")[0] != module and ref.rpartition("/")[0] not in ALLOWED_PACKAGES[module]:
                    violations.append({"class": path, "reference": ref})
    missing = sorted(ALLOWED_PACKAGES.keys() - counts.keys())
    return {"status": "FAIL" if violations else ("UNKNOWN" if missing else "PASS"),
            "examined_classes": sum(counts.values()), "module_classes": dict(counts), "missing_modules": missing,
            "violations": violations, "scope": "JAR constant-pool package references only. Maven verifies Spring Modulith."}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar")
    result = architecture(parser.parse_args().jar)
    print(json.dumps(result, indent=2))
    raise SystemExit(0 if result["status"] == "PASS" else 1)
