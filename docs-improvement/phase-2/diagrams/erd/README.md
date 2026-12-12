# Entity Relationship Diagram (ERD)

ERD cho 15 bảng của DB chính theo Flyway `V1`–`V34`. `verification_outbox` và hai cột `bookings.notice_*` còn trong schema nhưng không còn được dùng. Bảng `audit_log` nằm ở DB audit riêng nên không có trong sơ đồ này. Chi tiết ràng buộc và index xem [Database Design](../../../02-database-design.md).

```mermaid
erDiagram
    roles ||--o{ users : "grants"
    users ||--o| email_verifications : "verifies"
    users ||--o{ verification_outbox : "legacy, unused"
    users ||--o| password_resets : "resets"
    users ||--o{ refresh_tokens : "issues"
    users ||--o{ bookings : "makes"
    users ||--o{ booking_idempotency : "sends"

    bus_operators ||--o{ vehicles : "owns"
    locations ||--o{ routes : "origin"
    locations ||--o{ routes : "destination"
    routes ||--o{ trips : "contains"
    vehicles ||--o{ trips : "serves"
    trips ||--o{ bookings : "receives"
    bookings |o--o{ booking_idempotency : "replays"

    roles {
        bigint id PK
        varchar name UK
    }

    users {
        bigint id PK
        varchar full_name
        varchar email UK
        varchar password
        varchar phone
        bigint role_id FK
        varchar status
        boolean email_verified
        int token_version
        bytea totp_secret_encrypted
        boolean totp_enabled
        bigint totp_last_step
        bytea totp_pending_secret_encrypted
        timestamptz totp_pending_expires_at
        timestamptz created_at
        timestamptz updated_at
    }

    email_verifications {
        bigint user_id PK,FK
        varchar code_hash
        timestamptz expires_at
        timestamptz sent_at
        int failed_attempts
    }

    verification_outbox {
        bigint id PK "legacy table, no longer read or written"
        bigint user_id FK
        varchar code_hash
        timestamptz expires_at
        bytea ciphertext
        int attempts
        timestamptz created_at
        timestamptz next_attempt_at
        timestamptz lease_until
        timestamptz finished_at
    }

    password_resets {
        bigint user_id PK,FK
        varchar code_hash
        timestamptz sent_at
        timestamptz expires_at
        int failed_attempts
    }

    refresh_tokens {
        varchar token_hash PK
        bigint user_id FK
        int token_version
        timestamptz created_at
        timestamptz expires_at
        timestamptz revoked_at
    }

    bus_operators {
        bigint id PK
        varchar name UK
        varchar address
        varchar phone
        varchar email UK
        varchar status
        timestamp created_at
    }

    locations {
        bigint id PK
        varchar name
        varchar province
        varchar address
    }

    vehicles {
        bigint id PK
        bigint operator_id FK
        varchar license_plate UK
        varchar vehicle_type
        int seat_capacity
        varchar status
        timestamp created_at
    }

    routes {
        bigint id PK
        bigint origin_id FK
        bigint destination_id FK
        int estimated_duration_minutes
        varchar status
    }

    trips {
        bigint id PK
        bigint route_id FK
        bigint vehicle_id FK
        timestamp departure_time
        timestamp arrival_time
        decimal price
        int seat_capacity
        int available_seats
        varchar status
        timestamp created_at
    }

    bookings {
        bigint id PK
        varchar booking_code UK
        bigint user_id FK
        bigint trip_id FK
        varchar passenger_name
        varchar passenger_phone
        int quantity
        decimal unit_price
        decimal total_amount
        varchar status
        timestamp booked_at
        timestamp hold_expires_at
        timestamptz refunded_at
        timestamptz notice_due_at "legacy, unused"
        int notice_attempts "legacy, unused"
    }

    booking_idempotency {
        bigint user_id PK,FK
        varchar request_key PK
        varchar request_hash
        bigint booking_id FK
        timestamptz expires_at
    }

    notification_jobs {
        bigint id PK
        varchar kind
        varchar supersede_key
        bytea payload
        int attempts
        timestamptz created_at
        timestamptz next_attempt_at
        timestamptz lease_until
        timestamptz expires_at
        timestamptz finished_at
    }

    audit_events {
        bigint id PK
        uuid event_id UK
        timestamptz occurred_at
        varchar action
        varchar outcome
        bigint actor_id
        varchar subject_type
        varchar subject_id
        varchar request_id
        text metadata
        int attempts
        timestamptz next_attempt_at
        timestamptz lease_until
    }
```

## Source

- [`erd.mmd`](erd.mmd) (Mermaid)
- [`database.dbml`](database.dbml) (DBML — [dbdiagram.io](https://dbdiagram.io))
- [`erd.puml`](erd.puml) (PlantUML)
