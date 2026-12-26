# Sơ đồ kiến trúc hệ thống (System Architecture Diagram)

Kiến trúc tổng thể: static frontend, Nginx reverse proxy, backend Java 21 / Spring Boot 4.0.11 tổ chức thành modular monolith 9 module (mũi tên giữa các module là phụ thuộc được phép), PostgreSQL 16 (public và audit), Redis 7 (optional shared rate limit) và SMTP / Mailpit. Chi tiết xem [System Architecture](../../03-system-architecture.md).

[Sơ đồ logic](../logical-components/) mô tả 27 thành phần. LC-13 và LC-14 xuất hiện ở hai module vì `workflows` điều phối và `reservation` quyết định thay đổi dữ liệu. Mũi tên `workflows → catalogue` bao gồm cả việc triển khai SPI `CatalogueUsageGuard`. [Giao tiếp giữa các module](../../03-system-architecture.md#332-ranh-giới-và-giao-tiếp-giữa-các-module) phân biệt chiều phụ thuộc mã nguồn với chiều gọi khi chạy. Bộ lọc HTTP nằm trong `identity`. Sơ đồ tổng thể lược bỏ các cạnh tới `platform`. [Sơ đồ phụ thuộc module](../../03-system-architecture.md#sơ-đồ-phụ-thuộc-module-module-dependency-diagram) trình bày đầy đủ các cạnh này.

```mermaid
flowchart LR
    browser["GUEST / USER / ADMIN<br/>Browser / API Client"]
    frontend["Static Frontend<br/>HTML / JS / CSS"]
    nginx["Frontend Nginx<br/>Local / TLS / Scale proxy"]
    security["identity: Spring Security & HTTP Filters<br/>CORS, Rate Limit, JWT, CSRF"]
    workflows["workflows<br/>LC-13, LC-14<br/>ADMIN trip coordination"]
    reporting["reporting<br/>LC-27<br/>ADMIN dashboard summary"]
    discovery["discovery<br/>LC-10<br/>Public trip search & detail"]
    reservation["reservation<br/>LC-13, LC-14, LC-15, LC-16, LC-17, LC-18<br/>LC-19, LC-20, LC-21, LC-22<br/>Trips, seat counter, bookings,<br/>idempotency, hold-expiry & lifecycle jobs"]
    catalogue["catalogue<br/>LC-09, LC-11, LC-12<br/>Locations, routes, operators, vehicles,<br/>local snapshots + shared revision"]
    identity["identity<br/>LC-01, LC-02, LC-03, LC-04, LC-05<br/>LC-06, LC-07, LC-08<br/>Accounts, sessions, OTP, TOTP"]
    notification["notification<br/>LC-23, LC-24<br/>notification_jobs queue + SMTP worker"]
    audit["audit<br/>LC-25, LC-26<br/>audit.audit_log"]
    platform["platform<br/>Errors, time, paging, cipher, request id"]
    swagger["OpenAPI / Swagger<br/>:8085 /v3/api-docs (dev)"]
    actuator["Spring Boot Actuator<br/>:8081 loopback /actuator"]
    postgres[("PostgreSQL 16<br/>public + audit, Flyway V1-V5")]
    redis[("Redis 7<br/>Optional shared auth rate limit")]
    smtp["SMTP Server / Mailpit<br/>OTP, password reset, trip notices"]

    browser -->|"HTTP/HTTPS JSON"| frontend
    frontend -->|"same-origin /api (Compose)"| nginx
    nginx -->|"proxy /api -> :8085"| security
    frontend -->|"same-origin /api (Nginx proxy)"| security
    browser -->|"direct API (local)"| security

    security --> workflows & reporting & discovery & reservation & catalogue & identity
    security -.->|"AUTH_RATE_LIMIT_BACKEND=redis"| redis
    workflows -->|"Trip commands, reads and usage"| reservation
    workflows -->|"Trip resources, routes and usage SPI"| catalogue
    reporting -->|"BookingStatistics"| reservation
    reporting -->|"CatalogueStatistics"| catalogue
    workflows -->|"TripViews"| discovery
    workflows --> identity & notification & audit
    discovery --> reservation & catalogue
    identity --> notification & audit
    reservation --> audit
    catalogue --> audit
    swagger -.-> security
    actuator -.->|"health, metrics"| reservation

    reservation & catalogue & identity --> postgres
    notification -->|"SKIP LOCKED + lease"| postgres
    audit -->|"transaction"| postgres
    notification --> smtp

    classDef client fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef backend fill:#eafaf1,stroke:#16a34a,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    class browser,frontend,nginx client
    class security,workflows,reporting,discovery,reservation,catalogue,identity,notification,audit,platform,swagger,actuator backend
    class postgres,redis data
    class smtp external
```

## Nguồn sơ đồ

- [`system-architecture.mmd`](system-architecture.mmd) (Mermaid)
- [`system-architecture.puml`](system-architecture.puml) (PlantUML)
