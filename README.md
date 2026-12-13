# Bus Booking System - Nền tảng đặt vé xe khách trực tuyến

## 1. Tổng quan đề tài

### 1.1. Bối cảnh

Hiện nay, nhu cầu di chuyển bằng xe khách rất phổ biến. Tuy nhiên, việc quản lý thông tin chuyến xe, lịch trình, số ghế còn trống và đặt vé vẫn có thể gặp nhiều bất tiện nếu được thực hiện thông qua các phương thức thủ công (phương thức truyền thống).

Hành khách có thể mất nhiều thời gian tìm chuyến phù hợp, kiểm tra ghế trống và đến quầy đặt vé.

Về phía nhà xe, việc quản lý chuyến xe, số lượng vé và thông tin hành khách cần đảm bảo tính chính xác, đặc biệt khi có nhiều yêu cầu đặt vé cùng lúc.

Vì vậy, hệ thống quản lý đặt vé xe khách trực tuyến cho phép `GUEST` tra cứu chuyến, `USER` đặt vé và `ADMIN` quản lý dữ liệu vận hành.

### 1.2. Vấn đề

Hệ thống tập trung giải quyết các vấn đề chính sau:

* Hành khách khó tìm kiếm và so sánh các chuyến xe phù hợp với nhu cầu di chuyển.
* Thông tin về tuyến đường, thời gian khởi hành, giá vé và số ghế còn trống cần được quản lý tập trung.
* Việc đặt vé thủ công gây khó khăn trong việc quản lý thông tin hành khách và số lượng vé.
* Số lượng ghế còn trống cần được cập nhật sau khi có booking.
* `USER` cần theo dõi các vé đã đặt.
* `ADMIN` cần quản lý danh mục, chuyến xe và các yêu cầu hoàn tiền.

## 2. Chức năng theo tác nhân

`GUEST` là trạng thái truy cập trước khi đăng nhập. Hệ thống chỉ lưu hai vai trò tài khoản là `USER` và `ADMIN`.

| Tác nhân | Chức năng chính |
|---|---|
| **GUEST** | Xem địa điểm, tìm và xem chuyến xe, đăng ký, xác minh email, đăng nhập và đặt lại mật khẩu |
| **USER** | Tra cứu chuyến, cập nhật hồ sơ, đổi mật khẩu, giữ ghế, xác nhận, xem lịch sử và hủy vé của mình |
| **ADMIN** | Sau khi bật 2FA và đăng nhập lại, quản lý nhà xe, phương tiện, địa điểm, tuyến đường, chuyến xe, tra cứu booking, đánh dấu đã hoàn tiền và [xem nhật ký kiểm toán](docs-improvement/06-running-guide.md#tra-cứu-nhật-ký-kiểm-toán) |


## 3. Kiến trúc, công nghệ và tổ chức mã nguồn

BusBooking là **modular monolith**, kết hợp **Layered Architecture** với **Ports và Adapters**. Controller tiếp nhận HTTP; Business xử lý nghiệp vụ qua các interface (*ports*); adapter hiện thực truy cập dữ liệu, bảo mật và gửi email.

```mermaid
flowchart LR
    Client[Trình duyệt / API client] --> Security[Spring Security]
    Security --> API[Controller / DTO]
    API --> Business[Business Services]
    Business --> Domain[Domain]
    Business --> Ports[Outbound Ports]
    Adapter[Infrastructure Adapters] -.->|implements| Ports
    Adapter --> DB[(PostgreSQL)]
    Adapter --> SMTP[SMTP / Mailpit]
```

```text
src/main/java/com/example/busbooking/
├── core/          # Trips, seat capacity, bookings
├── catalogue/     # Locations, routes, operators, vehicles
├── discovery/     # Trip search and details
├── identity/      # Accounts, authentication, OTP, TOTP, security
├── notification/  # Email notification jobs
├── audit/         # Audit logging, search and retention
├── workflows/     # Cross-module use cases
└── platform/      # Shared technical infrastructure
```

| Thành phần | Công nghệ và cách sử dụng |
|---|---|
| Backend | **Java 21, Spring Boot**, build/chạy bằng Maven Wrapper |
| Database | PostgreSQL 16, Spring Data JPA và Flyway V1–V5. Schema `public` cho nghiệp vụ, `audit` cho nhật ký. Chỉ profile `dev` mặc định nạp dữ liệu demo. |
| Bảo mật | **Spring Security, JWT, BCrypt**, email OTP, [refresh cookie và CSRF](docs-improvement/phase-2/adr/ADR-011-browser-sessions.md), 2FA cho `ADMIN` |
| Tích hợp | **SMTP** gửi OTP; **Mailpit** hỗ trợ kiểm tra email khi phát triển |
| API và kiểm thử | REST/JSON, Springdoc OpenAPI/Swagger, JUnit, Mockito, Locust |
| Môi trường | **Docker Compose** (`compose.yaml`: PostgreSQL, backend, frontend Nginx, Mailpit; `--profile metrics` thêm Prometheus + postgres-exporter khi kiểm tải; `--profile dashboard` thêm Grafana); overlay nhiều backend + Redis và HTTPS trong `deploy/`; cấu hình deploy cloud `render.yaml`; CI GitHub Actions |

> **Khởi tạo trên PostgreSQL trống.** Xem [quyền chạy Flyway và dữ liệu demo](docs-improvement/06-running-guide.md#khởi-tạo-và-phân-quyền-postgresql) trước khi dùng DB có lịch sử khác.

## 4. Cấu hình và chạy nhanh (có thể xem chi tiết tại [Running Guide](docs-improvement/06-running-guide.md))

**Cần có:** JDK 21, PostgreSQL, SMTP (có thể dùng Mailpit) và source code chứa `pom.xml`, `mvnw.cmd`.

1. Chuẩn bị database PostgreSQL và SMTP; xác nhận địa chỉ/cổng đang sử dụng.
2. Cấu hình `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD`, ba secret độc lập `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET` và các biến `SMTP_*`. Với Maven hoặc IDE, khai báo các biến trực tiếp trong phiên shell hoặc cấu hình chạy. [Running Guide](docs-improvement/06-running-guide.md)
3. Từ thư mục gốc repository, chạy:

   ```powershell
   $env:SPRING_PROFILES_ACTIVE = "dev"
   .\mvnw.cmd spring-boot:run '-Dspring-boot.run.jvmArguments=-Duser.timezone=Asia/Ho_Chi_Minh'
   ```

Khi kết nối database thành công, **Flyway kiểm tra/áp dụng các migration** khi ứng dụng khởi động. Với cấu hình local cổng `8085`, mở [Swagger UI](http://localhost:8085/swagger-ui/index.html) để thử API. Repository có `compose.yaml` (project `busbooking`) cho PostgreSQL, backend, frontend Nginx và Mailpit: sao chép `.env.docker.example` thành `.env`, điền secret, rồi chạy:

```powershell
docker compose up -d --build
```

Giao diện ở `http://localhost:5173`, backend publish `127.0.0.1:8086`, Mailpit `127.0.0.1:8026`. Profile `dev` có sẵn tài khoản demo `demo@busbooking.local` (USER) và `admin@busbooking.local` (ADMIN), mật khẩu `matkhau123`. Giao diện quản trị ở `http://localhost:5173/admin.html`. ADMIN phải thiết lập 2FA và đăng nhập lại với mã xác thực mới có thể sử dụng các API quản trị. Xem cổng và hạn chế SMTP của profile `dev` tại [Running Guide](docs-improvement/06-running-guide.md).

## 5. API và kiểm thử

- Tài liệu api đầy đủ: [thiết kế API](docs-improvement/04-api-design.md); Swagger cung cấp đặc tả tại `http://localhost:8085/v3/api-docs` khi backend chạy và docs được bật.
- **File api json:** [api json file](docs-improvement/openapi.json)

- **Kiểm thử tự động:** JUnit/Mockito và integration test; chạy `.\mvnw.cmd test` sau khi khởi động **database test riêng** (`busbooking_test` trên `127.0.0.1:55433`, biến `TEST_DB_*`) như Running Guide mục 6.7.
- **Load test Pha 1 (Kaggle CPU, Locust):** tại 20 người dùng ảo, snapshot CSV ghi GET **2.834 request / 48,01 RPS**, POST **2.789 / 47,21 RPS**; console cuối lượt ghi tương ứng **2.864 / 48,05 RPS** và **2.816 / 47,16 RPS**. Cả hai nguồn ghi 0 lỗi; nguyên nhân chênh lệch và mốc thống kê chuẩn **chưa xác minh**. Đây là *baseline thử nghiệm*, không phải giới hạn hiệu năng của hệ thống. Xem [tổng quan kiểm thử tải](load-tests/README.md) và [baseline Pha 1](load-tests/phase1-baseline/README.md).

## 6. Tài liệu chi tiết và bàn giao Pha 2

| Tài liệu | Nội dung |
|---|---|
| [1 Tổng quan và yêu cầu hệ thống](docs-improvement/01-overview-and-requirements.md) | Yêu cầu, actors, nghiệp vụ |
| [2 Thiết kế database](docs-improvement/02-database-design.md) | ERD, ràng buộc, Flyway migrations |
| [3 Kiến trúc hệ thống](docs-improvement/03-system-architecture.md) | Thành phần, kiến trúc và hướng phụ thuộc |
| [4 Thiết kế API](docs-improvement/04-api-design.md) | Các API, phân quyền và hợp đồng |
| [5 Tổ chức mã nguồn](docs-improvement/05-source-code-design.md) | Tổ chức packages, services, ports và adapters |
| [6 Hướng dẫn chạy](docs-improvement/06-running-guide.md) | Cấu hình, khởi chạy, kiểm tra và xử lý lỗi |
| [Đối chiếu database](docs-improvement/phase-2/adr/ADR-010-module-schema.md) | [Ánh xạ Java và schema](docs-improvement/phase-2/verification-report.md#đối-chiếu-java-với-schema), [truy vết yêu cầu](docs-improvement/phase-2/verification-report.md#truy-vết-yêu-cầu-đến-dữ-liệu), [kiểm tra chỉ mục](load-tests/sql/README.md) |
| [Hồ sơ Phase 2](docs-improvement/phase-2/) | [So sánh với bản gốc](docs-improvement/phase-2/README.md#so-sánh-với-bản-gốc), [Kết quả & benchmark](docs-improvement/phase-2/verification-report.md), [Đối chiếu tiêu chuẩn](docs-improvement/phase-2/standards-compliance.md) |
| [Biểu đồ hệ thống](docs-improvement/phase-2/diagrams/) | Use Case, System Architecture, ERD (Mermaid/PlantUML/DBML), Sequence và Deployment |
| [Kiểm thử tải (Pha 2 & Pha 1)](load-tests/README.md) | Tổng quan bộ kiểm tải Pha 2, soak và link baseline Pha 1 |
| [Monitoring tùy chọn](deploy/observability/README.md) | Health/log mặc định, metrics và dashboard chỉ bật khi cần |
| [Kế hoạch nghiệm thu tải Pha 2](load-tests/ACCEPTANCE.md) | Quy trình smoke, acceptance, tìm ngưỡng động và đối soát dữ liệu |
| [Hướng dẫn baseline Pha 1](load-tests/phase1-baseline/scripts/load_testing.md) | Hướng dẫn chạy Locust Pha 1, tạo fixture và phân tích kết quả |

Bản tài liệu gốc của upstream được giữ nguyên, chỉ đọc, trong [`docs-upstream/`](docs-upstream/).

> **Lưu ý:** Không commit `.env`, mật khẩu, JWT/OTP secret hay dữ liệu cá nhân thật. Khi thay đổi database, tạo migration Flyway mới thay vì sửa migration đã áp dụng.
