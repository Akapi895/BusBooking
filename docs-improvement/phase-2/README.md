# Phase 2 Documentation

Baseline: [`BuiHuy16/Bus-booking-system@fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system) · Branch: `dev` · Schema: Flyway `V1`–`V29` (13 tables)

Original upstream documentation (`fd6b5f3`) is preserved in [`docs-upstream/`](../../docs-upstream/). Updated system documentation (`01`–`06`) and `openapi.json` are in [`docs-improvement/`](../).

Current runtime: ADMIN/USER, Admin và User static entry points dùng chung session/API client. [V30 verification](admin-console-verification.md) tách khỏi historical benchmark reports.

## Documents

| File | Scope |
|---|---|
| [`what-changed.md`](what-changed.md) | Changelog from upstream `fd6b5f3` (`V17`–`V30`) and upgrade notes |
| [`verification-report.md`](verification-report.md) | Functional/security verification, before/after benchmarks, `V22` query plans, and soak tests |
| [`standards-compliance.md`](standards-compliance.md) | Compliance matrix (ISO/IEC 25010, OWASP API Top 10 & ASVS, NIST SP 800-63B, RFCs, ISTQB) |
| [`diagrams/`](diagrams/) | Use Case, System Architecture, ERD, API Sequence, and Deployment diagrams |

## References

- [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md) — load profiles and SLO thresholds
- [`load-tests/results/phase2-before-after.json`](../../load-tests/results/phase2-before-after.json) — raw before/after benchmark dataset (`919bcef` → `e43c7c5`)
- [`load-tests/results/soak/`](../../load-tests/results/soak/) — 30-minute soak outputs (1 vs 3 backends)
- [`docs-improvement/openapi.json`](../openapi.json) — OpenAPI 3 specification (`/v3/api-docs`)
