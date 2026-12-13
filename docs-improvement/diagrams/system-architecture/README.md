# System Architecture Diagram

Kiến trúc tổng thể: static frontend, Nginx reverse proxy, backend Java 21 / Spring Boot 4.0.8 tổ chức thành modular monolith 8 module (mũi tên giữa các module là phụ thuộc được phép), PostgreSQL 16 (public và audit), Redis 7 (optional shared rate limit) và SMTP / Mailpit. Chi tiết xem [System Architecture](../../03-system-architecture.md).

[Sơ đồ logic](../logical-components/) mô tả 27 thành phần. LC-12 và LC-13 xuất hiện ở hai module vì `workflows` điều phối và `core` quyết định thay đổi dữ liệu. Bộ lọc HTTP nằm trong `identity`. Để dễ đọc, sơ đồ lược bỏ các cạnh tới `platform`.

```mermaid
flowchart LR
    browser["GUEST / USER / ADMIN<br/>Browser / API Client"]
    frontend["Static Frontend<br/>HTML / JS / CSS"]
    nginx["Frontend Nginx<br/>Local / TLS / Scale proxy"]
    security["identity: Spring Security & HTTP Filters<br/>CORS, Rate Limit, JWT, CSRF"]
    workflows["workflows<br/>LC-12, LC-13, LC-25<br/>ADMIN trip management and dashboard summary"]
    discovery["discovery<br/>LC-09<br/>Public trip search & detail"]
    core["core<br/>LC-12, LC-13, LC-14, LC-15, LC-16, LC-26<br/>LC-18a, LC-18b, LC-19, LC-21<br/>Trips, seat counter, bookings,<br/>idempotency, hold-expiry & lifecycle jobs"]
    catalogue["catalogue<br/>LC-08, LC-11a, LC-11b<br/>Locations, routes, operators, vehicles,<br/>in-memory catalogue snapshot"]
    identity["identity<br/>LC-01, LC-02, LC-03, LC-04a, LC-04b<br/>LC-05, LC-06, LC-07<br/>Accounts, sessions, OTP, TOTP"]
    notification["notification<br/>LC-22a, LC-22b<br/>notification_jobs queue + SMTP worker"]
    audit["audit<br/>LC-23, LC-24<br/>audit.audit_log"]
    platform["platform<br/>Errors, time, paging, cipher, request id"]
    swagger["OpenAPI / Swagger<br/>:8085 /v3/api-docs (dev)"]
    actuator["Spring Boot Actuator<br/>:8081 loopback /actuator"]
    postgres[("PostgreSQL 16<br/>public + audit, Flyway V1-V7")]
    redis[("Redis 7<br/>Optional shared auth rate limit")]
    smtp["SMTP Server / Mailpit<br/>OTP, password reset, trip notices"]

    browser -->|"HTTP/HTTPS JSON"| frontend
    frontend -->|"same-origin /api (Compose)"| nginx
    nginx -->|"proxy /api -> :8085"| security
    frontend -->|"same-origin /api (Render rewrite)"| security
    browser -->|"direct API (local)"| security

    security --> workflows & discovery & core & catalogue & identity
    security -.->|"AUTH_RATE_LIMIT_BACKEND=redis"| redis
    workflows -->|"Trip commands, reads and BookingStatistics"| core
    workflows -->|"Trip resources and CatalogueStatistics"| catalogue
    workflows -->|"TripViews"| discovery
    workflows --> identity & notification & audit
    discovery --> core & catalogue
    identity --> notification & audit
    core --> audit
    catalogue --> audit
    swagger -.-> security
    actuator -.->|"health, metrics, Prometheus"| core

    core & catalogue & identity --> postgres
    notification -->|"SKIP LOCKED + lease"| postgres
    audit -->|"transaction"| postgres
    notification --> smtp

    classDef client fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef backend fill:#eafaf1,stroke:#16a34a,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    class browser,frontend,nginx client
    class security,workflows,discovery,core,catalogue,identity,notification,audit,platform,swagger,actuator backend
    class postgres,redis data
    class smtp external
```

## Source

- [`system-architecture.mmd`](system-architecture.mmd) (Mermaid)
- [`system-architecture.puml`](system-architecture.puml) (PlantUML)
