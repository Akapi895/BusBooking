# Standards Compliance Matrix

Scope: BusBooking Backend, Frontend, Deployment & Load-Test Suite · Branch: `dev` · Schema: Flyway `V1`–`V5` (schemas `public` and `audit`)

Status: `✅ Compliant` · `🟡 Partial` · `➖ N/A`

References: [ISO/IEC 25010:2023](https://iso25000.com/index.php/en/iso-25000-standards/iso-25010) · [OWASP API Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x00-header/) · [OWASP ASVS v4.0.3 (L1–L2)](https://owasp.org/www-project-application-security-verification-standard/) · [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html) · [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519) · [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725) · [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238) · [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110) · [OpenAPI 3](https://spec.openapis.org/oas/latest.html) · [ISTQB CT-PT](https://www.istqb.org/certifications/performance-testing) · [ISO/IEC 25023](https://www.iso.org/standard/35747.html)

## 1. ISO/IEC 25010:2023 (9/9)

| Characteristic | Status | Evidence |
|---|---|---|
| Functional Suitability | ✅ Compliant | JUnit tests (`src/test/java/com/example/busbooking/`), `*SmokeIT` live smoke tests, frontend unit tests (`frontend/app.test.cjs`) and browser tests. See [`verification-report.md`](verification-report.md) for recorded verification results. |
| Performance Efficiency | 🟡 Partial | SLOs in [`acceptance.yaml`](../../load-tests/config/acceptance.yaml) and [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md). The [historical baseline](../../load-tests/results/phase2-before-after.json) covers `919bcef`. The modular build still needs full acceptance and soak runs. |
| Compatibility | ✅ Compliant | REST/JSON API with an OpenAPI 3 operation inventory ([`openapi.json`](../openapi.json)); containerized stacks in `compose.yaml` & `deploy/`. |
| Interaction Capability | ✅ Compliant | Static UI (`frontend/`) covering search, seat holds (HTTP `Date` countdown sync), booking history/cancel, auth + TOTP 2FA, profile update, password change; WCAG 2.1 AA semantics (skip-link, landmarks, `aria-current`, modal ARIA + `role="alert"`, `aria-busy`, `aria-pressed`, `prefers-reduced-motion`, AA contrast); frontend tests in `frontend/app.test.cjs` and browser suites. |
| Reliability | ✅ Compliant | `Idempotency-Key` (`V3`), PostgreSQL GiST schedule exclusion (`V3`), durable email queue `notification_jobs` written in the business transaction and claimed with `FOR UPDATE SKIP LOCKED` + lease (`V4`), cancellation refund workflow (`V3`), seat holds `HELD -> CONFIRMED/EXPIRED` (`V3`); zero seat/revenue drift in oracle check. |
| Security | ✅ Compliant | `202` anti-enumeration registration, 15-min JWTs + 7-day refresh token rotation/reuse revocation (`V1`), per-user seat cap, 128-char Unicode password hashing, transactional audit trail in `audit.audit_log` (`V5`), mandatory TOTP for privileged `ADMIN` operations (`V1`), TLS/header hardening. |
| Maintainability | ✅ Compliant | Modular monolith of 8 Spring Modulith modules with published `api` packages and private `internal` packages; boundaries checked in CI (`ModularityTests`, `ArchitectureRulesTest`, `GateRejectsViolationsTest`); Ports & Adapters inside each module; 5 versioned Flyway migrations (V1–V5); decisions recorded in [`adr/`](adr/); diagrams in [`diagrams/`](diagrams/). |
| Flexibility | ✅ Compliant | Env-driven config (`.env.example`, `.env.docker.example`), pluggable `local`/`redis` rate-limit backend, Compose overlays (`deploy/compose.scale.yaml`, `deploy/compose.tls.yaml`), `render.yaml`, loopback Actuator port. |
| Safety | ➖ N/A | Web ticket reservation software; no physical or safety-critical actuation. |

## 2. OWASP API Security Top 10 (2023) (10/10)

| Category | Status | Evidence |
|---|---|---|
| API1: Broken Object Level Authorization | ✅ Compliant | Ownership checks in `BookingService` (`get`, `confirm`, `cancel`) → `403` (`ForbiddenOperationException`); verified in `TripBookingIntegrationTest`, `BookingServiceTest`. |
| API2: Broken Authentication | ✅ Compliant | HS256 JWT verified against DB state and `token_version` per request (`CurrentUserLoader`, `V1`), per-IP/per-account rate limits, 7-day opaque refresh token rotation + reuse revocation (`V1`), constant-time login comparison, `202` registration anti-enumeration. |
| API3: Broken Object Property Level Authorization | ✅ Compliant | DTOs reject unknown properties (`@JsonAnySetter rejectUnknown`, `additionalProperties = FALSE`); Jackson rejects enum ordinals (`fail-on-numbers-for-enums=true`); no API changes a user's role (`ADMIN` is granted outside the application). |
| API4: Unrestricted Resource Consumption | ✅ Compliant | `PageQuery` max size `100`, `AuthRateLimitFilter` on [seven authentication endpoints](../04-api-design.md#431-authentication) including `/api/auth/refresh`, `BookingAdmission` concurrency caps, Nginx `client_max_body_size 1m`. |
| API5: Broken Function Level Authorization | ✅ Compliant | Explicit method/path RBAC in `SecurityConfig` (`USER`, `ADMIN`), `/api/auth/2fa/**` for `ADMIN` enrollment and `/api/admin/**` for `ADMIN` after 2FA, fallback `anyRequest().denyAll()`; the route surface is frozen by `ApiSurfaceTest`. |
| API6: Unrestricted Access to Sensitive Business Flows | ✅ Compliant | Throttling on register, login, OTP verify/resend, password reset, refresh; `BookingService` caps active (`HELD` + `CONFIRMED`) seats per user per trip (`booking.max-seats-per-user-per-trip=10`) inside the locked trip transaction. |
| API7: Server Side Request Forgery (SSRF) | ➖ N/A | No endpoint accepts URLs or initiates outbound HTTP requests from user input. |
| API8: Security Misconfiguration | ✅ Compliant | Explicit origin-only CORS (wildcards rejected at startup); Swagger disabled by default; loopback Actuator (`show-details=never`); `CSP` in `nginx-app.conf` and `render.yaml`; other security headers (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`) configured across `SecurityConfig`, `nginx-app.conf` and `render.yaml`; TLS 1.2/1.3 AEAD, `ssl_session_tickets off`, HSTS `includeSubDomains`, ACME (`deploy/compose.tls.yaml`); loopback bind for DB, backend, Mailpit, and optional monitoring ports. |
| API9: Improper Inventory Management | ✅ Compliant | The [OpenAPI inventory](../openapi.json) covers all 43 operations checked by `ApiSurfaceTest`. [OpenApiConsoleContractTest](../../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) compares the published document with Springdoc and checks [required authentication response fields](../04-api-design.md#45-openapi-swagger) and pagination headers. |
| API10: Unsafe Consumption of APIs | ➖ N/A | Communicates only with configured PostgreSQL, Redis, and SMTP services; no third-party REST APIs consumed. |

## 3. OWASP ASVS v4.0.3 (Levels 1–2) (14/14)

| Chapter | Status | Evidence |
|---|---|---|
| V1: Architecture, Design & Threat Modeling | ✅ Compliant | Modular monolith with Ports & Adapters inside each module; `ApplicationModules.verify()` and ArchUnit rules (no persistence types in contracts, SQL only on a module's own tables, no nested business transactions, audit outcome exception in ADR-006) run in CI; decisions in [`adr/`](adr/). |
| V2: Authentication | ✅ Compliant | `$sha256-bcrypt$` hashing (`BCryptPasswordHasher`), dummy-hash timing equalization on login, `202` anti-enumeration (`AuthService`, `SmtpEmailVerificationSender`), 6-digit HMAC OTPs (10-min TTL, 5 attempts), mandatory RFC 6238 TOTP for privileged `ADMIN` operations (`V1`). |
| V3: Session Management | ✅ Compliant | 15-min HS256 JWTs + 7-day opaque refresh tokens (`V1`); logout, password change, and reset increment `users.token_version` (`V1`) and revoke all `refresh_tokens`; rotated refresh token reuse revokes all user sessions (`AuthServiceTest`, `JwtAuthIntegrationTest`). |
| V4: Access Control | ✅ Compliant | `CurrentUserLoader` checks active status, verification state, role, and `token_version` per request; deny-by-default `SecurityConfig` and `BookingService` ownership checks. |
| V5: Validation, Sanitization & Encoding | ✅ Compliant | `AuthFieldValidator`, `AuthInputPolicy`, Bean Validation on DTOs, `@JsonAnySetter` unknown-field rejection, parameterized SQL/JPA queries. |
| V6: Stored Cryptography | ✅ Compliant | `SecureRandom` for OTPs/refresh tokens/TOTP seeds; SHA-256 + BCrypt for passwords; HMAC-SHA256 for OTP digests; SHA-256 for refresh tokens; AES-256-GCM (`PayloadCipher`) for queued email payloads and TOTP secrets at rest. |
| V7: Error Handling & Logging | ✅ Compliant | `JdbcAuditRecorder.record` commits events with business changes, including denials for token reuse and invalid reset codes. `recordOutcome` uses a separate transaction for login denials and invalid refresh tokens. The separate runtime role can read and append only. Triggers block updates, truncation and deletion of events up to 90 days old. See [ADR-006](adr/ADR-006-audit-schema.md) for operational log limitations. |
| V8: Data Protection | ✅ Compliant | `Cache-Control: no-store` on auth responses; `toString()` redaction on auth commands/DTOs/`JwtProperties`; PostgreSQL `logServerErrorDetail=false`. |
| V9: Communication | ✅ Compliant | TLS 1.2/1.3 AEAD, `ssl_session_tickets off`, HSTS `includeSubDomains` (`deploy/nginx/nginx-tls.conf`); SMTP STARTTLS required by default (`spring.mail.properties.mail.smtp.starttls.*=true`). |
| V10: Malicious Code | ✅ Compliant | Pinned base images (`eclipse-temurin:21-jre`, `postgres:16`, `nginx:1.27-alpine`, `grafana/grafana:11.2.0`, `prom/prometheus:v2.54.1`); non-root `USER app` in `Dockerfile`. |
| V11: Business Logic | ✅ Compliant | `Idempotency-Key` (`V3`), atomic `UPDATE ... RETURNING` seat reservation, `BookingAdmission`, GiST overlap exclusion (`V3`), seat-hold expiration (`V3`), per-user seat cap, refund state machine (`V3`). |
| V12: Files & Resources | ➖ N/A | No file upload or user-supplied file serving. |
| V13: API & Web Service | ✅ Compliant | `415 Unsupported Media Type` on non-JSON bodies, explicit CORS, `client_max_body_size 1m`, `AuthRateLimitFilter`, [OpenAPI operation inventory](../openapi.json). |
| V14: Configuration | ✅ Compliant | Swagger off by default, Actuator on `127.0.0.1:8081`, startup fail-fast validation on missing/weak `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, missing separate migration credentials outside `dev`/`test`, or wildcard CORS. |

## 4. NIST SP 800-63B (7/9)

| Requirement | Status | Evidence |
|---|---|---|
| Minimum length (≥ 8 chars, no composition rules) | 🟡 Partial | `AuthInputPolicy.registrationPassword` enforces 8–128 Unicode code points, including at least one uppercase A–Z letter and one special character. The mandatory character composition rules differ from the referenced NIST recommendation. |
| Long password support (≥ 64 chars, no truncation) | ✅ Compliant | Up to 128 Unicode code points (`AuthInputPolicy.MAX_PASSWORD_CODE_POINTS`) via `$sha256-bcrypt$` pre-hash (`BCryptPasswordHasher`, `BCryptPasswordHasherTest`). |
| Common password blocklist | ✅ Compliant | Case-insensitive blocklist (`AuthInputPolicy.COMMON_PASSWORDS`) enforced on register, change, and reset (`AuthInputPolicyTest`). |
| Salted slow KDF | ✅ Compliant | Salted BCrypt (cost 10) with SHA-256 pre-hash (`BCryptPasswordHasher`). |
| Authentication throttling | ✅ Compliant | Separate counters per IP and endpoint for login, OTP verification, refresh and other authentication requests (`AuthRateLimitFilter`). Login and password changes also have per-account limits (`AuthController`, `UserController`). |
| No arbitrary password expiration | ✅ Compliant | No forced periodic password rotation. |
| Out-of-band OTP controls | ✅ Compliant | 6-digit `SecureRandom` codes, 10-min TTL, max 5 attempts, HMAC-SHA256 digests with constant-time compare (`EmailVerificationRepositoryAdapter`, `PasswordResetRepositoryAdapter`). |
| MFA (AAL2) for privileged accounts | 🟡 Partial | `ADMIN` must enroll in TOTP and sign in again to access privileged APIs. `GUEST` and `USER` cannot use these privileges. TOTP uses six digits, 30-second steps, a ±1 step window, AES-256-GCM storage and a `totp_last_step` replay guard. [Recovery requires an operator](../06-running-guide.md#69-quản-trị-tài-khoản-admin). |
| Session timeouts & TLS transport | ✅ Compliant | 15-min access token + 7-day absolute refresh expiry (`V1`) with revocation on logout/reset; TLS 1.2/1.3 + HSTS (`deploy/compose.tls.yaml`). |

## 5. RFC 7519, RFC 8725, RFC 6238 & RFC 9110 (8/8)

| Requirement | Status | Evidence |
|---|---|---|
| Algorithm pinning (RFC 8725) | ✅ Compliant | `JwtService` restricts JJWT parser strictly to `HS256` (rejects `alg=none` and other algorithms). |
| Signing key entropy (RFC 7518 / 8725) | ✅ Compliant | `JwtProperties.validatedSigningKey` requires Base64 key decoding to ≥ 32 bytes (256 bits) at startup (`JwtPropertiesTest`). |
| Claim validation (RFC 7519) | ✅ Compliant | `JwtService.verify` validates `iss`, positive numeric `sub`, `iat <= now`, and strict `now < exp` (0 clock skew). |
| Minimal JWT payload (RFC 8725) | ✅ Compliant | Claims restricted to `sub`, `iss`, `iat`, `exp`, `ver` (`JwtServiceTest.issuesOnlyIdentityAndRequiredClaimsWithTtlInSeconds`). |
| Short TTL & revocation (RFC 8725) | ✅ Compliant | 15-min default JWT (`jwt.expiration-ms=900000`), `ver` checked against `users.token_version` (`V1`), 7-day rotatable opaque refresh tokens (`V1`, `POST /api/auth/refresh`). |
| Audience `aud` (RFC 7519 / 8725) | ➖ N/A | Single service acts as both issuer and sole resource server. |
| TOTP (RFC 6238) | ✅ Compliant | `Rfc6238TotpProvider` (HMAC-SHA1, 6 digits, 30s step, ±1 window) + atomic `totp_last_step` replay check; verified against Appendix B vectors in `TotpServiceTest`. |
| HTTP semantics & caching (RFC 9110) | ✅ Compliant | Semantic status codes (`200`/`201`/`202`/`204`/`400`/`401`/`403`/`409`/`429`/`503`), `Retry-After` on `429`/`503`, `Date` exposed in CORS, `409` on `Idempotency-Key` payload conflict, `Cache-Control: no-store` on auth responses (`AuthController`). |

## 6. ISTQB CT-PT & ISO/IEC 25023 (4/4)

| Requirement | Status | Evidence |
|---|---|---|
| Workload taxonomy (ISTQB CT-PT) | ✅ Compliant | Smoke, load (`read`/`write`/`mixed`), spike, recovery, and soak profiles in [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md) & `load-tests/scripts/`. |
| Latency & error-rate SLOs (ISO/IEC 25023) | ✅ Compliant | `acceptance.yaml` gates: read p95 ≤ 300 ms, write p95 ≤ 500 ms, unexpected error rate ≤ 0.1%. |
| Resource & scaling metrics (ISO/IEC 25023) | ✅ Compliant | Prometheus + Grafana + `postgres-exporter` track Hikari pending threads, endpoint p95/p99, `log_lock_waits`; see [test procedures](../../load-tests/README.md) for 1-vs-3 soak and 1-vs-2 hotspot scaling. |
| CI automation | ✅ Compliant | [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) runs Maven verify (PostgreSQL/Redis), `frontend/app.test.cjs`, `load-tests/tests/`, Docker build, and Compose check. |

## 7. Remaining Verification

| # | Action | Standard | Priority |
|---:|---|---|---|
| 1 | Verify the complete `ADMIN` enrollment and recovery process against the applicable assurance requirements. | NIST SP 800-63B (AAL2), ASVS V2 | High |
| 2 | Run the load-test acceptance and soak suites on the modular-monolith build (`V1`–`V5`) to confirm the SLOs end to end. | ISO/IEC 25010 (Performance Efficiency) | Medium |
