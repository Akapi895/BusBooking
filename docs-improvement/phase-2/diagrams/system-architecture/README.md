# System Architecture Diagram

Sơ đồ kiến trúc tổng thể của BusBooking gồm frontend tĩnh, Nginx proxy, backend Java 21 / Spring Boot 4.0.8 (Layered + Ports & Adapters), PostgreSQL 16, Redis tùy chọn cho rate limit dùng chung và SMTP / Mailpit. Chi tiết xem [Kiến trúc hệ thống](../../../03-system-architecture.md).

## Trực quan hóa

```mermaid
flowchart LR
    browser["Browser / API Client"]
    frontend["Static Frontend<br/>HTML / JS / CSS"]
    nginx["Frontend Nginx<br/>Local / TLS / Scale proxy"]
    security["Spring Security & HTTP Filters<br/>CORS, Rate Limit, JWT, Boundary"]
    api["API Layer<br/>Controllers, DTOs, BookingAdmission"]
    business["Business & Domain Layer<br/>Services, Rules, Models, Schedulers"]
    ports["Outbound Ports<br/>Repository, Security, Notification"]
    data_adp["Data & Security Adapters<br/>Spring Data JPA, JdbcTemplate, Flyway V1-V29,<br/>JWT, SHA256+BCrypt, HMAC, TOTP, AES-GCM"]
    notif_adp["Notification Adapters & Workers<br/>VerificationOutboxWorker,<br/>TripCancellationNoticeWorker, SMTP Senders"]
    swagger["OpenAPI / Swagger<br/>:8085 /v3/api-docs (dev)"]
    actuator["Spring Boot Actuator<br/>:8081 loopback /actuator"]
    postgres[("PostgreSQL 16")]
    redis[("Redis 7<br/>Optional shared auth rate limit")]
    smtp["SMTP Server / Mailpit<br/>OTP, password reset, trip notices"]

    browser -->|"HTTP/HTTPS JSON"| frontend
    frontend -->|"same-origin /api (Compose)"| nginx
    nginx -->|"proxy /api -> :8085"| security
    frontend -->|"direct HTTPS + CORS (cloud)"| security
    browser -->|"direct API (local / Postman)"| security

    security --> api
    security -.->|"AUTH_RATE_LIMIT_BACKEND=redis"| redis
    api --> business
    business --> ports
    api --> swagger
    actuator -.->|"health, metrics, Prometheus"| business

    data_adp -.->|implements| ports
    notif_adp -.->|implements| ports
    data_adp --> postgres
    notif_adp -->|"SKIP LOCKED outbox / notices"| postgres
    notif_adp --> smtp

    classDef client fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef backend fill:#eafaf1,stroke:#16a34a,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    class browser,frontend,nginx client
    class security,api,business,ports,data_adp,notif_adp,swagger,actuator backend
    class postgres,redis data
    class smtp external
```

## Định dạng có sẵn

- [Mermaid source](system-architecture.mmd) (`system-architecture.mmd`)
- [PlantUML source](system-architecture.puml) (`system-architecture.puml`)
