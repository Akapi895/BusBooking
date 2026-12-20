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
| **ADMIN** | Sau khi bật 2FA và đăng nhập lại, quản lý nhà xe, phương tiện, địa điểm, tuyến đường, chuyến xe, tra cứu booking, đánh dấu đã hoàn tiền và [xem nhật ký kiểm toán](docs-improvement/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) |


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
├── reservation/   # Trips, seat inventory, bookings
├── reporting/     # Administrative dashboard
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
| Database | PostgreSQL 16, Spring Data JPA và Flyway V1–V14. Schema `public` cho nghiệp vụ, `audit` cho nhật ký. Chỉ profile `dev` mặc định nạp dữ liệu demo. |
| Bảo mật | **Spring Security, JWT, BCrypt**, email OTP, [refresh cookie và CSRF](docs-improvement/adr/ADR-011-secure-browser-sessions.md), 2FA cho `ADMIN` |
| Tích hợp | **SMTP** gửi OTP; **Mailpit** hỗ trợ kiểm tra email khi phát triển |
| API và kiểm thử | REST/JSON, Springdoc OpenAPI/Swagger, JUnit, Mockito, Locust |
| Môi trường | **Docker Compose** (`compose.yaml`: PostgreSQL, backend, frontend Nginx, Mailpit; `--profile metrics` thêm Prometheus + postgres-exporter khi kiểm tải; `--profile dashboard` thêm Grafana); overlay nhiều backend + Redis và HTTPS trong `deploy/`; cấu hình deploy cloud `render.yaml`; CI GitHub Actions |

> **Khởi tạo trên PostgreSQL trống.** Xem [quyền chạy Flyway và dữ liệu demo](docs-improvement/07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql) trước khi dùng DB có lịch sử khác.

## 4. Cấu hình và chạy nhanh (có thể xem chi tiết tại [Triển khai cục bộ](docs-improvement/07-deployment-and-operations.md#73-local-deployment))

Cài Docker và Docker Compose, sao chép `.env.docker.example` thành `.env` và điền các giá trị theo [hướng dẫn cấu hình](docs-improvement/07-deployment-and-operations.md#72-cấu-hình-hệ-thống-system-configuration). Khởi động PostgreSQL, backend, frontend và Mailpit bằng lệnh sau.

```powershell
docker compose up -d --build
```

Giao diện ở `http://localhost:5173`, backend publish `127.0.0.1:8086`, Mailpit `127.0.0.1:8026`. Profile `dev` có sẵn tài khoản demo `demo@busbooking.local` (USER) và `admin@busbooking.local` (ADMIN), mật khẩu `matkhau123`. Giao diện quản trị ở `http://localhost:5173/admin.html`. ADMIN phải thiết lập 2FA và đăng nhập lại với mã xác thực mới có thể sử dụng các API quản trị; lần thiết lập đầu của tài khoản demo nhập mã `DE0000000000000000000001`. Xem hướng dẫn cấu hình Mailpit tại mục [Triển khai cục bộ](docs-improvement/07-deployment-and-operations.md#73-local-deployment).

Xem [hướng dẫn gỡ lỗi backend bằng IDE](docs-improvement/06-code-organization.md#67-gỡ-lỗi-backend-bằng-ide).

## 5. API và kiểm thử

- [Thiết kế API](docs-improvement/05-api-design.md) · [Đặc tả OpenAPI](docs-improvement/openapi.json) · [OpenAPI local](http://localhost:8086/v3/api-docs) khi bật Springdoc
- [Kiểm thử tự động trên database riêng](docs-improvement/08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động) · [Hướng dẫn kiểm tải](load-tests/README.md)

### So sánh hiệu năng Phase 1 và Phase 2

Kaggle CPU, 19–20/12/2026 (UTC) · Phase 1 `176facf` và Phase 2 `1d9940a` · **15/18 cặp đo hợp lệ, 42/42 lượt đối soát dữ liệu đạt**.

| Kịch bản | Thao tác | P95 Phase 1 | P95 Phase 2 | Thay đổi theo cặp |
|---|---|---:|---:|---:|
| S1 Normal | Đặt vé | 24,04 ms | 28,23 ms | Tăng 17,4% |
| S1 High | Tìm theo điểm đi và đến | 14,74 ms | 3,34 ms | Giảm 77,4% |
| S1 Peak | Đặt vé | Dừng sớm cả 3 vòng | 21,25 ms | Thiếu đối chứng |
| S2 Hotspot | Đặt vé chuyến thường khi có tranh ghế | 2.575,55 ms | 392,81 ms | Giảm 83,8% |
| S3 Mixed | Tìm theo điểm đi và đến | 14,37 ms | 3,13 ms | Giảm 77,9% |
| S4 High | Toàn hành trình USER | 620,82 ms | 303,92 ms | Giảm 51,1% |

- **Comparative Performance Testing** so sánh Phase 2 với Phase 1 trên cùng kịch bản và lịch tải dự kiến. Đặt vé được đo đến khi xác nhận (`CONFIRMED`).
- **Paired Comparison** ghép hai lượt chạy theo từng vòng. Bảng ghi trung vị P95 từng phiên bản và trung vị tỷ lệ thay đổi theo cặp.
- **ASR-02 đạt 3/3 cặp** khi đo riêng đến bước giữ ghế (`HELD`). P95 chuyến thường khi có tranh ghế cao nhất là 270,82 ms, dưới ngưỡng 500 ms.
- **ASR-03 mới đạt một phần.** Phase 2 đạt 12/12 lượt `fixed`. S6 chưa xác định được ngưỡng tải với độ chính xác 5%. Soak và Spike dùng mốc tải tham chiếu riêng.
- **[S8 · User Scalability ở 200 VU](docs-improvement/08-verification-and-validation.md#user-scalability-ở-200-vu)** · Sau bản sửa timeout qua JPA, `1586bcf4` đạt [3/3 lượt](load-tests/results/kaggle-s8-1586bcf4-user-200.csv) trên 3 JVM mới. Trung vị P95 đọc/ghi là **28/35 ms**, thông lượng 576,57 request/s. Không có lỗi trong 207.767 request đo ổn định. Khi tăng tải có 4 phản hồi 503 và không có HTTP 500. Lần này chỉ đo mức 200 VU.

[Phương pháp, kết quả S1–S8 và giới hạn](docs-improvement/08-verification-and-validation.md#84-đánh-giá-hiệu-năng) · [Đối soát 18 cặp](load-tests/results/kaggle-1d9940a/pairs.csv) · [Ma trận nghiệm thu ASR](docs-improvement/08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)

## 6. Tài liệu dự án

Xem [mục lục tài liệu](docs-improvement/README.md) hoặc đọc theo [trình tự phân tích kiến trúc](docs-improvement/README.md#từ-bài-toán-đến-quyết-định-kiến-trúc).

| Tài liệu | Nội dung |
|---|---|
| [01 · Tổng quan và yêu cầu](docs-improvement/01-overview-and-requirements.md) | Ai sử dụng hệ thống và những quy tắc nào phải được bảo đảm? |
| [02 · Các yếu tố chi phối kiến trúc](docs-improvement/02-architecture-drivers.md) | Vì sao chọn [7 đặc tính](docs-improvement/02-architecture-drivers.md#224-thứ-tự-ưu-tiên-characteristics-prioritization) và [8 ASR](docs-improvement/02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability) liên quan đến quyết định nào? |
| [03 · Kiến trúc hệ thống](docs-improvement/03-system-architecture.md) | [27 Logical Components](docs-improvement/03-system-architecture.md#321-thành-phần-logic-logical-components) được [phân bổ vào 9 module](docs-improvement/03-system-architecture.md#331-phân-chia-module-module-decomposition) ra sao? [Ánh xạ 26 FR và 20 BR](docs-improvement/03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) |
| [04 · Thiết kế cơ sở dữ liệu](docs-improvement/04-database-design.md) | Bảng, ràng buộc, chỉ mục và migration nằm ở đâu? |
| [05 · Thiết kế API](docs-improvement/05-api-design.md) | Client gọi API nào và cần quyền gì? |
| [06 · Tổ chức mã nguồn](docs-improvement/06-code-organization.md) | Từ một yêu cầu HTTP, cần tìm đến lớp và kiểm thử nào? |
| [07 · Triển khai và vận hành](docs-improvement/07-deployment-and-operations.md) | Hướng dẫn Local Deployment, Cloud Deployment, giám sát và khôi phục hệ thống |
| [08 · Kiểm chứng và đánh giá](docs-improvement/08-verification-and-validation.md) | Bằng chứng nào hỗ trợ từng yêu cầu và còn thiếu phép đo nào? |
| [Đối chiếu database](docs-improvement/adr/ADR-010-manage-data-ownership-and-schema.md) | [Ánh xạ Java và schema](docs-improvement/08-verification-and-validation.md#đối-chiếu-java-với-schema), [truy vết yêu cầu](docs-improvement/08-verification-and-validation.md#truy-vết-yêu-cầu-đến-dữ-liệu), [kiểm tra chỉ mục](load-tests/sql/README.md) |
| [ADR-001 · Lựa chọn kiểu kiến trúc](docs-improvement/adr/ADR-001-adopt-modular-monolith.md) | [Đặc tính kiến trúc](docs-improvement/02-architecture-drivers.md), [kiến trúc logic](docs-improvement/03-system-architecture.md#32-kiến-trúc-logic-logical-architecture), [các quyết định kiến trúc](docs-improvement/adr/README.md) |
| [Biểu đồ hệ thống](docs-improvement/diagrams/) | Use Case, [Logical Components](docs-improvement/diagrams/logical-components/), System Architecture, ERD (Mermaid/PlantUML/DBML), Sequence và Deployment |
| [Hướng dẫn kiểm tải](load-tests/README.md) | Chuẩn bị kit Kaggle, chạy từng bài, đối soát và lưu bằng chứng |
| [Monitoring tùy chọn](deploy/observability/README.md) | Health/log mặc định, metrics và dashboard chỉ bật khi cần |
| [Kế hoạch kiểm thử hiệu năng Phase 2](load-tests/ACCEPTANCE.md) | Mục tiêu, rủi ro, mô hình tải, tiêu chí theo ASR và điều kiện so sánh với Phase 1 |
| [Hướng dẫn baseline Pha 1](load-tests/phase1-baseline/scripts/load_testing.md) | Hướng dẫn chạy Locust Pha 1, tạo fixture và phân tích kết quả |

Bản tài liệu gốc của upstream được giữ nguyên, chỉ đọc, trong [`docs-upstream/`](docs-upstream/).

> **Lưu ý:** Không commit `.env`, mật khẩu, JWT/OTP secret hay dữ liệu cá nhân thật. Khi thay đổi database, tạo migration Flyway mới thay vì sửa migration đã áp dụng.
