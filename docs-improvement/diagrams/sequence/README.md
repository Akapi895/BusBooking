# Sequence Diagram (API-level)

Luồng đặt vé 2 bước của `USER`: seat hold (`POST /api/bookings`) qua JWT, `BookingHolds`/`BookingAdmission`, `Idempotency-Key` và `UPDATE ... RETURNING`, tiếp theo là xác nhận (`POST /api/bookings/{bookingId}/confirm`, khóa chuyến rồi booking) trước `holdExpiresAt` (quá hạn trả `409 HOLD_EXPIRED`, scheduler `expireHolds` hoàn ghế).

[LC-16](../logical-components/) kiểm soát tải trước giao dịch. LC-17 chỉ cấp ghế bằng cập nhật có điều kiện. LC-18 chốt giá, mốc báo trước khi hủy và hạn giữ chỗ. Khi xác nhận vé, hệ thống vẫn khóa chuyến trước vé.

[Luồng thực thi trong mã nguồn](../../06-code-organization.md#65-luồng-thực-thi-execution-flow)

```mermaid
sequenceDiagram
    autonumber
    actor USER
    participant FE as Frontend
    participant Sec as LC-06 / JWT Filter
    participant API as BookingController & BookingHolds
    participant Service as LC-17, LC-18 / BookingService
    participant Repo as Repository Adapters (JPA / JDBC)
    participant DB as PostgreSQL

    USER->>FE: Choose trip, seats, passenger details
    FE->>Sec: POST /api/bookings<br/>Bearer JWT, optional Idempotency-Key
    Sec->>Repo: Load active verified principal after JWT verification
    Repo->>DB: Read user, role, token version and TOTP state (users JOIN roles)
    DB-->>Repo: Principal state
    Repo-->>Sec: Authenticated USER (token_version matches)
    Sec-->>API: Forward request

    API->>API: LC-16 BookingAdmission before transaction (user, trip and global limits)
    alt Overloaded
        API-->>FE: 503 Service Unavailable + Retry-After
        FE->>FE: Retry once if still active, reusing Idempotency-Key
    else Admitted
        API->>Service: create(userId, tripId, passenger, qty, key)
        Service->>DB: BEGIN transaction
        Service->>Service: Validate request and normalize passenger details
        Service->>Repo: hasInsufficientSeatsForNewHold(tripId, qty, userId, key, now)
        Repo->>DB: Check seats and presence of the user request key
        DB-->>Repo: Precheck result
        Repo-->>Service: Insufficient seats for a new hold?
        break Insufficient seats for a new hold
            Service->>DB: ROLLBACK
            Service-->>API: InsufficientSeatsException
            API-->>FE: 409 Insufficient seats
        end

        opt Idempotency-Key provided
            Service->>Repo: reserve(userId, key, sha256(payload), now)
            Repo->>DB: INSERT/ON CONFLICT UPDATE booking_idempotency
            DB-->>Repo: Reserved or existing Replay
            Repo-->>Service: Replay result (or null if new)
        end

        alt Replayed key with same payload hash
            Service->>Repo: findById(replay.bookingId)
            Repo->>DB: SELECT booking by id
            DB-->>Repo: Existing booking row
            Repo-->>Service: Existing Booking
            Service->>DB: COMMIT
            Service-->>API: Existing Booking
            API->>API: Map Booking to BookingResponse
            API-->>FE: 201 Created + Date header
            FE-->>USER: Display booking
        else Replayed key with different payload hash
            Service-->>API: IdempotencyConflictException (ROLLBACK)
            API-->>FE: 409 Conflict
            FE-->>USER: Show conflict error
        else New booking request
            Service->>Repo: reserveSeats(tripId, qty, now)
            Repo->>DB: UPDATE trips SET available_seats = available_seats - qty<br/>WHERE SCHEDULED & future & enough seats RETURNING price, departure_time
            opt Conditional update returned no row
                Service->>Repo: readSeats(tripId)
                Repo->>DB: SELECT trip without a write lock
                DB-->>Repo: Current state or empty
                Repo-->>Service: Classify the miss
                opt Scheduled, in the future and enough seats again
                    Service->>Repo: reserveSeats with current time
                    Repo->>DB: Retry conditional UPDATE once
                end
            end
            alt Seats reserved, departure rechecked and quota respected
                DB-->>Repo: price, departure_time
                Repo-->>Service: SeatReservation
                Service->>Repo: insertHold(HELD, price, cancellation notice, seat limit, key)
                Repo->>DB: JDBC: check quota, insert HELD and link optional key in one statement
                DB-->>Repo: Booking ID and key linkage result
                Repo-->>Service: Saved Booking
                Service->>DB: COMMIT
                Service-->>API: Booking (HELD + holdExpiresAt)
                API->>API: Map Booking to BookingResponse
                API-->>FE: 201 Created + Date header
                FE-->>USER: Display booking hold countdown
            else Missing trip, departed, quota exceeded or insufficient seats
                Service->>DB: ROLLBACK
                Service-->>API: Business / NotFound / InsufficientSeats exception
                API-->>FE: 404 / 400 / 409 ErrorResponse
                FE-->>USER: Show booking error
            end
        end
    end

    USER->>FE: Confirm booking before holdExpiresAt
    FE->>Sec: POST /api/bookings/{bookingId}/confirm<br/>Bearer JWT
    Sec-->>API: Authenticated principal (USER / ADMIN)
    API->>API: BookingAdmission.runForUser before confirmation
    API->>Service: confirm(userId, isAdmin, bookingId)
    Service->>DB: BEGIN transaction
    Service->>Repo: lockForChange(bookingId, userId, admin, CONFIRM)
    Repo->>DB: Check access, lock trip FOR SHARE then booking FOR NO KEY UPDATE
    DB-->>Repo: Locked trip and booking rows
    Repo-->>Service: LockedBooking
    alt Already CONFIRMED
        Service->>DB: COMMIT
        Service-->>API: Unchanged Booking
        API-->>FE: 200 OK
        FE-->>USER: Show confirmed ticket
    else Valid HELD before hold_expires_at & trip SCHEDULED
        Service->>Repo: confirm(bookingId)
        Repo->>DB: UPDATE bookings SET status='CONFIRMED', hold_expires_at=NULL
        DB-->>Repo: Confirmed booking row
        Repo-->>Service: Confirmed Booking
        Service->>DB: Record booking.confirmed via AuditRecorder
        Service->>DB: COMMIT
        Service-->>API: Booking (CONFIRMED)
        API-->>FE: 200 OK
        FE-->>USER: Show confirmed ticket
    else Hold expired
        Service-->>API: HoldExpiredException (ROLLBACK)
        API-->>FE: 409 Conflict (HOLD_EXPIRED)
        FE-->>USER: Notify hold expired
        Note over Service,DB: Scheduled expireHolds (15s) marks lapsed HELD rows EXPIRED and restores trips.available_seats
    end
```

## Source

- [`api-sequence.mmd`](api-sequence.mmd) (Mermaid)
- [`api-sequence.puml`](api-sequence.puml) (PlantUML)

## Authentication / authorization hiện hành

Sources: [auth-sequence.mmd](auth-sequence.mmd), [auth-sequence.puml](auth-sequence.puml). Ba nhãn biểu diễn trạng thái truy cập của cùng một người. Sau khi đăng nhập, `GUEST` chuyển sang `USER` hoặc `ADMIN` theo vai trò tài khoản. Đăng xuất đưa phiên về `GUEST`. Sơ đồ thể hiện thứ tự các bước, không mô tả ranh giới giao dịch.

```mermaid
sequenceDiagram
    actor GUEST
    actor USER
    actor ADMIN
    participant UI as Shared login and account UI
    participant Auth as LC-04, LC-07 / AuthService
    participant DB as PostgreSQL roles / users / refresh_tokens
    GUEST->>UI: Email / password, TOTP if enabled
    UI->>Auth: POST /api/auth/login
    Auth->>DB: Active / verified account, password, ADMIN TOTP state
    alt ADMIN factor enabled but code missing
        Auth-->>UI: 403 TOTP_REQUIRED
        UI-->>GUEST: Request authenticator code
    else Valid credentials and required factor
        Auth->>DB: Save hashed refresh token
        Auth-->>UI: Access JWT + current account, refresh token in HttpOnly cookie
        UI->>Auth: GET /api/auth/me
        Auth->>DB: Current role / status / verified / token_version
        Auth-->>UI: Current principal
        alt ADMIN without 2FA
            UI-->>ADMIN: LC-05 Set up TOTP, confirm and sign in again
        else ADMIN with 2FA
            UI-->>ADMIN: Open dashboard
        else USER
            UI-->>USER: Search and booking
        end
    end
    Note over UI,DB: LC-06 checks ADMIN privileges and 2FA on every administrative request
    Note over UI,Auth: The following session operations apply to USER and ADMIN
    UI->>Auth: GET /api/auth/csrf, then POST /api/auth/refresh (refresh cookie + CSRF cookie + X-XSRF-TOKEN)
    Auth->>DB: Consume hashed token, check version and save rotated successor
    Auth-->>UI: 200 rotated session, 401 invalid token or 403 invalid CSRF
    alt Refresh cookie present
        UI->>Auth: POST /api/auth/logout (refresh cookie + CSRF cookie + X-XSRF-TOKEN)
    else No refresh cookie
        UI->>Auth: POST /api/auth/logout (Bearer JWT)
    end
    Auth->>DB: Increment token version and revoke refresh tokens
    Auth-->>UI: 204 No Content, clear refresh cookie
    UI-->>GUEST: Clear session and return to login
```
