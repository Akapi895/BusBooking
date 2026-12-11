# API regression samples

`collections/ui-regression/`: existing public pagination and invalid-password cases.

`collections/admin-console/`: Guest/USER denial, ADMIN booking pagination, TOTP status without secret, retired role-assignment denial. Supply admin_token/user_token from distinct verified accounts; never commit their values. Registration creates only USER. ADMIN provisioning: root running guide.

Run security regression against an isolated local/test environment. The retired PUT case expects denial and must never mutate an account. These YAML samples are not claimed executed merely because Java/browser tests passed; executed checks are recorded separately in docs-improvement/phase-2/admin-console-verification.md.
