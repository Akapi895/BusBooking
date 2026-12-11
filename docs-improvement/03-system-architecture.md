# 3. System Architecture — ADMIN / USER

## Topology

Một modular monolith Spring Boot, PostgreSQL và một Nginx phục vụ cả hai static entry points. Redis shared rate limiter và monitoring stack là optional deployment profiles/overlays. Không tách Admin UI thành service/container mới.

```mermaid
flowchart LR
  Browser[Browser USER hoặc ADMIN] --> Nginx[Nginx: static UI + API proxy]
  Nginx --> API[Spring MVC + Security]
  API --> Business[Business Services + Ports]
  Business --> Adapters[JPA / JDBC / JWT / SMTP adapters]
  Adapters --> DB[(PostgreSQL V30)]
  API -. shared limiter khi bật .-> Redis[(Redis)]
  Workers[Scheduled workers trong cùng JVM] --> DB
  Workers --> SMTP[Mailpit local / SMTP configured]
  Prometheus[Prometheus optional] --> API
  Grafana[Grafana optional] --> Prometheus
```

## Backend boundaries

`api` xử lý HTTP, DTO validation/mapping và booking admission. `business` chứa use cases, commands/results và ports. `domain` chứa models/enums/exceptions. `data`, `security`, `notification` cung cấp infrastructure adapters; `config` wire dependencies.

Business layer vẫn sử dụng Spring annotations. Một số notification workers truy cập JDBC queues trực tiếp; không tuyên bố framework-independent domain hoặc microservices.

## Request flow

API exception boundary → CORS/rate limiter → JWT/current-user DB projection → authorization → controller → transactional service → adapter → PostgreSQL.

Chỉ có ADMIN và USER. JWT role/eligibility không được tin từ client: mỗi request đọc role/status/verified/token version hiện tại từ DB. Default authorization là deny. `/api/admin/users/**` bị deny; không có role-granting controller.

## Frontend boundaries

- `index.html` + `app.js`: public/auth/User booking UI.
- `admin.html` + `admin/admin.js`: guarded Admin shell, dashboard, catalogue/trips/bookings/account.
- `admin/resources.js`: form metadata theo backend DTOs.
- `shared/api.js`: một session store, refresh single-flight, API errors, pagination parsing và logout cho cả hai entry points.
- `shared/ui.js`: password policy, escaping, money/time presentation và pagination utilities.
- `style.css` + `admin/admin.css`: shared visual primitives và Admin responsive layout.

Không thêm framework hoặc frontend bundler. Session khôi phục qua sessionStorage và `/auth/me`; ADMIN được chuyển vào Admin entry, USER vào search. Backend vẫn quyết định authorization khi URL/client state bị thay đổi.

## Scheduled work

| Job | Default / cơ chế |
|---|---|
| Hold expiry | 15 giây, DB status + seat restoration |
| Trip lifecycle | 30 giây, SCHEDULED/IN_PROGRESS/COMPLETED |
| Idempotency cleanup | 60 giây, bounded batch |
| Verification delivery | Poll 1 giây, encrypted payload, lease/retry |
| Verification cleanup | 60 giây |
| Trip cancellation notices | Poll/lease SMTP delivery; hiện dùng chung outbox enable flag |

SMTP acceptance chưa bảo đảm inbox delivery; outbox là at-least-once. Password-reset email chưa có outbox retry tương đương.

## Deployment/observability boundaries

Actuator dùng management port riêng; Prometheus scrape metrics, Grafana dashboard thực, Loki/Promtail cho audit logs khi profile bật. Chưa có tracing, Alertmanager, autoscaling hoặc DB HA trong topology hiện tại. TLS/Render là configuration; không mặc định cloud deployment đã được xác minh.

Diagrams chi tiết: [phase-2/diagrams](phase-2/diagrams/README.md). Kết quả kiểm thử hiện tại tách khỏi benchmark lịch sử trong [verification report](phase-2/verification-report.md).
