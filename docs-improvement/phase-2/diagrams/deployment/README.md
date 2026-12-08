# Deployment Diagram

Sơ đồ triển khai cho hai môi trường (chi tiết xem [Hướng dẫn chạy](../../../06-running-guide.md)):

1. Local / Self-Hosted (Docker Compose): `frontend` (Nginx + UI tĩnh), `backend` (Spring Boot / Java 21, mở rộng nhiều replica + `redis` qua `deploy/compose.scale.yaml`, HTTPS qua `deploy/compose.tls.yaml`, ghi audit log ra volume `audit_logs`), `postgres` (PostgreSQL 16 + volume `busbooking_data`), `mailpit`, và cụm quan sát tùy chọn `--profile metrics` (`prometheus`, `postgres-exporter`, `loki`, `promtail`, `grafana`).
2. Triển khai cloud (`render.yaml`): `busbooking-web` (static site sinh `frontend/config.js` gọi thẳng API qua CORS kèm fallback `/api/*`), `busbooking-api` (Docker image, profile `prod`, health check `/api/trips`), kết nối tới PostgreSQL quản trị bên ngoài (direct endpoint, `sslmode=require`) và SMTP bên ngoài qua STARTTLS cổng `2587`.

## Trực quan hóa

```mermaid
flowchart TB
    user["User Browser / API Client"]

    subgraph local["Local / Self-Hosted Docker Compose (compose.yaml + deploy/)"]
        local_fe["frontend container<br/>Nginx 1.27 Alpine + static UI<br/>HTTP :5173 (or HTTPS :80/:443 via deploy/compose.tls.yaml)"]
        local_be["backend container (1..N via deploy/compose.scale.yaml)<br/>Spring Boot 4.0.8 / Java 21<br/>API :8085 (127.0.0.1:8086) | Actuator :8081 (127.0.0.1:8087)"]
        local_db[("postgres container<br/>PostgreSQL 16 (127.0.0.1:5435)")]
        local_vol[("busbooking_data volume")]
        local_mail["mailpit container<br/>SMTP :1025 | UI 127.0.0.1:8026"]
        local_redis[("redis container (deploy/compose.scale.yaml)<br/>Redis 7 + auth_limits volume")]
        local_audit[("audit_logs volume<br/>rolling 90d security audit")]
        local_obs["Observability (--profile metrics)<br/>Prometheus :9090, postgres-exporter,<br/>Loki :3100, Promtail, Grafana :3000"]

        local_fe -->|"/api proxy (:8085)"| local_be
        local_be -->|"JDBC :5432"| local_db
        local_db --- local_vol
        local_be -->|"SMTP :1025"| local_mail
        local_be -.->|"shared auth rate limit (internal network)"| local_redis
        local_be --- local_audit
        local_obs -.->|"scrape :8081 /actuator/prometheus"| local_be
        local_obs -.->|"postgres-exporter :9187 -> :5432"| local_db
        local_obs -.->|"Promtail -> Loki (30d retention)"| local_audit
    end

    subgraph cloud["Cloud Deployment (render.yaml)"]
        cloud_web["busbooking-web (Static Site)<br/>frontend/ + generated config.js<br/>CSP & security headers, /api/* fallback"]
        cloud_api["busbooking-api (Docker Web Service)<br/>Dockerfile, profile prod, :8085<br/>health check /api/trips"]
        cloud_db[("External Managed PostgreSQL 16<br/>Direct JDBC sslmode=require")]
        cloud_smtp["External SMTP Service<br/>STARTTLS :2587"]

        cloud_web -.->|"/api/* rewrite fallback"| cloud_api
        cloud_api -->|"Direct JDBC TLS"| cloud_db
        cloud_api -->|"SMTP STARTTLS :2587"| cloud_smtp
    end

    user -->|"HTTP :5173 / HTTPS :443"| local_fe
    user -->|"HTTPS static site"| cloud_web
    user -->|"HTTPS + CORS direct API"| cloud_api

    classDef runtime fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    class local_fe,local_be,local_obs,cloud_web,cloud_api runtime
    class local_db,local_vol,local_redis,local_audit,cloud_db data
    class local_mail,cloud_smtp external
```

## Định dạng có sẵn

- [Mermaid source](deployment.mmd) (`deployment.mmd`)
- [PlantUML source](deployment.puml) (`deployment.puml`)
