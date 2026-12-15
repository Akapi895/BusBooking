# Deployment Diagram

Sơ đồ mô tả [Docker Compose](../../../compose.yaml) và [Render](../../../render.yaml). Xem [hướng dẫn chạy](../../07-deployment-and-operations.md) để cấu hình từng môi trường.

```mermaid
flowchart TB
    user["GUEST / USER / ADMIN<br/>Browser / API Client"]

    subgraph local["Local / Self-Hosted Docker Compose (compose.yaml + deploy/)"]
        local_fe["frontend container<br/>Nginx 1.27 Alpine + GUEST / USER / ADMIN UI<br/>HTTP :5173 (or HTTPS :80/:443 via deploy/compose.tls.yaml)"]
        local_be["backend container (1..N via deploy/compose.scale.yaml)<br/>Spring Boot 4.0.8 / Java 21<br/>API :8085 (127.0.0.1:8086) | Actuator :8081 (127.0.0.1:8087)"]
        local_mig["migrate container (one-shot, same image)<br/>APP_MIGRATE_ONLY=true, holds DB_MIGRATION_*<br/>Flyway + preflight, then exits"]
        local_db[("postgres container<br/>PostgreSQL 16 (127.0.0.1:5435)<br/>public + audit")]
        local_vol[("busbooking_data volume")]
        local_mail["mailpit container<br/>SMTP :1025 | UI 127.0.0.1:8026"]
        local_redis[("redis container (deploy/compose.scale.yaml)<br/>Redis 7 + auth_limits volume")]
        local_audit[("audit_logs volume<br/>security-audit.log (daily rotation)")]
        local_obs["Load-test metrics (--profile metrics)<br/>Prometheus :9090, postgres-exporter<br/>Optional Grafana :3000 (--profile dashboard)"]

        local_fe -->|"/api proxy (:8085)"| local_be
        local_mig -->|"JDBC :5432 (owner role)"| local_db
        local_mig -.->|"service_completed_successfully"| local_be
        local_be -->|"JDBC :5432 (app role)"| local_db
        local_db --- local_vol
        local_be -->|"SMTP :1025"| local_mail
        local_be -.->|"shared auth rate limit (internal network)"| local_redis
        local_be --- local_audit
        local_obs -.->|"scrape :8081 /actuator/prometheus"| local_be
        local_obs -.->|"postgres-exporter :9187 -> :5432"| local_db
    end

    subgraph cloud["Cloud Deployment (render.yaml, checksPass)"]
        cloud_web["busbooking-web (Static Site)<br/>frontend/ GUEST / USER / ADMIN + static config.js<br/>CSP & security headers, /api/* rewrite"]
        cloud_api["busbooking-api (Docker Web Service)<br/>Dockerfile, profile prod, :8085<br/>health check /readyz"]
        cloud_db[("External Managed PostgreSQL 16<br/>public + audit<br/>Direct JDBC sslmode=require")]
        cloud_smtp["External SMTP Service<br/>STARTTLS :2587"]

        cloud_web -.->|"same-origin /api/* rewrite"| cloud_api
        cloud_api -->|"Direct JDBC TLS"| cloud_db
        cloud_api -->|"SMTP STARTTLS :2587"| cloud_smtp
    end

    user -->|"HTTP :5173 / HTTPS :443"| local_fe
    user -->|"HTTPS static site"| cloud_web
    user -->|"HTTPS (direct API client)"| cloud_api

    classDef runtime fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    class local_fe,local_be,local_mig,local_obs,cloud_web,cloud_api runtime
    class local_db,local_vol,local_redis,local_audit,cloud_db data
    class local_mail,cloud_smtp external
```

## Source

- [`deployment.mmd`](deployment.mmd) (Mermaid)
- [`deployment.puml`](deployment.puml) (PlantUML)

## Lưu ý khi triển khai

- Service `migrate` dùng chung image với backend, chạy Flyway với `DB_MIGRATION_*` rồi thoát. `backend` chỉ khởi động khi `migrate` thoát thành công, tắt Flyway và không nhận credential của role chủ sở hữu. Render gói miễn phí chưa tách được bước này, xem [07 §7.2](../../07-deployment-and-operations.md).
- Compose mặc định mở cổng API và Actuator trên loopback của host. [Cấu hình nhiều backend](../../../deploy/compose.scale.yaml) bỏ cả hai cổng publish. Nginx và Prometheus kết nối qua mạng nội bộ.
- Trên Render, hai giao diện dùng chung static site. Trình duyệt gọi `/api` cùng origin để gửi [cookie phiên và CSRF](../../adr/ADR-011-secure-browser-sessions.md). Render chuyển tiếp yêu cầu tới API. Cả hai dịch vụ chờ CI thành công trước khi tự triển khai.
- [Báo cáo kiểm chứng](../../08-verification-and-validation.md) ghi rõ phạm vi kiểm tra của từng môi trường.
