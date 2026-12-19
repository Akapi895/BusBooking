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

**Bản tích hợp `102b973`** — [Kết quả Kaggle trên cùng cặp JAR](load-tests/results/kaggle-102b973.md) · [CSV từng lượt](load-tests/results/kaggle-102b973.csv). P95 đặt vé chuyến thường khi có tranh ghế giảm 72,5%. Đặt vé ở Write, Normal, High và Soak chậm hơn. Cả 90 hành trình USER hoàn tất.

**Trước khi tích hợp** — Kaggle CPU, ngày 16–17/12/2026. Các cột Phase 1 và Phase 2 là trung vị P95 của những vòng A/B hợp lệ. Giá trị thấp hơn nghĩa là phản hồi nhanh hơn.

| Kịch bản | Thao tác | Phase 1 (ms) | Phase 2 (ms) | Thay đổi | Cặp hợp lệ |
|---|---|---:|---:|---:|---:|
| Read | Tìm tuyến theo ngày | 12,06 | 5,82 | Giảm 51,7% | 3/3 |
| Write | Đặt vé thành công | 17,92 | 23,33 | Tăng 30,2% | 3/3 |
| Normal | Tìm tuyến theo ngày | 13,12 | 5,64 | Giảm 57,0% | 3/3 |
| Normal | Đặt vé thành công | 24,80 | 28,62 | Tăng 15,4% | 3/3 |
| High | Tìm tuyến theo ngày | 15,20 | 3,72 | Giảm 75,5% | 3/3 |
| High | Đặt vé thành công | 24,56 | 21,83 | Giảm 11,1% | 3/3 |
| Peak | 500 lượt đọc và 10 lượt đặt/s | — | — | Chưa đủ dữ liệu | 0/3 |
| Hotspot | Đặt vé chuyến thường khi có tranh ghế | 2.804,12 | 656,80 | Giảm 76,6% | 2/3 |
| Hotspot | Đặt vé thành công trên chuyến nóng | 2.393,95 | 1.419,04 | Giảm 40,7% | 2/3 |
| Soak · 60 phút | Tìm tuyến theo ngày | 10,92 | 5,15 | Giảm 52,8% | 1/1 |
| Soak · 60 phút | Đặt vé thành công | 11,76 | 17,80 | Tăng 51,4% | 1/1 |

- **Đặt vé** ở Phase 1 hoàn tất trong một lần gọi. Phase 2 giữ ghế rồi xác nhận. Hai bước này làm thay đổi khối lượng công việc của mỗi lượt đặt.
- **Peak** dừng sớm ở Phase 1 trong cả ba vòng. Phase 2 hoàn tất 183.600/183.600 thao tác, trong đó 183.597 kết thúc trong cửa sổ đo. Không ghi nhận lỗi khi khởi động hoặc trong lúc đo.
- **ASR-02** đạt [3/3 cặp local](load-tests/results/asr02-steady-78d0e088.csv) trên một JVM sau 30 giây tải Normal. P95 giữ ghế chuyến thường khi tranh chấp từ 101,67 đến 159,74 ms. Đo riêng giai đoạn khởi động theo ASR-03.

Các kịch bản dùng ba bản JAR Phase 2 trước khi tích hợp vào `dev` tại `102b973`. Xem [phiên bản, kết quả từng vòng và giới hạn so sánh](docs-improvement/08-verification-and-validation.md#84-đánh-giá-hiệu-năng). [Baseline Locust Phase 1](load-tests/phase1-baseline/README.md) dùng mô hình tải khác nên được báo cáo riêng.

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
