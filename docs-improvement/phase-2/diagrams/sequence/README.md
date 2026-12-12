# Sequence Diagram (API-level)

Luồng đặt vé 2 bước: seat hold (`POST /api/bookings`) qua JWT, `BookingHolds`/`BookingAdmission`, `Idempotency-Key` và `UPDATE ... RETURNING`, tiếp theo là xác nhận (`POST /api/bookings/{bookingId}/confirm`, khóa chuyến rồi booking) trước `holdExpiresAt` (quá hạn trả `409 HOLD_EXPIRED`, scheduler `expireHolds` hoàn ghế).

```mermaid
sequenceDiagram
    autonumber
    actor Passenger
    participant FE as Frontend
    participant Sec as Spring Security / JWT Filter
    participant API as BookingController & BookingHolds
    participant Service as BookingService
    participant Repo as Repository Adapters (JPA / JDBC)
    participant DB as PostgreSQL

    Passenger->>FE: Choose trip, seats, passenger details
    FE->>Sec: POST /api/bookings<br/>Bearer JWT, optional Idempotency-Key
    Sec->>Repo: Verify HS256 JWT, load active verified principal
    Repo->>DB: SELECT id, email, role, token_version FROM users
    DB-->>Repo: Principal state
    Repo-->>Sec: Authenticated USER (token_version matches)
    Sec-->>API: Forward request

    API->>API: BookingHolds: BookingAdmission check outside any transaction (per-trip & total in-flight)
    alt Overloaded
        API-->>FE: 503 Service Unavailable + Retry-After
        FE-->>Passenger: Ask to retry with same Idempotency-Key
    else Admitted
        API->>Service: create(userId, tripId, passenger, qty, key)
        Service->>DB: BEGIN transaction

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
            Service-->>API: BookingResponse (existing)
            API-->>FE: 201 Created + Date header
            FE-->>Passenger: Display booking
        else Replayed key with different payload hash
            Service-->>API: IdempotencyConflictException (ROLLBACK)
            API-->>FE: 409 Conflict
            FE-->>Passenger: Show conflict error
        else New booking request
            Service->>Repo: reserveSeats(tripId, qty, now)
            Repo->>DB: UPDATE trips SET available_seats = available_seats - qty<br/>WHERE SCHEDULED & future & enough seats RETURNING price, departure_time
            alt Seats reserved
                DB-->>Repo: price, departure_time
                Repo-->>Service: SeatReservation
                Service->>Repo: save(HELD booking, hold_expires_at = now + 10m) & complete(key) if present
                Repo->>DB: INSERT bookings, UPDATE booking_idempotency, COMMIT
                DB-->>Repo: Committed HELD booking
                Repo-->>Service: Saved Booking
                Service-->>API: BookingResponse (HELD + holdExpiresAt)
                API-->>FE: 201 Created + Date header
                FE-->>Passenger: Display booking hold countdown
            else Miss (not found / departed / insufficient seats)
                Service->>Repo: findReservationForUpdate(tripId)
                Repo->>DB: SELECT trip FOR UPDATE (diagnose or retry)
                DB-->>Repo: Locked trip state or empty
                Repo-->>Service: Diagnose failure & ROLLBACK
                Service-->>API: Business / NotFound / InsufficientSeats exception
                API-->>FE: 404 / 400 / 409 ErrorResponse
                FE-->>Passenger: Show booking error
            end
        end
    end

    Passenger->>FE: Confirm booking before holdExpiresAt
    FE->>Sec: POST /api/bookings/{bookingId}/confirm<br/>Bearer JWT
    Sec-->>API: Authenticated principal (USER / ADMIN)
    API->>Service: confirm(userId, isAdmin, bookingId)
    Service->>Repo: findOwnership(bookingId) & verifyAccess
    Service->>Repo: lock trip first, then booking
    Repo->>DB: SELECT trip FOR UPDATE, then SELECT booking FOR UPDATE
    DB-->>Repo: Locked trip and booking rows
    Repo-->>Service: Booking
    alt Already CONFIRMED
        Service-->>API: Unchanged BookingResponse
        API-->>FE: 200 OK
        FE-->>Passenger: Show confirmed ticket
    else Valid HELD before hold_expires_at & trip SCHEDULED
        Service->>Repo: confirm(bookingId)
        Repo->>DB: UPDATE bookings SET status='CONFIRMED', hold_expires_at=NULL, COMMIT
        DB-->>Repo: Confirmed booking row
        Repo-->>Service: Confirmed Booking
        Service-->>API: BookingResponse (CONFIRMED)
        API-->>FE: 200 OK
        FE-->>Passenger: Show confirmed ticket
    else Hold expired
        Service-->>API: HoldExpiredException (ROLLBACK)
        API-->>FE: 409 Conflict (HOLD_EXPIRED)
        FE-->>Passenger: Notify hold expired
        Note over Service,DB: Scheduled expireHolds (15s) marks lapsed HELD rows EXPIRED and restores trips.available_seats
    end
```

## Source

- [`api-sequence.mmd`](api-sequence.mmd) (Mermaid)
- [`api-sequence.puml`](api-sequence.puml) (PlantUML)

## Authentication / authorization hiện hành

Sources: [auth-sequence.mmd](auth-sequence.mmd), [auth-sequence.puml](auth-sequence.puml). Diagram mô tả thứ tự các bước, không mô tả ranh giới transaction.

```mermaid
sequenceDiagram
    actor Person
    participant UI as Shared Login / USER / ADMIN UI
    participant Auth as AuthController + AuthService
    participant DB as PostgreSQL roles / users / refresh_tokens
    Person->>UI: Email / password, TOTP if enabled
    UI->>Auth: POST /api/auth/login
    Auth->>DB: Active / verified account, password, ADMIN TOTP state
    alt ADMIN factor enabled but code missing
        Auth-->>UI: 403 TOTP_REQUIRED
        UI-->>Person: Request authenticator code
    else Valid credentials and required factor
        Auth->>DB: Save hashed refresh token
        Auth-->>UI: Access JWT + current user, refresh token in HttpOnly cookie
        UI->>Auth: GET /api/auth/me
        Auth->>DB: Current role / status / verified / token_version
        Auth-->>UI: Current principal
        alt ADMIN
            UI-->>Person: admin.html Dashboard
        else USER
            UI-->>Person: Search and booking
        end
    end
    Note over UI,DB: Direct Admin URL is gated; backend authorizes every protected request
    UI->>Auth: GET /api/auth/csrf, then POST /api/auth/refresh (cookie + X-XSRF-TOKEN)
    Auth->>DB: Consume hashed token; check version; save rotated successor
    Auth-->>UI: Rotated session or 401
    UI->>Auth: POST /api/auth/logout (cookie + X-XSRF-TOKEN)
    Auth->>DB: Increment token version and revoke refresh tokens
    UI-->>Person: Clear session, return shared login
```
