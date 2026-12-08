# Standards Compliance Matrix

| Scope | Baseline | Schema Version | Assessment Method |
|---|---|---|---|
| BusBooking Backend, Deployment & Load-Test Suite | Branch `dev` (Phase 2 & Security Hardening) | Flyway `V1`–`V29` | Source inspection, automated unit/integration tests, and deployment configs |

> [!NOTE]
> Each control below maps a formal standard requirement to its current compliance state and verifiable artifacts in the repository (source files, migrations, deployment manifests, or test suites).

### Compliance Status Legend

| Status | Definition |
|---|---|
| **✅ Compliant** | Requirement is implemented and verified through automated tests or deployment configuration. |
| **🟡 Partial** | Core controls are implemented; remaining scope or runtime verification constraints are explicitly documented. |
| **➖ N/A** | Requirement does not apply to this system's architecture or trust boundary, with rationale provided. |

## Reference Standards

| Badge | Standard | Scope | Official Reference |
|---|---|---|---|
| [![ISO/IEC 25010](https://img.shields.io/badge/ISO%2FIEC-25010%3A2023-003366?style=flat-square)](https://iso25000.com/index.php/en/iso-25000-standards/iso-25010) | **ISO/IEC 25010:2023** | System and software product quality model (9 characteristics) | [ISO/IEC 25010](https://iso25000.com/index.php/en/iso-25000-standards/iso-25010) |
| [![OWASP API Top 10](https://img.shields.io/badge/OWASP-API%20Top%2010%20(2023)-000000?style=flat-square&logo=owasp&logoColor=white)](https://owasp.org/API-Security/editions/2023/en/0x00-header/) | **OWASP API Security Top 10 (2023)** | API authorization, authentication, rate limiting, and deployment hardening (`API1`–`API10`) | [OWASP API Security 2023](https://owasp.org/API-Security/editions/2023/en/0x00-header/) |
| [![OWASP ASVS](https://img.shields.io/badge/OWASP-ASVS%20v4.0.3%20L1--L2-000000?style=flat-square&logo=owasp&logoColor=white)](https://owasp.org/www-project-application-security-verification-standard/) | **OWASP ASVS v4.0.3 (Levels 1–2)** | Application security verification chapters (`V1`–`V14`) | [OWASP ASVS](https://owasp.org/www-project-application-security-verification-standard/) |
| [![NIST SP 800-63B](https://img.shields.io/badge/NIST-SP%20800--63B-112E51?style=flat-square)](https://pages.nist.gov/800-63-3/sp800-63b.html) | **NIST SP 800-63B** | Memorized secrets, out-of-band OTPs, throttling, MFA (AAL2), and session lifecycle | [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html) |
| [![JWT RFC 7519 & 8725](https://img.shields.io/badge/IETF-RFC%207519%20%2F%208725-000000?style=flat-square&logo=jsonwebtokens&logoColor=white)](https://datatracker.ietf.org/doc/html/rfc8725) | **RFC 7519 & RFC 8725** | JSON Web Token (JWT) format and security best current practices | [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519) · [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725) |
| [![TOTP RFC 6238](https://img.shields.io/badge/IETF-RFC%206238%20TOTP-0F4C81?style=flat-square)](https://datatracker.ietf.org/doc/html/rfc6238) | **RFC 6238** | Time-Based One-Time Password (TOTP) algorithm for privileged accounts | [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238) |
| [![OpenAPI 3 & RFC 9110](https://img.shields.io/badge/OpenAPI-3.x%20%2F%20RFC%209110-6BA539?style=flat-square&logo=openapiinitiative&logoColor=white)](https://spec.openapis.org/oas/latest.html) | **RFC 9110 & OpenAPI 3** | HTTP semantics, status codes, caching directives, and API specification | [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110) · [OpenAPI 3](https://spec.openapis.org/oas/latest.html) |
| [![ISTQB CT-PT & ISO 25023](https://img.shields.io/badge/ISTQB-CT--PT%20%2F%20ISO%2025023-2E7D32?style=flat-square)](https://www.istqb.org/certifications/performance-testing) | **ISTQB CT-PT & ISO/IEC 25023** | Performance testing taxonomy, time-behavior/resource/capacity metrics, and error budgets | [ISTQB CT-PT](https://www.istqb.org/certifications/performance-testing) · [ISO/IEC 25023](https://www.iso.org/standard/35747.html) |

---

## 1. ISO/IEC 25010:2023 — Software Quality Model (9/9)

| Characteristic | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| Functional Suitability | Core booking, catalog, authentication, seat-hold, and refund workflows behave accurately under normal and concurrent execution. | ✅ Compliant | • 332 default JUnit tests (unit & PostgreSQL integration suites in `src/test/java/com/example/busbooking/`)<br>• 3 live HTTP/SMTP smoke tests (`*IT`)<br>• 24 frontend tests in `frontend/app.test.cjs` |
| Performance Efficiency | Latency, throughput, and database resource usage meet defined SLOs under read, write, mixed, hotspot, and soak workloads. | 🟡 Partial | • SLOs and load profiles in [`acceptance.yaml`](../../load-tests/config/acceptance.yaml) & [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md)<br>• Before/after benchmarks in [`phase2-before-after.json`](../../load-tests/results/phase2-before-after.json)<br>• 1-vs-3 backend 30-min soak data in [`load-tests/results/soak/`](../../load-tests/results/soak/)<br>• Pending fresh acceptance run after `V28`–`V29` auth changes |
| Compatibility | System exposes standard HTTP/JSON interfaces, machine-readable API contracts, and runs consistently across containerized environments. | ✅ Compliant | • REST/JSON API with OpenAPI 3 spec in [`openapi.json`](../openapi.json) via springdoc<br>• Reproducible containerized stacks in `compose.yaml` & `deploy/` |
| Interaction Capability | User interface supports core booking and account flows with clear feedback and error states. | ✅ Compliant | • Responsive UI in `frontend/` covering trip search, seat holds with HTTP `Date` countdown sync, booking history/cancellation, auth with optional TOTP 2FA, profile update, and password change<br>• WCAG 2.1 AA semantics: skip-link, `nav[aria-label]`, `aria-current="page"`, modal `aria-labelledby`/`aria-describedby` + inline `role="alert"`, `aria-busy` loading state, `aria-pressed` password toggles, `prefers-reduced-motion`, and AA color contrast<br>• Verified by 24 automated tests in `frontend/app.test.cjs` |
| Reliability | System preserves seat/financial invariants under retries, concurrency, schedule overlaps, and transient SMTP failures. | ✅ Compliant | • Transactional `Idempotency-Key` (`V17`)<br>• PostgreSQL GiST vehicle schedule exclusion (`V18`)<br>• Transactional OTP outbox with `FOR UPDATE SKIP LOCKED` (`V19`)<br>• Trip cancellation refund workflow (`V25`) & seat holds `HELD -> CONFIRMED/EXPIRED` (`V26`)<br>• Zero seat/revenue drift verified by load-test oracle |
| Security | Confidentiality, integrity, authentication, authorization, auditability, and transport hardening protect user and administrative operations. | ✅ Compliant | • Anti-enumeration registration (`202` + duplicate notice)<br>• 15-min JWTs + 7-day refresh rotation/reuse revocation (`V28`)<br>• Per-user seat cap & 128-char Unicode password hashing<br>• Centralized audit logging (Loki/Promtail + 90-day files)<br>• RFC 6238 TOTP 2FA for `ADMIN`/`SUPER_ADMIN` (`V29`) & TLS/header hardening |
| Maintainability | Codebase enforces clear architectural boundaries, versioned schema evolution, and up-to-date design documentation. | ✅ Compliant | • Layered + Ports & Adapters (`api` -> `business` -> `business/port` <- `data`/`security`/`notification`)<br>• 29 sequential Flyway migrations (`V1`–`V29`)<br>• Architecture, ERD, and sequence diagrams in [`diagrams/`](../diagrams/) |
| Flexibility | Application adapts across local dev, scaled Docker, and cloud deployments via externalized configuration without code changes. | ✅ Compliant | • Env-driven config (`.env.example`, `.env.docker.example`)<br>• Pluggable `local`/`redis` rate-limit backends<br>• Compose overlays (`deploy/compose.scale.yaml`, `deploy/compose.tls.yaml`) & `render.yaml`<br>• Loopback-only Actuator management port |
| Safety | System avoids operational hazards that could endanger human life, physical health, or the physical environment. | ➖ N/A | • Web-based ticket reservation software; no physical actuation, medical, or safety-critical control scope |

---

## 2. OWASP API Security Top 10 (2023) (10/10)

| ID & Category | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| API1: Broken Object Level Authorization | Every object-level read or mutation verifies that the authenticated principal owns the target resource or holds an explicit administrative role. | ✅ Compliant | • Ownership checks in `BookingService` (`get`, `confirm`, `cancel`) raising `ForbiddenOperationException` (`403`)<br>• Verified in `TripBookingIntegrationTest` & `BookingServiceTest` |
| API2: Broken Authentication | Authentication endpoints resist credential stuffing, token forgery, stale sessions, and account enumeration. | ✅ Compliant | • HS256 JWTs verified against DB state and `token_version` per request (`CurrentUserLoader`, `V23`)<br>• Per-IP and per-account rate limits<br>• Opaque 7-day refresh tokens with single-use rotation & reuse revocation (`V28`)<br>• Constant-time login comparison & `202` anti-enumeration on registration |
| API3: Broken Object Property Level Authorization | APIs reject unexpected/privileged fields on input and never expose internal fields (such as password hashes or secrets) on output. | ✅ Compliant | • Request DTOs reject unknown fields via `@JsonAnySetter rejectUnknown` & `additionalProperties = FALSE`<br>• Jackson rejects enum ordinals (`fail-on-numbers-for-enums=true`)<br>• Role changes isolated to `SUPER_ADMIN` endpoint |
| API4: Unrestricted Resource Consumption | Endpoints bound query sizes, request payload sizes, concurrency, and authentication request rates. | ✅ Compliant | • `PageQuery` caps page size at 100 rows<br>• `AuthRateLimitFilter` throttles all public auth endpoints (including `/api/auth/refresh`)<br>• `BookingAdmission` bounds concurrent booking transactions<br>• Nginx enforces `client_max_body_size 1m` |
| API5: Broken Function Level Authorization | Administrative and privileged endpoints enforce explicit role checks with a deny-by-default fallback. | ✅ Compliant | • Method + path rules in `SecurityConfig` (`USER`, `ADMIN`, `SUPER_ADMIN`)<br>• `/api/auth/2fa/**` restricted to `ADMIN`/`SUPER_ADMIN`<br>• `/api/admin/users/{userId}/role` restricted to `SUPER_ADMIN`<br>• Default fallback `anyRequest().denyAll()` |
| API6: Unrestricted Access to Sensitive Business Flows | Automated abuse of high-value workflows (auth, OTP, seat reservation) is throttled and bounded. | ✅ Compliant | • Rate limits on register, login, OTP verify/resend, password reset, and refresh<br>• `BookingService` caps active (`HELD` + `CONFIRMED`) seats per account per trip (`booking.max-seats-per-user-per-trip=10`) inside the locked trip transaction |
| API7: Server Side Request Forgery (SSRF) | Server must not fetch or connect to arbitrary user-supplied URLs. | ➖ N/A | • No endpoint accepts a URL or initiates outbound HTTP requests from user input |
| API8: Security Misconfiguration | Defaults disable unnecessary surfaces, enforce strict CORS/TLS/headers, and bind internal services to loopback. | ✅ Compliant | • Explicit origin-only CORS (wildcards rejected at startup); Swagger disabled by default<br>• Actuator on loopback port with `show-details=never`<br>• `CSP`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy` across `SecurityConfig`, `nginx-app.conf`, and `render.yaml`<br>• TLS 1.2/1.3 AEAD ciphers, `ssl_session_tickets off`, HSTS `includeSubDomains`, and Certbot ACME renewal (`--profile acme`) in `deploy/compose.tls.yaml`<br>• DB, backend, Mailpit, and Loki bound to `127.0.0.1` |
| API9: Improper Inventory Management | API surface is explicitly documented and kept synchronized with live routes, excluding internal endpoints. | ✅ Compliant | • OpenAPI 3 spec generated by springdoc and synced in [`openapi.json`](../openapi.json)<br>• Covers all public, user, admin, refresh, and 2FA endpoints; excludes `/error` |
| API10: Unsafe Consumption of APIs | Data consumed from third-party APIs must be validated and sandboxed. | ➖ N/A | • Communicates only with internal/configured PostgreSQL, Redis, and SMTP services<br>• No third-party REST APIs consumed |

---

## 3. OWASP ASVS v4.0.3 (Levels 1–2) — Chapters V1–V14 (14/14)

| Chapter | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| V1: Architecture, Design & Threat Modeling | Security controls are separated from business logic with clear trust boundaries and no infrastructure leaks into domain/business layers. | ✅ Compliant | • Layered + Ports & Adapters (`api` -> `business` -> `business/port` <- `data`/`security`/`notification`)<br>• Bytecode constant-pool check verifies 0 infrastructure imports in business classes |
| V2: Authentication | Credentials, OTPs, MFA, and recovery flows enforce strong hashing, anti-enumeration, throttling, and replay resistance. | ✅ Compliant | • `$sha256-bcrypt$` password hashing (`BCryptPasswordHasher`) & dummy-hash timing equalization on login<br>• `202` anti-enumeration on registration (`AuthService`, `SmtpEmailVerificationSender`), resend, and forgot-password<br>• 6-digit HMAC OTPs (10-min TTL, 5 attempts) & RFC 6238 TOTP 2FA for `ADMIN`/`SUPER_ADMIN` (`V29`) |
| V3: Session Management | Sessions use short-lived tokens, single-use refresh rotation, reuse detection, and immediate revocation on logout or credential change. | ✅ Compliant | • Stateless 15-min HS256 JWTs + 7-day opaque refresh tokens (`V28`)<br>• `logout`, password change, and password reset increment `users.token_version` (`V23`) and revoke all `refresh_tokens`<br>• Rotated refresh token reuse revokes the entire user session set (`AuthServiceTest`, `JwtAuthIntegrationTest`) |
| V4: Access Control | Server enforces function- and object-level authorization against live database state on every request. | ✅ Compliant | • `CurrentUserLoader` validates active status, verification state, role, and `token_version` per request<br>• Deny-by-default `SecurityConfig` and object ownership checks in `BookingService` |
| V5: Validation, Sanitization & Encoding | All untrusted inputs are normalized, type-checked, and length-bounded before persistence or business logic. | ✅ Compliant | • `AuthFieldValidator`, `AuthInputPolicy`, and Bean Validation annotations on DTOs<br>• Strict `@JsonAnySetter` unknown-field rejection & parameterized SQL/JPA queries |
| V6: Stored Cryptography | Secrets, tokens, OTPs, and TOTP seeds are protected using vetted algorithms and cryptographically secure randomness. | ✅ Compliant | • `SecureRandom` for OTPs, refresh tokens, and TOTP seeds<br>• SHA-256 + BCrypt for passwords; HMAC-SHA256 for OTP digests; SHA-256 for refresh tokens<br>• AES-256-GCM (`VerificationPayloadCipher`) for outbox OTP payloads and TOTP secrets at rest |
| V7: Error Handling & Logging | Errors hide internal state; security events are logged without secrets/PII into centralized storage with retention. | ✅ Compliant | • Sanitized error payloads (`GlobalExceptionHandler`, `ApiErrorWriter`, `server.error.include-*=never`)<br>• `security.audit` & `RoleChangeAudit` log user IDs or 12-char SHA-256 email prefixes<br>• `logback-spring.xml` daily `.gz` files (90-day retention) shipped via Promtail to Loki (30-day retention) |
| V8: Data Protection | Sensitive responses are non-cacheable and credentials/tokens are redacted from logs and error details. | ✅ Compliant | • `Cache-Control: no-store` on all authentication responses<br>• `toString()` redaction on auth commands, DTOs, and `JwtProperties`<br>• PostgreSQL `logServerErrorDetail=false` prevents row/hash leaks in DB logs |
| V9: Communication | Network traffic carrying credentials or tokens is encrypted with modern TLS and authenticated SMTP transport. | ✅ Compliant | • TLS 1.2/1.3 with AEAD ciphers, `ssl_session_tickets off`, and HSTS `includeSubDomains` (`deploy/nginx/nginx-tls.conf`)<br>• SMTP STARTTLS enabled and required by default (`spring.mail.properties.mail.smtp.starttls.*=true`) |
| V10: Malicious Code | Build and runtime artifacts avoid unverified dependencies and run with least privilege. | ✅ Compliant | • Pinned Docker base images (`eclipse-temurin:21-jre`, `postgres:16`, `nginx:1.27-alpine`, `grafana/loki:3.2.1`)<br>• Non-root runtime `USER app` in `Dockerfile` |
| V11: Business Logic | Critical multi-step workflows resist race conditions, double spending, duplicate bookings, and inventory hoarding. | ✅ Compliant | • Transactional `Idempotency-Key` (`V17`), atomic `UPDATE ... RETURNING` seat deduction, and `BookingAdmission`<br>• GiST schedule overlap exclusion (`V18`), seat-hold expiration (`V26`), per-user seat cap, and refund state machine (`V25`) |
| V12: Files & Resources | File upload validation, storage isolation, and safe download handling. | ➖ N/A | • API does not accept file uploads or serve user-supplied files |
| V13: API & Web Service | REST endpoints enforce strict content types, explicit CORS, payload limits, rate limiting, and schema alignment. | ✅ Compliant | • `415 Unsupported Media Type` for non-JSON requests; explicit origin-only CORS<br>• `client_max_body_size 1m`, `AuthRateLimitFilter`, and synced [`openapi.json`](../openapi.json) |
| V14: Configuration | Production defaults disable debug/doc surfaces, bind admin ports to loopback, and fail fast on missing/weak secrets. | ✅ Compliant | • Swagger disabled by default; Actuator on loopback port (`127.0.0.1:8081`)<br>• Startup validation rejects missing/weak `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, or wildcard CORS |

---

## 4. NIST SP 800-63B — Authentication & Lifecycle (9/9)

| Requirement | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| Minimum Length & Composition | Require at least 8 characters without imposing arbitrary character-class composition rules. | ✅ Compliant | • `AuthInputPolicy.registrationPassword` enforces >= 8 Unicode code points<br>• No mandatory uppercase/symbol composition rules |
| Long Password Support | Accept at least 64 characters, including multi-byte Unicode, without silent truncation. | ✅ Compliant | • Supports up to 128 Unicode code points (`AuthInputPolicy.MAX_PASSWORD_CODE_POINTS`)<br>• Avoids BCrypt 72-byte truncation via `$sha256-bcrypt$` pre-hashing (`BCryptPasswordHasher`, `BCryptPasswordHasherTest`) |
| Common Password Blocklist | Reject commonly used, easily guessed passwords during registration, password change, and reset. | ✅ Compliant | • Case-insensitive blocklist in `AuthInputPolicy.COMMON_PASSWORDS` applied on register, change, and reset<br>• Verified in `AuthInputPolicyTest` |
| Salted Slow Key Derivation | Store memorized secrets using an approved salted, computationally expensive hash function. | ✅ Compliant | • Salted BCrypt (cost 10) with SHA-256 pre-hash (`BCryptPasswordHasher`) |
| Rate Limiting (Throttling) | Limit consecutive failed authentication attempts to mitigate online guessing attacks. | ✅ Compliant | • Per-IP and per-account limits (`AUTH_RATE_LOGIN_ACCOUNT_LIMIT`)<br>• Applied across login, password change, OTP verification, and refresh (`AuthRateLimitFilter`, `AuthController`) |
| No Arbitrary Password Expiration | Do not force periodic password rotation without evidence of compromise. | ✅ Compliant | • No scheduled password expiration mechanism |
| Out-of-Band OTP Controls | Verification and reset codes must be random, short-lived, single-use, attempt-limited, and stored hashed. | ✅ Compliant | • 6-digit `SecureRandom` codes, 10-minute TTL, max 5 failed attempts<br>• Stored as HMAC-SHA256 digests with constant-time comparison (`EmailVerificationRepositoryAdapter`, `PasswordResetRepositoryAdapter`) |
| Multi-Factor Authentication (AAL2) | Support cryptographic second-factor authentication for privileged administrative accounts. | ✅ Compliant | • RFC 6238 TOTP (6 digits, 30s period, ±1 step window) for `ADMIN`/`SUPER_ADMIN` (`V29`, `Rfc6238TotpProvider`, `TotpService`)<br>• Secrets encrypted at rest with AES-256-GCM; atomic `totp_last_step` replay protection<br>• Endpoints `/api/auth/2fa/{setup,enable,disable}`; verified against RFC 6238 test vectors in `TotpServiceTest` |
| Session Timeouts & Authenticated Transport | Bound session lifetimes, support server-side revocation, and protect authenticators over TLS. | ✅ Compliant | • 15-min access token + 7-day absolute refresh token expiry (`V28`) with immediate revocation on logout/password reset<br>• TLS 1.2/1.3 + HSTS in `deploy/compose.tls.yaml` |

---

## 5. JWT (RFC 7519, RFC 8725), TOTP (RFC 6238) & HTTP (RFC 9110)

| Requirement | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| Explicit Algorithm Pinning (RFC 8725) | Reject `alg=none` and restrict verification strictly to the configured signing algorithm. | ✅ Compliant | • `JwtService` removes all JJWT algorithms except `HS256` from the parser registry |
| Signing Key Strength (RFC 7518 / 8725) | Enforce sufficient symmetric key entropy and fail fast on invalid configuration. | ✅ Compliant | • `JwtProperties.validatedSigningKey` requires valid Base64 decoding to >= 32 bytes (256 bits) at startup<br>• Verified in `JwtPropertiesTest` |
| Standard Claim Validation (RFC 7519) | Validate `iss`, `sub`, `iat`, and `exp` with zero clock-skew tolerance on expiry boundaries. | ✅ Compliant | • `JwtService.verify` enforces `requireIssuer`, positive numeric `sub`, `iat <= now`, and strict `now < exp` |
| Minimal Payload / No Sensitive Claims (RFC 8725) | Avoid embedding PII, credentials, or stale privilege snapshots in unencrypted JWT payloads. | ✅ Compliant | • Payload restricted strictly to `sub`, `iss`, `iat`, `exp`, `ver`<br>• Verified in `JwtServiceTest.issuesOnlyIdentityAndRequiredClaimsWithTtlInSeconds` |
| Token Revocation & Short Lifetime (RFC 8725) | Keep access token TTL short and support immediate server-side revocation with rotatable refresh tokens. | ✅ Compliant | • Access token default TTL: 15 minutes (`jwt.expiration-ms=900000`)<br>• `ver` claim checked against `users.token_version` (`V23`)<br>• 7-day opaque refresh tokens (`V28`, `POST /api/auth/refresh`) with single-use rotation and reuse revocation |
| Audience Claim `aud` (RFC 7519 / 8725) | Validate `aud` when tokens are issued for multiple distinct resource servers. | ➖ N/A | • Single service acts as both token issuer and sole resource server |
| TOTP Compliance (RFC 6238) | Implement HMAC-SHA1 6-digit TOTP with 30-second steps, bounded clock drift, and single-use replay protection. | ✅ Compliant | • `Rfc6238TotpProvider` implements RFC 6238 (6 digits, 30s period, ±1 step window) + atomic `totp_last_step` check<br>• Verified against official RFC 6238 Appendix B test vectors in `TotpServiceTest` |
| HTTP Semantics, Idempotency & Cache Control (RFC 9110) | Return accurate HTTP status codes, `Retry-After` on throttling/shedding, `Date` for clock sync, and `no-store` on auth responses. | ✅ Compliant | • Semantic status codes (`200`/`201`/`202`/`204`/`400`/`401`/`403`/`409`/`429`/`503`)<br>• `Retry-After` on `429`/`503`, `Date` exposed in CORS, `409` on `Idempotency-Key` body mismatch<br>• `Cache-Control: no-store` on all authentication responses (`AuthController`) |

---

## 6. Performance Testing Standards (ISTQB CT-PT & ISO/IEC 25023)

| Requirement | Criterion Description | Status | Implementation & Verification Evidence |
|---|---|---|---|
| Performance Test Classification (ISTQB CT-PT) | Organize load tests into distinct operational profiles (smoke, load/read/write/mixed, spike, recovery, soak). | ✅ Compliant | • Profiles documented in [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md)<br>• Executable scripts under `load-tests/scripts/` |
| Time-Behavior & Error-Rate Thresholds (ISO/IEC 25023) | Define explicit quantitative pass/fail gates for tail latency percentiles and unexpected error rates. | ✅ Compliant | • `acceptance.yaml` gates: read p95 <= 300 ms, write p95 <= 500 ms<br>• Unexpected error rate <= 0.1% |
| Resource Utilization & Capacity Scaling (ISO/IEC 25023) | Measure connection-pool saturation, DB lock contention, and horizontal scaling behavior under sustained load. | ✅ Compliant | • Prometheus + Grafana + `postgres-exporter` track Hikari pending threads, endpoint p95/p99, and `log_lock_waits`<br>• 1-vs-3 backend 30-min soak & 1-vs-2 hotspot scaling documented in [`results.md`](results.md) |
| Automated Verification in CI | Execute backend tests (PostgreSQL, Redis), frontend tests, load-harness unit tests, and container validation automatically on changes. | ✅ Compliant | • [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) runs Maven verify, `frontend/app.test.cjs`, `load-tests/tests/`, Docker build, and Compose validation |

---

## 7. Remaining Operational Verification

All security and standards controls in Sections 2–5 are implemented. One operational verification step remains for an environment with Docker and PostgreSQL running:

| # | Action | Related Standard | Priority |
|---:|---|---|---|
| 1 | Run the full integration suite (`./mvnw verify`) and load-test acceptance suite against PostgreSQL/Redis to validate migrations `V28`–`V29` and post-hardening performance SLOs. | ISO/IEC 25010 (Performance Efficiency) | Medium |
