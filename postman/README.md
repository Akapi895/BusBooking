# API regression samples

`collections/ui-regression/`: existing public pagination and invalid-password cases.

`collections/admin-console/`: GUEST/USER denial, ADMIN booking pagination, TOTP status without secret, retired role-assignment denial. Supply admin_token/user_token from distinct verified accounts; never commit their values. Registration creates only USER. See [ADMIN provisioning](../docs-improvement/06-running-guide.md#69-quản-trị-tài-khoản-admin).

Run security regression against an isolated local/test environment. The retired PUT case expects denial and must never mutate an account. Run these YAML samples manually. The [verification report](../docs-improvement/phase-2/verification-report.md) records the Java and browser checks separately.
