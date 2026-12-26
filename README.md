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
| **ADMIN** | Sau khi bật 2FA và đăng nhập lại, quản lý nhà xe, phương tiện, địa điểm, tuyến đường, chuyến xe, tra cứu booking, đánh dấu đã hoàn tiền và [xem nhật ký kiểm toán](docs/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) |


## 3. Kiến trúc, công nghệ và tổ chức mã nguồn

BusBooking là **Modular Monolith**, kết hợp kiến trúc phân lớp (**Layered Architecture**) với **Ports and Adapters**. Controller tiếp nhận HTTP; Business xử lý nghiệp vụ qua các interface (*ports*); adapter hiện thực truy cập dữ liệu, bảo mật và gửi email.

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
| Cơ sở dữ liệu | PostgreSQL 16, Spring Data JPA và Flyway V1–V5. Schema `public` cho nghiệp vụ, `audit` cho nhật ký. Chỉ profile `dev` mặc định nạp dữ liệu demo. |
| Bảo mật | **Spring Security, JWT, BCrypt**, email OTP, [refresh cookie và CSRF](docs/09-security-architecture.md#xác-thực-và-phiên), 2FA cho `ADMIN` |
| Tích hợp | **SMTP** gửi OTP; **Mailpit** hỗ trợ kiểm tra email khi phát triển |
| API và kiểm thử | REST/JSON, Springdoc OpenAPI/Swagger, JUnit, Mockito, Locust |
| Môi trường | **Docker Compose** (`compose.yaml`: PostgreSQL, backend, frontend Nginx, Mailpit); overlay nhiều backend + Redis và HTTPS trong `deploy/`; CI GitHub Actions |

> **Khởi tạo trên PostgreSQL trống.** Xem [quyền chạy Flyway và dữ liệu demo](docs/07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql) trước khi dùng DB có lịch sử khác.

## 4. Cấu hình và chạy nhanh (có thể xem chi tiết tại [Triển khai cục bộ](docs/07-deployment-and-operations.md#73-triển-khai-cục-bộ-local-deployment))

Cài Docker và Docker Compose, sao chép `.env.docker.example` thành `.env` và điền các giá trị theo [hướng dẫn cấu hình](docs/07-deployment-and-operations.md#72-cấu-hình-hệ-thống-system-configuration). Khởi động PostgreSQL, backend, frontend và Mailpit bằng lệnh sau.

```powershell
docker compose up -d --build
```

Giao diện ở `http://localhost:5173`, backend publish `127.0.0.1:8086`, Mailpit `127.0.0.1:8026`. Profile `dev` có sẵn tài khoản demo `demo@busbooking.local` (USER) và `admin@busbooking.local` (ADMIN), mật khẩu `matkhau123`. Giao diện quản trị ở `http://localhost:5173/admin.html`. ADMIN phải thiết lập 2FA và đăng nhập lại với mã xác thực mới có thể sử dụng các API quản trị; lần thiết lập đầu của tài khoản demo nhập mã `DE0000000000000000000001`. Xem hướng dẫn cấu hình Mailpit tại mục [Triển khai cục bộ](docs/07-deployment-and-operations.md#73-triển-khai-cục-bộ-local-deployment).

## 5. API và kiểm thử

- [Thiết kế API](docs/05-api-design.md) · [Đặc tả OpenAPI](docs/openapi.json) · [OpenAPI local](http://localhost:8086/v3/api-docs) khi bật Springdoc
- [Kiểm thử tự động trên database riêng](src/test/README.md#chạy-lại-các-kiểm-tra-tự-động) · [Hướng dẫn kiểm tải](load-tests/README.md)

[CI trên `dev` · `1d45844`](src/test/README.md#ci-trên-nhánh-dev) đạt 3/3 job. [Nghiệm thu kiến trúc](docs/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) tách kết quả từng mức tải và trạng thái phiên đầy đủ.

### So sánh hiệu năng Phase 1 và Phase 2

Kaggle CPU · `97886a6` → `370ee33` · [50/60 cặp hợp lệ](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/pairs.csv) · [140/140 lượt đối soát DB đạt](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/reconciliation.csv).

**Mean ± Std** của P95 từng vòng (n = 10, độ lệch chuẩn mẫu). Mức giảm tính riêng từng cặp rồi tổng hợp. Số âm nghĩa là Phase 2 chậm hơn. Đặt vé đo đến `CONFIRMED`.

| Kịch bản | Thao tác | P95 Phase 1 (ms) | P95 Phase 2 (ms) | Giảm theo cặp (%) |
|---|---|---:|---:|---:|
| S1 Normal | Đặt vé | 23,51 ± 1,41 | 26,06 ± 1,31 | -11,1 ± 7,9 |
| S1 High | Tìm chuyến | 15,65 ± 0,91 | 3,84 ± 0,15 | 75,4 ± 1,4 |
| S1 Peak | Đặt vé | Dừng sớm | 25,80 ± 2,43 | Thiếu đối chứng |
| S2 Hotspot | Đặt vé chuyến thường khi tranh ghế | 2.670,66 ± 118,89 | 416,48 ± 53,42 | 84,4 ± 2,3 |
| S3 Mixed | Tìm chuyến | 21,52 ± 4,17 | 4,90 ± 0,49 | 76,8 ± 2,6 |
| S4 High | Toàn hành trình USER | 377,49 ± 46,08 | 232,35 ± 16,41 | 37,5 ± 10,1 |

- **S1 Normal** · P95 đặt vé tăng 2,55 ms (+11,1%), chi tiết chuyến tăng 0,40 ms (+9,1%). Cả hai giảm ở High.
- **[S3 Mixed](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s3-freshness.csv)** · 24.000 lượt kiểm tra sau xác nhận trên mỗi phiên bản, không ghi nhận tồn ghế cũ.
- **[S5 Soak](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s5-soak.csv)** · 171 VU trong 60 phút, 0 lỗi ngoài dự kiến. [RSS Java](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s5-resources.csv) tăng 0,8% giữa 10 phút đầu và cuối.
- **[S6 Mixed](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s6-capacity.csv)** · 264 VU đạt 3/3 với 658,12 ± 17,44 request/s. 277 VU vượt SLO đọc cả ba lượt.

**S7 · `370ee33`** · [3/3 lượt xác nhận](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s7-confirmation.csv) với 52 → 528 → 52 VU. P95 đọc vượt SLO ở đỉnh. Phục hồi trong **8,33 ± 1,15 giây**. Sau khi về 52 VU, P95 đọc/ghi là 9,00 ± 1,00 / 13,67 ± 2,08 ms.

**S8 · `370ee33`** · [Phiên đầy đủ đạt 23/24](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s8-full.csv). [Chạy riêng 20 lượt giữ ghế/s đạt 3/3](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-370ee33/s8-transaction20.csv), P95 giữ ghế **17,30 ± 1,28 ms**. Phiên gốc có 130 phản hồi 503 trước đo, trong đó 104 ở lượt dừng sớm. Phiên riêng đủ 7.200 lượt giữ ghế, 0 lỗi 500/503 trước đo và 0 lỗi khi đo.

[Kết quả và giới hạn S1–S8](load-tests/RESULTS.md)

**[Nguồn tham chiếu kiểm tải](load-tests/TEST-PLAN.md#1-tổng-quan)**

- **Quy trình và thiết kế** · [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) · [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) · [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33)
- **Đo lường và so sánh** · [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) · [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) · [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html)

## 6. Tài liệu dự án

Xem [mục lục tài liệu](docs/README.md) hoặc đọc theo [trình tự phân tích kiến trúc](docs/README.md#từ-bài-toán-đến-quyết-định-kiến-trúc).

### Đọc tài liệu bằng MkDocs

Dùng Python 3.12 và chạy từ thư mục gốc. Môi trường Python và site tĩnh được tạo trong `target/`.

```powershell
python -m venv target/mkdocs-env
.\target\mkdocs-env\Scripts\python.exe -m pip install -r requirements-docs.txt
.\target\mkdocs-env\Scripts\python.exe -m mkdocs serve
```

Mở [BusBooking Docs](http://127.0.0.1:8000/) để tìm kiếm, xem sơ đồ Mermaid và tra cứu kết quả kiểm thử. MkDocs đọc trực tiếp [các chương](docs/README.md), [tài liệu kiểm tải](load-tests/README.md) và [hướng dẫn kiểm thử](src/test/README.md).

Để kiểm tra liên kết nội bộ và tạo site tĩnh trong `target/site-docs/`, chạy `.\target\mkdocs-env\Scripts\python.exe -m mkdocs build --strict`. Trên Linux và macOS, dùng `target/mkdocs-env/bin/python` thay cho đường dẫn Python trên Windows.

| Tài liệu | Nội dung |
|---|---|
| [01 · Tổng quan và yêu cầu hệ thống](docs/01-overview-and-requirements.md) | Ai sử dụng hệ thống và những quy tắc nào phải được bảo đảm? |
| [02 · Các yếu tố chi phối kiến trúc](docs/02-architecture-drivers.md) | [3 động lực thiết kế](docs/02-architecture-drivers.md#21-ba-động-lực-thiết-kế-design-drivers), [6 đặc tính](docs/02-architecture-drivers.md#22-đặc-tính-kiến-trúc-architecture-characteristics), [8 ASR](docs/02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) và các yêu cầu liên quan. |
| [03 · Kiến trúc hệ thống](docs/03-system-architecture.md) | [27 thành phần logic](docs/03-system-architecture.md#321-thành-phần-logic-logical-components) được [phân bổ vào 9 module](docs/03-system-architecture.md#33-kiến-trúc-module-module-architecture) ra sao? [Ánh xạ 26 FR và 20 BR](docs/03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) |
| [04 · Thiết kế cơ sở dữ liệu](docs/04-database-design.md) | Bảng, ràng buộc, chỉ mục và migration nằm ở đâu? |
| [05 · Thiết kế API](docs/05-api-design.md) | Client gọi API nào và cần quyền gì? |
| [06 · Tổ chức mã nguồn](docs/06-code-organization.md) | Từ một yêu cầu HTTP, cần tìm đến lớp và kiểm thử nào? |
| [07 · Triển khai và vận hành](docs/07-deployment-and-operations.md) | Triển khai cục bộ và tự quản lý, giám sát và khôi phục hệ thống |
| [08 · Kiểm chứng và đánh giá](docs/08-verification-and-validation.md) | Bằng chứng nào hỗ trợ từng yêu cầu và còn thiếu phép đo nào? |
| [09 · Kiến trúc bảo mật](docs/09-security-architecture.md) | Hệ thống bảo vệ dữ liệu, phiên và quyền truy cập ra sao? |
| [Đối chiếu cơ sở dữ liệu](docs/04-database-design.md#41-tổng-quan-overview) | [Ánh xạ Java và schema](src/test/README.md#đối-chiếu-java-với-schema), [truy vết yêu cầu](src/test/README.md#truy-vết-yêu-cầu-đến-dữ-liệu), [kiểm tra chỉ mục](load-tests/sql/README.md) |
| [Kiểu kiến trúc](docs/03-system-architecture.md#31-tổng-quan-kiến-trúc-architecture-overview) | [Đặc tính kiến trúc](docs/02-architecture-drivers.md), [kiến trúc logic](docs/03-system-architecture.md#32-kiến-trúc-logic-logical-architecture), [ranh giới module](docs/03-system-architecture.md#332-ranh-giới-và-giao-tiếp-giữa-các-module) |
| [Sơ đồ hệ thống](docs/diagrams/) | Ca sử dụng, [thành phần logic](docs/diagrams/logical-components/), kiến trúc hệ thống, ERD, trình tự API, triển khai và luồng dữ liệu bảo mật |
| [Hướng dẫn kiểm tải](load-tests/README.md) | Chuẩn bị kit Kaggle, chạy từng bài, đối soát và lưu bằng chứng |
| [Kế hoạch kiểm thử hiệu năng Phase 2](load-tests/TEST-PLAN.md) | Mục tiêu, rủi ro, mô hình tải, tiêu chí theo ASR và điều kiện so sánh với Phase 1 |
| [Hướng dẫn kiểm tải baseline Phase 1](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/phase1-baseline/scripts/load_testing.md) | Chạy Locust, tạo dữ liệu mẫu và phân tích kết quả |

[Tài liệu Phase 1](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae/docs) nằm trong repository gốc tại commit `fd6b5f3`.

> **Lưu ý:** Không commit `.env`, mật khẩu, JWT/OTP secret hay dữ liệu cá nhân thật. Khi thay đổi database, tạo migration Flyway mới thay vì sửa migration đã áp dụng.
