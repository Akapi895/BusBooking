# Sơ đồ thực thể – mối quan hệ (ERD)

ERD gồm 13 bảng nghiệp vụ và bảng phiên bản danh mục trong `public` và `audit_log` trong schema `audit`. Xem [thiết kế database](../../04-database-design.md).

```mermaid
erDiagram
    roles ||--o{ users : "grants"
    users ||--o| email_verifications : "verifies"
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
        int totp_failed_attempts
        timestamptz totp_locked_until
        varchar totp_setup_code_hash
        timestamptz totp_setup_code_expires_at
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

    catalogue_revision {
        boolean singleton PK
        bigint trips
        bigint locations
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
        int cancellation_notice_minutes
        timestamp hold_expires_at
        timestamptz refunded_at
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
        timestamptz failed_at
        timestamptz finished_at
    }

    audit_log {
        bigint id PK
        uuid event_id UK
        timestamptz occurred_at
        timestamptz recorded_at
        varchar action
        varchar outcome
        bigint actor_id
        varchar subject_type
        varchar subject_id
        varchar request_id
        jsonb metadata
    }
```

## Nguồn sơ đồ

- [`erd.mmd`](erd.mmd) (Mermaid)
- [`database.dbml`](database.dbml) (DBML — [dbdiagram.io](https://dbdiagram.io))
- [`erd.puml`](erd.puml) (PlantUML)
