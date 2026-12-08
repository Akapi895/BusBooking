# Entity Relationship Diagram (ERD)

Sơ đồ quan hệ thực thể mô tả 13 bảng PostgreSQL của BusBooking theo Flyway V1–V29: `roles`, `users`, `email_verifications`, `verification_outbox`, `password_resets`, `refresh_tokens`, `bus_operators`, `locations`, `vehicles`, `routes`, `trips`, `bookings`, `booking_idempotency`. Chi tiết ràng buộc và index xem [Thiết kế Database](../../../02-database-design.md).

## Trực quan hóa

```mermaid
erDiagram
    roles ||--o{ users : "grants"
    users ||--o| email_verifications : "verifies"
    users ||--o{ verification_outbox : "queues"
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
        bigint id PK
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
        timestamptz notice_due_at
        int notice_attempts
    }

    booking_idempotency {
        bigint user_id PK,FK
        varchar request_key PK
        varchar request_hash
        bigint booking_id FK
        timestamptz expires_at
    }
```

## Định dạng có sẵn

- [Mermaid source](erd.mmd) (`erd.mmd`) - Dùng cho GitHub preview và Markdown docs
- [DBML source](database.dbml) (`database.dbml`) - Dùng cho [dbdiagram.io](https://dbdiagram.io)
- [PlantUML source](erd.puml) (`erd.puml`) - Dùng cho PlantUML tools
