"""Phase 2 P95 budgets for the fixed local benchmarks (milliseconds)."""

from pathlib import Path

from .configuration import select

_load = select(Path(__file__).resolve().parents[2] / "config", "acceptance")["load"]
READ_P95_MS = _load["slo_read_p95_ms"]
WRITE_P95_MS = _load["slo_write_p95_ms"]


def write_p95_pass(result):
    return all(0 < result[action]["p95"] <= WRITE_P95_MS for action in ("hold", "confirm", "cancel"))
