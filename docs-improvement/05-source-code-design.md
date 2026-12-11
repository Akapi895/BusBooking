# 5. Source Code Design — current two-role model

## Backend modules

| Package | Implementation |
|---|---|
| api/controller | Public/Auth/User controllers; ADMIN catalogue/trip/booking controllers; booking admission |
| api/dto, mapper, validation | HTTP contracts, explicit mapping, AuthField validation, unknown-field rejection |
| business/service | Auth/User/OTP/PasswordReset/Totp/BootstrapAdmin; Booking/Trip/Catalogue use cases |
| business/port | Repository, password/token/TOTP and notification interfaces |
| domain | Models, USER/ADMIN RoleName, booking/trip/status enums, business exceptions |
| data | JPA entities/repositories plus JDBC adapters for atomic updates and queues |
| security | JWT validation, current user lookup, BCrypt compatibility/prehash, TOTP, local/Redis limiters |
| notification | SMTP adapters and scheduled outbox/notice workers |
| config | Auth, User, BootstrapAdmin properties, timezone, OpenAPI configuration |

Role-granting controller/service/repository/DTO/event implementation đã được gỡ. `BootstrapAdminService` chỉ provision account mới qua operator opt-in; không promote USER, reset password hoặc reactivate account tồn tại. `BootstrapAdminProperties` từ chối default/prod/mixed profiles khi bật.

## Critical services

- `BookingService.create`: validate, idempotency, atomic reserve, departure recheck, user cap, price snapshot, HELD expiry trong transaction.
- `confirm`: booking lock, ownership, expiry và current trip validation; repeated confirm idempotent.
- `cancel`: ownership, cutoff/state/capacity, restore seats cùng transaction.
- `adminPage`: validates bounds/IDs, filtered list/count trong REPEATABLE_READ; controller giữ array response và thêm X-Page headers.
- `TripService`: catalogue eligibility, vehicle exclusion, booked itinerary restrictions, cancellation/refund queue và lifecycle job.
- `TotpService`: ADMIN-only status/setup/enable/disable; atomic setup từ chối factor đang bật; enable compare-and-set encrypted secret, replay guard.
- `AuthService`: public USER registration, verified login, rotating opaque refresh token, reuse/version revocation, logout.

## Static frontend

| File | Responsibility |
|---|---|
| shared/api.js | Session, bearer API requests, single-flight refresh, expiration callback, structured errors, page metadata, logout |
| shared/ui.js | Escaping, money/Vietnam-time formatting, password rules, page-number utility |
| app.js | Existing public/auth/User views and booking/hold state; delegates authentication transport to shared client |
| admin/resources.js | Create/edit field definitions matching catalogue and Trip DTOs |
| admin/admin.js | Auth gate, role navigation, API-backed overview, filters/tables, mutation dialogs, booking/refund, account/TOTP |
| admin/admin.css | Sidebar/header/tables/forms and responsive layout |

HTML builds no inline script/handler; both entry points use the existing CSP. Admin forms use native validation plus business checks where meaningful; backend errors retain error code/details/Retry-After. All backend text rendered into HTML is escaped. Password input selection/reveal retains native keyboard behavior.

## Tests

- Java unit, MockMvc/PostgreSQL integration, Redis integration and disposable Flyway upgrade tests.
- `AdminConsoleIntegrationTest`: authorization, filtered pagination, TOTP state protection and session/User booking regression.
- `OpenApiConsoleContractTest`: two-role schema, 42 operations, success/pagination contracts.
- `app.test.cjs`: existing User state/client regression.
- `browser.test.cjs`, `admin.browser.test.cjs`: Chrome tests with isolated API fixtures.
- `local.e2e.cjs`: explicit disposable local backend E2E; never use a shared development database.
- Python harness unit tests and versioned load-test contracts.

See [verification report](phase-2/verification-report.md) for executed results. No claim that mock-browser tests alone prove real API integration, accessibility certification or production capacity.

## Remaining constraints

Admin catalogue/trip endpoints are unpaged; UI uses their actual filters/counts. Refresh rotation spans multiple adapter transactions and has sliding expiry. sessionStorage tokens remain script-readable. Pending TOTP secret has no TTL. Scheduled expiration/locking, secret rotation, alerting and operational hardening require further work; these were not rewritten as part of the Admin UI feature.
