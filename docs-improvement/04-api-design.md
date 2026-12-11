# 4. API Design — current V30

42 business method–path operations. [openapi.json](openapi.json) được xuất từ backend image đã build; `/error` và Actuator không thuộc business inventory. Runtime roles: ADMIN và USER.

## Authorization và inventory

Public registration tạo USER; không có API cấp hoặc hạ quyền. `/api/admin/users/**` bị deny cho cả hai roles và không xuất hiện trong OpenAPI. ADMIN provisioning là operator-controlled, xem [running guide](06-running-guide.md).

| Method | Path | Access | Purpose |
|---|---|---|---|
| GET | `/api/admin/bookings` | ADMIN | List bookings across all users with optional filters |
| POST | `/api/admin/bookings/{id}/refund` | ADMIN | Mark a REFUND_PENDING booking as REFUNDED after paying the customer back |
| GET | `/api/admin/locations` | ADMIN | List locations with optional text search |
| POST | `/api/admin/locations` | ADMIN | Create a location |
| PUT | `/api/admin/locations/{locationId}` | ADMIN | Replace a location |
| GET | `/api/admin/operators` | ADMIN | List bus operators with optional text and status filters |
| POST | `/api/admin/operators` | ADMIN | Create an active bus operator |
| PUT | `/api/admin/operators/{operatorId}` | ADMIN | Replace a bus operator |
| GET | `/api/admin/routes` | ADMIN | List routes with optional endpoint and status filters |
| POST | `/api/admin/routes` | ADMIN | Create an active transport route |
| PUT | `/api/admin/routes/{routeId}` | ADMIN | Replace a transport route |
| GET | `/api/admin/trips` | ADMIN | List trips in all states with optional admin filters |
| POST | `/api/admin/trips` | ADMIN | Create a scheduled trip using the vehicle capacity |
| DELETE | `/api/admin/trips/{tripId}` | ADMIN | Cancel a scheduled trip |
| PUT | `/api/admin/trips/{tripId}` | ADMIN | Update a scheduled trip while preserving confirmed booked seats |
| GET | `/api/admin/vehicles` | ADMIN | List vehicles with optional text, operator and status filters |
| POST | `/api/admin/vehicles` | ADMIN | Create an active vehicle |
| PUT | `/api/admin/vehicles/{vehicleId}` | ADMIN | Replace vehicle details and lifecycle status |
| GET | `/api/auth/2fa` | ADMIN | Read the current ADMIN authenticator status |
| POST | `/api/auth/2fa/disable` | ADMIN | Disable TOTP 2FA for an ADMIN account |
| POST | `/api/auth/2fa/enable` | ADMIN | Verify TOTP code and enable 2FA for an ADMIN account |
| POST | `/api/auth/2fa/setup` | ADMIN | Initialize TOTP 2FA secret for an ADMIN account |
| POST | `/api/auth/forgot-password` | Public | Email a password-reset code if the account is eligible |
| POST | `/api/auth/login` | Public | Login after email verification and receive an access JWT |
| POST | `/api/auth/logout` | USER / ADMIN | Revoke every access token issued to the current account |
| GET | `/api/auth/me` | USER / ADMIN | Read the current authenticated account |
| POST | `/api/auth/refresh` | Public | Exchange a valid refresh token for a new access token and rotated refresh token |
| POST | `/api/auth/register` | Public | Register a USER and request an email verification code |
| POST | `/api/auth/resend-verification` | Public | Request another code if the account is eligible |
| POST | `/api/auth/reset-password` | Public | Set a new password with the emailed code; every existing access token is revoked |
| POST | `/api/auth/verify-email` | Public | Verify a six-digit email code; does not issue a JWT |
| POST | `/api/bookings` | USER | Hold seats on an upcoming trip |
| DELETE | `/api/bookings/{bookingId}` | USER owner / ADMIN | Cancel a booking |
| GET | `/api/bookings/{bookingId}` | USER owner / ADMIN | get |
| POST | `/api/bookings/{bookingId}/confirm` | USER owner / ADMIN | Confirm a held booking before its hold expires |
| GET | `/api/locations` | Public | List locations for trip search |
| GET | `/api/trips` | Public | searchTrips |
| GET | `/api/trips/{tripId}` | Public | getTripById |
| GET | `/api/users/me` | USER / ADMIN | Read your own profile |
| PUT | `/api/users/me` | USER / ADMIN | Replace your full name and Vietnamese contact phone |
| GET | `/api/users/me/bookings` | USER | history |
| PUT | `/api/users/me/password` | USER / ADMIN | Change your password; every existing access token, including this one, is revoked |

## HTTP contracts

- Register/resend/forgot password: 202 generic response; verify/reset/logout/password change: 204 on success.
- Login/refresh: 200 LoginResponse with access token, rotated opaque refresh token, expiry fields và current user. Missing ADMIN TOTP: 403 TOTP_REQUIRED; correct password but unverified account: 403 EMAIL_NOT_VERIFIED.
- Catalogue/trip POST: 201; GET/PUT và supported cancel/refund/confirm operations: 200.
- Invalid input: 400; unauthenticated: 401; unauthorized role/ownership: 403; missing resource: 404.
- Business conflicts: 409, ví dụ schedule overlap, insufficient seats, idempotency conflict hoặc expired hold.
- Rate limited: 429, Retry-After. Temporary overload/DB/shared-limiter failures: 503 where handled, Retry-After when supplied.
- Errors carry error/message/details; shared client renders these safely. BUSINESS_ERROR intentionally has a generic message.

## Pagination và filters

`GET /api/trips`, `/api/users/me/bookings`, `/api/admin/bookings`: zero-based `page`, default 0; `size` default 20, range 1–100. Array body retained. Headers: X-Page, X-Page-Size, X-Total-Count, X-Total-Pages. Count/list within a request use the implemented transactional snapshot.

| ADMIN list | Filters | Server pagination |
|---|---|---|
| locations | q | No |
| operators | q, status | No |
| routes | originId, destinationId, status | No |
| vehicles | q, operatorId, status | No |
| trips | routeId, status, departureDate | No |
| bookings | userId, tripId, status, page, size | Yes |

Locations have no status/delete API. Operator/route/vehicle create defaults ACTIVE; supported status is supplied on update. Trip statuses change through lifecycle/cancellation, not an arbitrary status field.

## Booking / time semantics

Create booking starts HELD; optional Idempotency-Key is visible ASCII 1–128 chars and scoped by user for 24 hours. Same payload/key replays the existing booking; different payload conflicts. Confirm does not collect money. Refund endpoint only records a REFUND_PENDING payment completed outside the application.

Trip/booking LocalDateTime values without offset are Vietnam wall time, UTC+07:00; Admin datetime-local forms send them unchanged. JWT/OTP expiry is absolute Instant.

## Security / TOTP

Bearer access token with current DB principal/version checks. Default access TTL 15 minutes; environment override may differ. Refresh TTL defaults seven days and currently slides on rotation. Tokens are stored by the static client in sessionStorage, not HttpOnly cookies. CORS requires explicit origins and exposes Date/Retry-After/pagination headers.

ADMIN TOTP: GET `/api/auth/2fa` returns enabled/setupPending without secret; POST setup returns secret/otpauthUri with no-store; enable requires code; disable requires currentPassword/code. Mutations have a shared per-account quota. Setup cannot overwrite an enabled factor; enabling uses the encrypted secret actually verified. A consumed code step cannot be reused; wait for the next code. Pending setup currently has no TTL.

Password creation/change/reset: 8–128 Unicode code points, an A–Z and punctuation/symbol; backend common-password blocklist. Login retains legacy password compatibility. Unknown privileged fields are rejected where defined by DTOs.

Swagger is dev/test or explicit opt-in; never infer cloud availability from a checked-in URL. Postman read/negative cases are under `postman/collections/ui-regression/`.
