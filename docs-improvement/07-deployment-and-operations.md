# 7. Triển khai và vận hành (Deployment and Operations)

- [7.1. Tổng quan triển khai](#71-tổng-quan-triển-khai-deployment-overview)
- [7.2. Cấu hình hệ thống](#72-cấu-hình-hệ-thống-system-configuration)
- [7.3. Local Deployment](#73-local-deployment)
- [7.4. Cloud Deployment](#74-cloud-deployment)
- [7.5. Giám sát và xác minh](#75-giám-sát-và-xác-minh-monitoring-and-verification)
- [7.6. Quản trị hệ thống](#76-quản-trị-hệ-thống-system-administration)
- [7.7. Xử lý sự cố và khôi phục](#77-xử-lý-sự-cố-và-khôi-phục-troubleshooting-and-recovery)

## 7.1. Tổng quan triển khai (Deployment Overview)

| Thành phần | [Local Deployment](#73-local-deployment) | [Cloud Deployment](#74-cloud-deployment) | [Self-hosted Deployment](#self-hosted-deployment) |
|---|---|---|---|
| Điều kiện | Docker với Linux containers và Compose | Quyền cấu hình GitHub Actions, Render, Neon và SMTP | Máy chủ riêng, Docker Compose, tên miền và chứng chỉ TLS |
| Frontend | Nginx trên cổng `5173` | Render Static Site | Nginx trên cổng `80` và `443` |
| Backend | Spring Boot, `dev` | Render Web Service, `prod` | Spring Boot, `prod` |
| PostgreSQL | PostgreSQL 16, volume `busbooking_data` | Neon, kết nối trực tiếp qua TLS | PostgreSQL 16, volume riêng trên máy chủ |
| Email | Mailpit | Resend SMTP qua STARTTLS | SMTP có xác thực |
| Giới hạn thân yêu cầu HTTP | 1 MiB khi qua Nginx trên `5173`. Cổng API `8086` đi thẳng đến backend | Chưa xác minh giới hạn trên Render Static Site và Web Service | 1 MiB khi qua [Nginx](../deploy/nginx/nginx-app.conf) của dự án |

- **Backend** — Mỗi tiến trình chạy đủ [9 module và 27 thành phần logic](03-system-architecture.md#321-thành-phần-logic-logical-components).
- **Định tuyến** — Frontend chuyển tiếp `/api/*` đến backend. Xem [sơ đồ triển khai](diagrams/deployment/README.md).

## 7.2. Cấu hình hệ thống (System Configuration)

### Biến môi trường

| Nhóm | Biến môi trường | Quy tắc |
|---|---|---|
| Kết nối ứng dụng | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Tài khoản chỉ có quyền cần thiết để chạy ứng dụng |
| Flyway | `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` | Tài khoản sở hữu đối tượng trong cùng cơ sở dữ liệu. Trong Compose, chỉ service `migrate` nhận hai biến này |
| Ký JWT | `JWT_SECRET` | Khóa Base64, tối thiểu 32 byte sau giải mã |
| Xác minh OTP qua email | `EMAIL_OTP_SECRET` | Khóa Base64 độc lập, tối thiểu 32 byte sau giải mã |
| Mã hóa dữ liệu | `OTP_OUTBOX_SECRET` | Khóa Base64 độc lập, đúng 32 byte sau giải mã |
| Gửi thư | `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS` | Cấu hình theo máy chủ SMTP của môi trường |

Docker Compose dùng `.env` cho [compose.yaml](../compose.yaml), Render dùng [render.yaml](../render.yaml) cho dịch vụ API.

### Tham số vận hành

| Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|
| `JWT_EXPIRATION_MS` | `900000` (15 phút) | Thời hạn của access token. |
| `JWT_REFRESH_EXPIRATION_MS` | `604800000` (7 ngày) | Thời hạn phiên `USER`, tính từ lúc đăng nhập. Mỗi lần làm mới giữ nguyên hạn này. |
| `AUTH_ADMIN_SESSION_IDLE` | `30m` | Phiên `ADMIN` kết thúc khi không làm mới trong khoảng này. Đo từ lần cấp refresh token gần nhất. Giao diện chỉ làm mới khi access token (15 phút) hết hạn, nên trên thực tế ADMIN bị đăng xuất sau khoảng 15–30 phút không thao tác. |
| `AUTH_ADMIN_SESSION_ABSOLUTE` | `12h` | Thời hạn tối đa của phiên `ADMIN` kể từ khi đăng nhập, không vượt `JWT_REFRESH_EXPIRATION_MS`. Phải lớn hơn hoặc bằng `AUTH_ADMIN_SESSION_IDLE`. |
| `APP_MIGRATE_ONLY` | `false` | `true`: chạy Flyway và preflight rồi thoát, không mở cổng HTTP và không chạy tác vụ nền. Dùng cho service `migrate` hoặc bước tiền triển khai. |
| `AUTH_BCRYPT_MAX_CONCURRENT` | `0` (tự động) | Số phép BCrypt chạy đồng thời trên mỗi JVM. Tự động dùng số bộ xử lý JVM nhận diện trừ 1, tối thiểu 1. Giá trị dương đặt giới hạn cố định. [Cơ chế chờ](adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt). |
| `DB_CONNECTION_TIMEOUT_MS` | 500 ms | Thời gian chờ lấy kết nối từ HikariCP của DB chính, áp dụng cho cả các API khác. |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | 10 kết nối | Trên mỗi JVM, tìm chuyến và xem chi tiết dùng chung tối đa 60% kích thước pool, làm tròn xuống và tối thiểu 1 suất. Chờ tối đa 1 giây trước khi lấy kết nối. |
| `DB_LOCK_TIMEOUT` | `3s` | Hạn chờ khóa mặc định. Giao dịch giữ ghế đặt riêng 200 ms cho khóa và 400 ms cho từng câu SQL sau bước kiểm tra ghế. Spring đặt timeout giao dịch 1 giây. |
| `CATALOGUE_SNAPSHOT_TTL` | `30s` | Thời hạn dự phòng tính từ lần nạp hoặc xác minh gần nhất. Khi phiên bản không đổi, chỉ gia hạn. Đặt `0s` để tắt cả hai bản sao và kiểm tra phiên bản. |
| `CATALOGUE_REVISION_INTERVAL` | `1s` | Khoảng thời gian giữa hai lần kiểm tra phiên bản danh mục khi có lượt đọc. Phải lớn hơn 0. |
| `CATALOGUE_WARMUP_ENABLED` | `true` | Làm nóng API đọc trước khi báo sẵn sàng. Khi có chuyến và điểm đi phù hợp, phát thêm tối đa 96 truy vấn tìm chuyến tuần tự qua HTTP loopback. Dừng phát sau 1 giây hoặc khi có lỗi. |
| `BOOKING_WARMUP_ENABLED` | `true` | Kiểm tra yêu cầu mẫu, chạy truy vấn chỉ đọc và tạo JSON phản hồi giữ ghế. Không đăng nhập, tạo vé hay ghi vào DB. |
| `DISCOVERY_COALESCING_WAIT_MS` | 500 ms | Thời gian tối đa một yêu cầu chờ kết quả tìm chuyến dùng chung. Phải lớn hơn 0. Hết hạn trả `503` và `Retry-After: 1`. |
| `EMAIL_OUTBOX_CONCURRENCY` | 2 | Số luồng gửi SMTP đồng thời trên mỗi instance, từ 1 đến 32. |
| `EMAIL_OUTBOX_BATCH_SIZE` | 10 | Số lần gửi tối đa mỗi lô trên mỗi instance, từ 1 đến 1.000. Tính cả lần thử lại. |
| `EMAIL_OUTBOX_POLL_MS` | 1.000 ms | Thời gian chờ trước lô đầu và sau mỗi lô. Đặt số nguyên dương. |
| `BOOKING_CANCELLATION_NOTICE_MINUTES` | 30 phút trong Compose | Thời gian báo trước tối thiểu khi hủy vé. Áp dụng cho lượt giữ chỗ mới. Dùng cùng giá trị trên mọi bản sao backend. |
| `BOOKING_MAX_IN_FLIGHT_PER_TRIP` | 2 yêu cầu | Số yêu cầu giữ chỗ được xử lý đồng thời tối đa cho một chuyến trên mỗi JVM. |
| `BOOKING_MAX_IN_FLIGHT_TOTAL` | 8 yêu cầu | Số yêu cầu giữ chỗ được xử lý đồng thời tối đa trên mỗi JVM. |
| `BOOKING_MAX_WAITING` | 168 yêu cầu | Chỗ chờ tiếp nhận giao dịch trên mỗi JVM. Mặc định tối đa 160 yêu cầu được chờ ở bước lấy suất theo chuyến, tính chung tất cả chuyến. |
| `BOOKING_MAX_IN_FLIGHT_PER_USER` | 2 yêu cầu | Số yêu cầu giữ chỗ, xác nhận và hủy vé của một tài khoản được xử lý đồng thời trên mỗi JVM. Vượt mức thì trả ngay `503` kèm `Retry-After`, không chờ. |
| `BOOKING_ADMISSION_WAIT_MS` | 2.000 ms | Tổng thời gian chờ tối đa trước khi mở giao dịch giữ ghế, gồm thời gian xếp hàng theo chuyến. |
| `BOOKING_GLOBAL_WAIT_MS` | 500 ms | Giới hạn riêng cho các bước chờ suất giao dịch chung, nằm trong thời gian chờ còn lại của `BOOKING_ADMISSION_WAIT_MS`. |

Docker Compose nhận các tham số trên từ `.env`. Xem giá trị mặc định trong [application.properties](../src/main/resources/application.properties) và [compose.yaml](../compose.yaml).

### Quản lý khóa bí mật

- **Tạo khóa** — Chạy `openssl rand -base64 32` ba lần trong phiên riêng tư cho mỗi môi trường.
- **Lưu trữ** — Lưu khóa trong kho bí mật, dùng chung giữa các bản sao backend. Loại mật khẩu, khóa và `.env` khỏi Git.
- **Triển khai lại và khôi phục** — Giữ nguyên `OTP_OUTBOX_SECRET` kể cả khi hàng đợi trống. Theo cấu hình mặc định, [khóa mã hóa hàng đợi email cũng bảo vệ khóa TOTP](../src/main/java/com/example/busbooking/identity/internal/config/AuthConfig.java).

### Khởi tạo và phân quyền PostgreSQL

- **Cài đặt lần đầu** — Dùng cơ sở dữ liệu trống. Bộ V1–V5 có checksum khác lịch sử cũ, kể cả khi DB cũ cũng dừng ở V5.
- **DB đã có dữ liệu** — Kiểm tra lịch sử và checksum trước khi phát hành. Nếu khác, tạo DB mới, chạy Flyway, chuyển dữ liệu cần giữ và đối soát trước khi chuyển kết nối. Giữ DB cũ để quay lui. Không dùng `repair` hoặc sửa bảng lịch sử để bỏ qua sai lệch.
- **Render** — API chạy Flyway lúc khởi động. Chuẩn bị DB mới song song và giữ bản đang phục vụ kết nối với DB cũ cho đến khi có thể phát hành bản mới. Xem [điều kiện chuyển đổi và quay lui](#quay-lui-phiên-bản-rollback).
- **Schema** — [Flyway V1–V5](04-database-design.md#46-migration-theo-module) quản lý `public` (nghiệp vụ) và `audit` (kiểm toán) trong cùng cơ sở dữ liệu.
- **Docker Compose** — Service `migrate` dùng tài khoản chủ sở hữu để chạy Flyway rồi thoát. `backend` chỉ nhận tài khoản ứng dụng và đặt `SPRING_FLYWAY_ENABLED=false`.

```powershell
# Chạy riêng bước migration (ngoài Compose), cùng JAR với backend
$env:APP_MIGRATE_ONLY = "true"   # hoặc: java -jar app.jar --app.migrate-only=true
java -jar target/busbooking-0.0.1-SNAPSHOT.jar
```

| Vai trò PostgreSQL | Docker Compose | Yêu cầu trên môi trường production |
|---|---|---|
| Chủ sở hữu chạy Flyway | `busbooking_user` | Có quyền tạo schema, bảng, hàm, trigger và extension `btree_gist` |
| Tài khoản ứng dụng | `busbooking_app` | Có thuộc tính `LOGIN`, không sở hữu cơ sở dữ liệu và không thuộc vai trò chạy Flyway |

- Dùng hai mật khẩu riêng. Tên tài khoản ứng dụng phải khớp `[a-zA-Z_][a-zA-Z0-9_]*`.
- [Script khởi tạo](../deploy/postgres/01-runtime.sh) chỉ tạo tài khoản trên volume trống. Với tài khoản đã tồn tại, đổi mật khẩu trong PostgreSQL và cập nhật `.env`.

| Giai đoạn | Kiểm tra và cấp quyền |
|---|---|
| Trước migration | [MigrationPreflight](../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra kết nối và quyền của cả hai tài khoản. |
| V1 · Identity | Cấp quyền cho `app_role` theo `spring.datasource.username`. Giới hạn `UPDATE` trên `users` theo cột. Trigger ngăn ứng dụng tự cấp ADMIN. |
| V2 · Catalogue | Chỉ cấp `SELECT` cho `catalogue_revision`. Trigger cập nhật phiên bản khi danh mục thay đổi. |
| V3 · Reservation | Cài `btree_gist`, tạo bảng chuyến, vé, khóa idempotency và chỉ mục. |
| V4 · Notification | Cấp quyền thao tác hàng đợi. Hàm gửi bù dành cho người vận hành. |
| V5 · Audit | Tạo schema `audit`, ghi nhật ký đổi vai trò, cấp quyền đọc, thêm sự kiện và gọi hàm dọn dữ liệu hết hạn. |
| Sau migration | Preflight từ chối nếu `app_role` còn quyền `UPDATE` trên `users.role_id`. |
| Trước khi phục vụ API | Backend kiểm tra [quyền truy cập nhật ký](adr/ADR-006-isolate-audit-schema.md#quyền-và-thời-hạn-lưu). |

### Spring Profiles

| Profile | Dữ liệu khởi tạo | Swagger UI và OpenAPI mặc định |
|---|---|---|
| `dev` | Chạy thêm [danh mục và chuyến](../src/main/resources/db/catalogue/R__demo_catalogue.sql) và [tài khoản và vé](../src/main/resources/db/seed/R__dev_seed_data.sql) | Bật |
| `prod` | Chỉ chạy `classpath:db/migration`. Có hai vai trò `USER` và `ADMIN`, chưa có tài khoản demo trên cơ sở dữ liệu mới | Tắt |
| `test` | [Cơ sở dữ liệu kiểm thử riêng](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động), không nạp dữ liệu demo mặc định | Bật |

- Chọn profile bằng `SPRING_PROFILES_ACTIVE`.
- Flyway chạy lại *repeatable migrations* khi checksum thay đổi.
- Dữ liệu demo vẫn tồn tại sau khi chuyển từ `dev` sang `prod`.

## 7.3. Local Deployment

### Docker Compose

1. Sao chép [.env.docker.example](../.env.docker.example) nếu chưa có `.env`. Trong `.env`, thay các giá trị mẫu bằng hai mật khẩu và ba khóa ở mục 7.2.

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.docker.example .env }
   ```

2. Kiểm tra cấu hình. Khi lệnh kiểm tra thành công, khởi động các dịch vụ `postgres`, `mailpit`, `migrate`, `backend` và `frontend`. `migrate` chạy Flyway với `DB_MIGRATION_*` rồi thoát với mã `0` (trạng thái `Exited (0)` là bình thường). `backend` chỉ khởi động sau đó, tắt Flyway và không có `DB_MIGRATION_*`.

   ```powershell
   docker compose config --quiet
   docker compose up -d --build
   docker compose ps
   docker compose logs --tail 100 migrate backend
   ```

3. Mở [giao diện](http://localhost:5173), [Mailpit](http://localhost:8026) và thực hiện [kiểm tra sau triển khai](#75-giám-sát-và-xác-minh-monitoring-and-verification).

| Vai trò (`dev`) | Email đã xác minh | Mật khẩu mẫu | Điều kiện truy cập |
|---|---|---|---|
| USER | `demo@busbooking.local` | `matkhau123` | Đăng nhập |
| ADMIN | `admin@busbooking.local` | `matkhau123` | [thiết lập 2FA](#76-quản-trị-hệ-thống-system-administration) bằng mã `DE0000000000000000000001` và đăng nhập lại |

> Cổng `5173` mặc định chỉ lắng nghe trên `127.0.0.1`. Đặt `FRONTEND_BIND=0.0.0.0` để máy khác truy cập, và khi đó dùng `SPRING_PROFILES_ACTIVE=prod` vì profile `dev` có tài khoản demo với mật khẩu đã biết.

- **Dừng hệ thống** — `docker compose down` giữ dữ liệu. Tùy chọn `-v` xóa volume.
- **Phạm vi** — Các bản sao kho mã nguồn cùng dùng tên dự án Compose `busbooking` theo mặc định.

### Mở rộng theo chiều ngang (Horizontal Scaling)

1. Đặt số bản sao backend thủ công theo [Cấu hình nhiều bản sao](../deploy/compose.scale.yaml).
2. Khởi động lại Nginx để cập nhật danh sách backend.

```powershell
docker compose -f compose.yaml -f deploy/compose.scale.yaml up -d --scale backend=3
docker compose -f compose.yaml -f deploy/compose.scale.yaml restart frontend
```

| Thành phần | Khi chạy nhiều bản sao |
|---|---|
| Nginx | Cân bằng tải qua `http://localhost:5173/api`. Compose bỏ ánh xạ cổng `8086` và `8087`. |
| Redis 7 | Dùng chung bộ đếm giới hạn tần suất xác thực. |
| PostgreSQL | Dùng chung hàng đợi giữa các bản sao. |
| Booking Admission Control (LC-16) | Giới hạn yêu cầu đặt vé theo từng JVM. |

## 7.4. Cloud Deployment

### Render và Neon

#### Cấu hình dịch vụ

1. **Neon** — Chọn dự án, nhánh dữ liệu và cơ sở dữ liệu. Chuẩn bị [hai tài khoản PostgreSQL](#khởi-tạo-và-phân-quyền-postgresql).
2. **HikariCP** — Dùng *direct endpoint* để giữ cấu hình múi giờ và `lock_timeout` cho từng kết nối.
3. **Render** — Áp dụng [render.yaml](../render.yaml). Chọn nhánh `dev` cho cả `busbooking-api` và `busbooking-web` trong Render.
4. **Biến môi trường** — Nhập bảy biến `sync: false` trong bảng dưới.
5. **Khóa bí mật** — Blueprint tạo ba khóa cho dịch vụ mới. Với cơ sở dữ liệu hiện có, khôi phục khóa tương ứng trước khi chạy.
6. **Định tuyến** — Để trống [URL gốc của API](../frontend/config.js) cho các yêu cầu cùng nguồn. Chuyển tiếp `/api/*` đến URL HTTPS của backend.
7. **CORS** — Đặt `CORS_ALLOWED_ORIGINS` khớp với nguồn của frontend. Xem [cookie phiên và CSRF](adr/ADR-011-secure-browser-sessions.md).

| Biến cần nhập | Giá trị |
|---|---|
| `DB_URL` | `jdbc:postgresql://<direct-host>/<database>?sslmode=require` |
| `DB_USERNAME`, `DB_PASSWORD` | Thông tin đăng nhập của ứng dụng |
| `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` | Thông tin đăng nhập của Flyway. Gói miễn phí của Render chưa có bước tiền triển khai, nên `busbooking-api` vẫn tự chạy Flyway khi khởi động và giữ hai biến này. Đây là rủi ro chấp nhận cho môi trường demo. Với gói trả phí, đặt `preDeployCommand: java -jar /app/app.jar --app.migrate-only=true`, `SPRING_FLYWAY_ENABLED=false` và chỉ cấp `DB_MIGRATION_*` cho bước tiền triển khai |
| `SMTP_PASSWORD`, `SMTP_FROM` | Khóa API Resend và địa chỉ gửi đã xác minh. Blueprint dùng `smtp.resend.com:2587` với STARTTLS |

#### Tích hợp và triển khai liên tục (CI/CD)

- **CI** — [GitHub Actions](../.github/workflows/ci.yml) chạy ba công việc song song khi có thay đổi trên `dev`.
- **CD** — Hai dịch vụ Render tự triển khai khi CI thành công (`autoDeployTrigger: checksPass`).

```mermaid
flowchart LR
    D["Push lên dev"] --> V["verify"]
    D --> I["docker-image"]
    D --> L["load-harness"]
    V --> G{"CI thành công?"}
    I --> G
    L --> G
    G -->|Có| A["Render Web Service"]
    G -->|Có| W["Render Static Site"]
    G -->|Không| S["Dừng tự động triển khai"]
```

| Công việc | Phạm vi kiểm tra |
|---|---|
| `verify` | Maven, ranh giới module trong JAR, HTTP, SMTP và frontend trên Chromium |
| `docker-image` | Tạo Docker image và kiểm tra cấu hình Compose với các tùy chọn mở rộng, TLS và giám sát |
| `load-harness` | Kiểm thử bộ công cụ tạo tải. [Kiểm tải hệ thống](../load-tests/README.md) được chạy riêng |

#### Kiểm tra bản phát hành và khả năng mở rộng

| Thời điểm | Việc cần kiểm tra |
|---|---|
| Trước phát hành | Lịch sử Flyway, khả năng tương thích của phiên bản cũ với schema mới và phương án khôi phục ở mục 7.7. |
| Sau khi CI thành công | Đối chiếu commit, xác nhận cả hai dịch vụ ở trạng thái `Live` và thực hiện [kiểm tra sau triển khai](#75-giám-sát-và-xác-minh-monitoring-and-verification). |
| Khi tăng số bản sao | Kiểm tra tổng số kết nối tối đa của các pool PostgreSQL và cấu hình Redis dùng chung cho giới hạn tần suất xác thực. |

- **Redis** — Dùng `AUTH_RATE_LIMIT_BACKEND=redis`, `SPRING_DATA_REDIS_*` và cùng `AUTH_RATE_REDIS_PREFIX`. Đặt `maxmemory-policy volatile-ttl` như `deploy/compose.scale.yaml`: mọi khóa giới hạn đều có TTL, nên khi đầy bộ nhớ Redis bỏ cửa sổ sắp hết hạn thay vì báo lỗi ghi (API xác thực sẽ trả `503`). Bản trong bộ nhớ (`local`) giữ tối đa `AUTH_RATE_MAX_KEYS` (mặc định 100.000) cửa sổ; khi đầy thì bỏ cửa sổ cũ nhất và ghi `auth.rate_limit_table_full` vào `security-audit.log`.
- **Blueprint hiện tại** — Chưa cấu hình Redis hoặc tự động điều chỉnh số bản sao (*autoscaling*).

### Self-hosted Deployment

**HTTPS trên máy chủ ảo (VM) tự quản lý**

- **Khởi tạo** — Dùng máy chủ riêng với volume trống cho lần cài đầu. Tạo `.env` từ [.env.docker.example](../.env.docker.example) và điền [mật khẩu, khóa bí mật](#biến-môi-trường).
- **Backend** — Đặt `SPRING_PROFILES_ACTIVE=prod`.
- **Email** — Cấu hình `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_AUTH=true` và `SMTP_STARTTLS=true`. Ngoài profile `dev`, backend từ chối khởi động nếu `SMTP_HOST` không phải loopback hay `mailpit` mà `SMTP_STARTTLS=false`, để mã OTP không đi qua mạng ở dạng rõ.
- **Chứng chỉ** — `deploy/certs/fullchain.pem`
- **Khóa riêng** — `deploy/certs/privkey.pem`

```powershell
docker compose -f compose.yaml -f deploy/compose.tls.yaml up -d --build
```

- [Cấu hình TLS](../deploy/compose.tls.yaml) thay cổng `5173` bằng `80` và `443`.
- Overlay TLS luôn chạy `migrate` và `backend` bằng profile `prod`, bất kể `SPRING_PROFILES_ACTIVE` trong `.env`. Volume đã được profile `dev` nạp dữ liệu demo sẽ bị Flyway từ chối khi khởi động (`Detected applied migration not resolved locally: dev seed data`); dùng cơ sở dữ liệu mới. `docker compose down -v` xóa toàn bộ volume của project, nên sao lưu trước nếu còn dữ liệu cần giữ. Cơ sở dữ liệu mới không có tài khoản ADMIN; đăng ký tài khoản rồi cấp quyền theo [7.6](#76-quản-trị-hệ-thống-system-administration).
- [Nginx](../deploy/nginx/nginx-tls.conf) chuyển HTTP sang HTTPS, trừ đường dẫn xác minh ACME. Kiểm tra phạm vi HSTS `includeSubDomains`.
- [Proxy của Compose](../deploy/nginx/nginx-app.conf) ghi đè `X-Forwarded-For` bằng địa chỉ kết nối trực tiếp. Chỉ tin cậy địa chỉ reverse proxy đã cấu hình.

## 7.5. Giám sát và xác minh (Monitoring and Verification)

### Kiểm tra trạng thái và khả năng phục vụ

| Điểm truy cập | Docker Compose mặc định | Render |
|---|---|---|
| Giao diện | `http://localhost:5173` | URL HTTPS của `busbooking-web` |
| API | `http://localhost:5173/api` qua Nginx | `/api` trên cùng nguồn với giao diện |
| Trạng thái sẵn sàng | `http://localhost:8086/readyz` | `/readyz` trên `busbooking-api` |
| Actuator | `127.0.0.1:8087` | Nội bộ |
| Hộp thư thử nghiệm | `http://localhost:8026` | Hộp thư của người nhận |

Compose và Render dùng `GET /readyz` để kiểm tra Spring Boot và kết nối PostgreSQL. Khi bật làm nóng, API chỉ báo sẵn sàng sau khi [PublicReadWarmup](../src/main/java/com/example/busbooking/discovery/internal/web/PublicReadWarmup.java) hoàn tất. Lỗi khi gọi API đọc bắt buộc sẽ dừng khởi động. Lỗi HTTP hoặc hết thời gian chờ ở bước tìm chuyến bổ sung chỉ dừng bước đó. Kiểm tra log, kết nối HTTP loopback và PostgreSQL trước khi thử lại.

- HTTP `200` với `{"status":"UP"}` — Sẵn sàng phục vụ.
- HTTP `503` — Chưa sẵn sàng phục vụ.
- Kiểm tra SMTP riêng bằng cách gửi thư thử nghiệm.

```powershell
# Docker Compose mặc định
Invoke-RestMethod http://localhost:8086/readyz
Invoke-RestMethod http://127.0.0.1:8087/actuator/health
Invoke-RestMethod http://localhost:5173/api/locations
```

### Kiểm tra chức năng tối thiểu (Smoke Test)

| Vai trò | Thao tác | Kết quả mong đợi |
|---|---|---|
| GUEST | Mở giao diện, tra cứu địa điểm và chuyến | `GET /api/locations` và `GET /api/trips` trả `200`, kể cả khi danh sách trống |
| USER | Đăng nhập, mở hồ sơ và lịch sử đặt vé, đăng xuất | Xem được dữ liệu của mình, phiên đã đăng xuất không thể làm mới |
| ADMIN | Đăng nhập với 2FA, mở trang quản trị và nhật ký kiểm toán | Xem được dữ liệu quản trị. USER hoặc ADMIN chưa hoàn tất 2FA nhận `403` khi gọi API quản trị |

- **Thử nghiệm** — Đăng ký, xác minh OTP qua Mailpit và [giữ chỗ, xác nhận, hủy vé](05-api-design.md#534-booking).
- **Production** — Ưu tiên thao tác chỉ đọc với tài khoản đã cấp.
- **Tham khảo** — [kiểm thử tự động](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động) và [đồng bộ OpenAPI](05-api-design.md#đồng-bộ-openapi).

### Nhật ký và chỉ số vận hành

| Phạm vi | Công cụ | Cách sử dụng |
|---|---|---|
| Vận hành thường ngày | Nhật ký ứng dụng, Spring Boot Actuator | Theo dõi lỗi khởi động, `/actuator/health` và `/actuator/metrics/hikaricp.connections.pending` trên cổng quản trị |
| Kiểm toán | PostgreSQL | [Tra cứu sự kiện](#tra-cứu-nhật-ký-kiểm-toán) trong `audit.audit_log`. Tệp `security-audit.log` hỗ trợ chẩn đoán và có thể chứa giao dịch đã hoàn tác |
| Kiểm tải | Prometheus, PostgreSQL Exporter | Profile `metrics` thu thập chỉ số của từng backend và PostgreSQL |
| Phân tích kiểm tải | Grafana | Profile `dashboard` bật thêm Grafana cùng các dịch vụ của `metrics` |

- **Actuator** — Chỉ mở `health`, `metrics` và `prometheus` trong mạng nội bộ.
- **Redis** — Đặt `MANAGEMENT_HEALTH_REDIS=true` để đưa Redis vào trạng thái sức khỏe tổng thể.

#### Giám sát tài nguyên ứng dụng

| Tài nguyên | Chỉ số Actuator | Cách đọc |
|---|---|---|
| BCrypt | `auth.bcrypt.active`, `auth.bcrypt.limit`, `auth.bcrypt.waiting`, `auth.bcrypt.rejected` | So sánh số phép đang chạy với giới hạn, số luồng đang chờ và mức tăng bộ đếm từ chối. Đối chiếu với CPU và P95 đăng nhập. |
| Kết nối DB | `hikaricp.connections.active`, `hikaricp.connections.max`, `hikaricp.connections.pending`, `hikaricp.connections.timeout` | Khi thời gian chờ tăng, kiểm tra giao dịch giữ kết nối lâu và khóa DB trước khi đổi kích thước pool. |
| Hết hạn chờ kết nối trong HTTP | `http.db.connection.timeouts` | Phân biệt xác thực JWT (`phase=authentication`) và xử lý trong MVC (`phase=business`). Cả hai trả HTTP 503 kèm `Retry-After: 1`. Đối chiếu với HikariCP để kiểm tra cả tác vụ nền. |
| Tìm kiếm và chi tiết chuyến | `trip.read.queue.timeouts` | Số yêu cầu hết hạn chờ suất đọc trước khi lấy kết nối DB. Đối chiếu mức tăng với số phản hồi 503 và `hikaricp.connections.timeout` trên cùng JVM. |
| Luồng và CPU | `jvm.threads.live`, `process.cpu.usage` | Đối chiếu số luồng JVM và tải CPU với P95 từng API. Số luồng JVM bao gồm cả tác vụ nền. |
| JVM Heap | `jvm.memory.used`, `jvm.gc.pause` | Lọc bộ nhớ theo `tag=area:heap`. So sánh mức dùng sau nhiều chu kỳ GC dưới tải ổn định và thời gian tạm dừng. |

#### Giám sát bộ nhớ đệm

Lọc `/actuator/metrics/{tên chỉ số}` theo `tag=cache:locations` (địa điểm) hoặc `tag=cache:trips` (tuyến và xe).

| Chỉ số | Ý nghĩa |
|---|---|
| `catalogue.cache.requests` | Lượt đọc bản sao theo `result` gồm `hit` (còn hạn), `miss` (phải nạp) và `stale` (dùng bản cũ khi đang nạp) |
| `catalogue.cache.size` | Số địa điểm hoặc tổng số tuyến và xe trong bộ nhớ |
| `catalogue.cache.reload` | Số lần và thời gian nạp, kể cả lần lỗi |
| `catalogue.cache.failures` | Số lần nạp lỗi |
| `catalogue.cache.invalidations` | Số lần vô hiệu hóa sau commit cục bộ hoặc khi phát hiện phiên bản mới |
| `catalogue.cache.revision.failures` | Lỗi đọc phiên bản chung, không lọc theo tag. Kiểm tra V2 và quyền `SELECT` trên `public.catalogue_revision` |

Tính tỷ lệ hit hoặc miss bằng số lượt tương ứng chia cho tổng `hit + miss + stale` trong cùng khoảng đo. Mỗi lượt đo tương ứng một lần đọc bản sao. Một yêu cầu tìm chuyến có thể đọc nhiều lần và tra thêm ID còn thiếu trong PostgreSQL.

#### Giám sát tác vụ nền

| Chỉ số Actuator | Phạm vi | Cách đọc |
|---|---|---|
| `notification.queue.pending` | PostgreSQL | Số thư còn chờ, đang gửi hoặc đang đợi thử lại |
| `notification.queue.oldest` | PostgreSQL | Tuổi thư chưa hoàn tất lâu nhất, tính bằng giây |
| `notification.queue.failed` | PostgreSQL | Số thư hủy chuyến cần [đối soát thủ công](#khôi-phục-thư-hủy-chuyến) |
| `notification.queue.expired` | Instance | Số thư đã hết hạn khi kết thúc tác vụ, kể cả khi đã đủ 8 lượt thử |
| `notification.queue.exhausted` | Instance | Số thư chưa hết hạn hoặc không có hạn dùng bị loại sau 8 lượt thử. Lọc theo `kind` gồm `VERIFY_EMAIL`, `PASSWORD_RESET` và `REGISTRATION_NOTICE` |
| `notification.queue.superseded` | Instance | Số thư bị thay thế sau khi giao dịch phát hành thư mới hoàn tất |
| `background.worker.last.success` | Instance | Thời điểm hoàn tất thành công gần nhất theo Unix time (giây), 0 nếu chưa thành công |
| `background.worker.success.age` | Instance | Số giây từ lần thành công gần nhất hoặc từ khi khởi tạo |
| `background.worker.lag` | Instance | Số giây trễ so với lịch bắt đầu lượt tiếp theo, bằng 0 trong lúc chạy |
| `background.worker.duration`, `background.worker.failures` | Instance | Thời gian chạy và số lượt chạy lỗi của worker |
| `notification.delivery.retries` | Instance | Số lần nhận lại công việc từ lần thứ hai, gồm cả thu hồi sau khi lease hết hạn |
| `notification.delivery.latency` | Instance | Thời gian từ khi ghi tác vụ đến khi SMTP chấp nhận thư. Chỉ tính lần gửi thành công |
| `booking.hold.expiry.lag` | PostgreSQL | Số giây quá hạn của lượt giữ chỗ chưa thu hồi lâu nhất |

- **Tổng hợp** — Chỉ số PostgreSQL được lấy mẫu mỗi 15 giây. Dùng `max` giữa các instance để tránh đếm trùng. Dùng nhãn `kind` cho độ trễ, số lần thử lại và các chỉ số lấy mẫu từ hàng đợi.
- **Hết lượt thử** — Dùng `sum by (kind) (increase(notification_queue_exhausted_total[5m]))` để xem mức tăng trong 5 phút trên toàn cụm. Nếu chỉ số tăng, kiểm tra lỗi SMTP và hạn mức gửi. Thư hủy chuyến được theo dõi riêng qua `notification.queue.failed`.
- **Theo dõi worker** — Lọc theo `worker=mail_delivery` hoặc `worker=hold_expiry`. Bộ giám sát chạy độc lập mỗi 15 giây, ghi `WORKER_STALLED` sau 180 giây chưa có lượt thành công và `WORKER_RECOVERED` khi phục hồi. Một lượt thành công có thể gồm thư đang chờ thử lại.
- **Cảnh báo trong log** — `NOTIFICATION_CODE_DELAYED` khi OTP chờ từ 60 giây, `HOLD_EXPIRY_DELAYED` khi ghế quá hạn trên 60 giây, `TRIP_NOTICE_DELIVERY_FAILED` khi cần đối soát.
- **Sự kiện bảo mật** — Các lần bị từ chối nhiều (`401`, `403`, `429` của API xác thực, sai OTP email) chỉ được ghi vào `security-audit.log` dạng `event=… outcome=DENIED ip=…`, không ghi DB. Prometheus cảnh báo `AuthFailureSpike` (hơn 1 lần `401`/giây), `AccessDeniedSpike` (hơn 1 lần `403` mỗi 2 giây) và `RateLimitSpike` (hơn 1 lần `429` mỗi 5 giây) kéo dài 5 phút; tra IP nguồn trong log. Các dòng `audit.audit_log` ghi trong request có thêm `client_ip` trong `metadata`.
- **Hạn mức SMTP** — Điều chỉnh số luồng, kích thước lô và khoảng nghỉ theo [ADR-005](adr/ADR-005-use-transactional-email-outbox.md). Ví dụ, với một instance, lô 2 thư và khoảng nghỉ 1.000 ms cho phép tối đa hai lần gửi mỗi giây. Tính cả các instance khác dùng chung tài khoản SMTP.

#### Giám sát khi kiểm tải

| Docker Compose | Thu thập chỉ số | Thu thập chỉ số và mở Grafana |
|---|---|---|
| Một backend | `docker compose --profile metrics up -d` | `docker compose --profile dashboard up -d` |
| Ba backend | `docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile metrics up -d --scale backend=3` | `docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile dashboard up -d --scale backend=3` |

- Thay `3` bằng số bản sao cần chạy. Sau khi đổi số bản sao, chạy `docker compose -f compose.yaml -f deploy/compose.scale.yaml restart frontend`.
- Khi dùng HTTPS, thêm `-f deploy/compose.tls.yaml` sau các tệp Compose khác trong mọi lệnh.
- [Dừng giám sát sau kiểm tải](../deploy/observability/README.md#tắt-monitoring-sau-khi-đo) với cùng bộ tệp Compose.

## 7.6. Quản trị hệ thống (System Administration)

### Cấp và thu hồi quyền ADMIN

| Chuẩn bị | Yêu cầu |
|---|---|
| Công cụ | `psql` và [deploy/admin-account.sql](../deploy/admin-account.sql) |
| Kết nối | Xác minh cơ sở dữ liệu đích. Ví dụ dùng dịch vụ PostgreSQL `busbooking-prod`. |
| Quyền | Cập nhật tài khoản, thu hồi phiên và ghi nhật ký kiểm toán |
| Tham số | Thay `action`, `account_email` và `change_ref` theo yêu cầu đã xác minh |

```powershell
psql -X "service=busbooking-prod" --set=action=grant --set=account_email=operator@example.com --set=change_ref=OPS-123 --file=deploy/admin-account.sql
```

| `action` | Điều kiện | Kết quả |
|---|---|---|
| `grant` | USER đang `ACTIVE`, đã xác minh email | Cấp quyền ADMIN, in mã thiết lập 2FA |
| `revoke` | ADMIN | Chuyển về USER |
| `recover` | ADMIN đang `ACTIVE`, đã xác minh email | Giữ quyền ADMIN, gỡ 2FA hiện có (nếu có) và in mã thiết lập mới |

Cả ba thao tác đều thu hồi phiên, xóa cấu hình TOTP cũ, gỡ khóa TOTP và ghi nhật ký kiểm toán.

Tài khoản ứng dụng không đổi được `users.role_id` và không tạo được tài khoản ADMIN. Script phải chạy bằng role chủ sở hữu bảng `users`. Nếu ai đó đổi vai trò bằng SQL mà không qua script, trigger ghi sự kiện `admin.role_changed` với `metadata.source = direct_sql`, vai trò cũ, vai trò mới và `db_role` đã thực hiện.

Sau khi commit, `grant` và `recover` in `totp_setup_code` gồm 24 ký tự hex. Mã hiển thị một lần, có hạn 24 giờ, hết hiệu lực khi 2FA được bật và bị thay bằng mã mới ở lần `recover` sau. Cơ sở dữ liệu chỉ lưu SHA-256. Người vận hành gửi mã cho đúng chủ tài khoản qua kênh khác email đăng nhập, ví dụ trực tiếp hoặc điện thoại; không ghi mã vào ticket hay log.

ADMIN chưa bật 2FA và không còn mã trong hạn cần chạy `recover` để nhận mã mới. Tài khoản demo `admin@busbooking.local` (profile `dev`) dùng mã cố định `DE0000000000000000000001`.

### Xác thực hai yếu tố (2FA)

| Tình huống | Thao tác | Xác minh |
|---|---|---|
| Thiết lập lần đầu | Mở **Quản trị → Tài khoản & bảo mật**, nhập mật khẩu và thêm khóa vào ứng dụng xác thực. | Xác nhận mã TOTP sáu chữ số rồi đăng nhập lại bằng mã mới. |
| Thay thiết bị | Chọn **Thay thiết bị xác thực**, nhập mật khẩu và mã chưa dùng từ thiết bị cũ. | Thiết bị cũ còn hiệu lực đến khi xác nhận mã trên thiết bị mới. Sau đó hệ thống thu hồi phiên. |
| Mất thiết bị | Xác minh chủ tài khoản qua kênh đã biết. Nếu nghi lộ mật khẩu, yêu cầu đổi mật khẩu trước khi chạy `recover` với mã yêu cầu mới. | Thông báo qua kênh đã xác minh, yêu cầu thiết lập lại 2FA và đăng nhập lại. |
| TOTP bị khóa | Sai mã 5 lần liên tiếp thì đăng nhập bằng TOTP bị khóa 1 giờ, kể cả với mã đúng, và có sự kiện `auth.totp_locked`. Mật khẩu đã bị dùng đúng trong cả 5 lần, nên coi như mật khẩu đã lộ: liên hệ chủ tài khoản qua kênh đã biết và yêu cầu đổi mật khẩu sau khi hết khóa. Nếu cần mở khóa sớm, chạy `recover`. | Đăng nhập lại thành công sau khi hết khóa hoặc sau khi thiết lập lại 2FA. |

### Tra cứu nhật ký kiểm toán

1. Mở **Quản trị → Nhật ký kiểm toán** (`/admin.html#audit-logs`).
2. Chọn **Từ lúc** và **Đến trước** theo giờ Việt Nam, hành động hoặc kết quả.
3. Dùng **Bộ lọc nâng cao** để tìm theo người thực hiện, đối tượng hoặc mã yêu cầu. Chọn **Áp dụng**.
4. Với HTTP, đối chiếu `requestId` với `X-Request-Id` theo [hợp đồng API nhật ký](05-api-design.md#nhật-ký-kiểm-toán).

- **Giao dịch SQL** — Script quản trị cập nhật tài khoản và ghi sự kiện trong cùng giao dịch.
- **Đối chiếu** — Dùng `subject_id` và `change_ref` vì `actor_id` và `request_id` là `NULL`.
- **Quyền tra cứu** — `USAGE` trên schema `audit` và `SELECT` trên `audit.audit_log`.

```sql
SELECT occurred_at, event_id, action, outcome, subject_id,
       metadata->>'change_ref' AS change_ref,
       metadata->>'db_role' AS db_role
FROM audit.audit_log
WHERE action IN ('admin.role_granted', 'admin.role_revoked', 'admin.totp_recovered')
  AND metadata->>'change_ref' IN ('OPS-123', 'OPS-124')
ORDER BY occurred_at DESC, id DESC
LIMIT 20;
```

Thay đổi vai trò ngoài script không có `change_ref`. Rà định kỳ bằng truy vấn sau. Mọi dòng trả về đều cần giải trình.

```sql
SELECT occurred_at, subject_id, metadata->>'old_role' AS old_role,
       metadata->>'new_role' AS new_role, metadata->>'db_role' AS db_role
FROM audit.audit_log
WHERE action = 'admin.role_changed'
ORDER BY occurred_at DESC, id DESC;
```

## 7.7. Xử lý sự cố và khôi phục (Troubleshooting and Recovery)

### Chẩn đoán sự cố

| Hiện tượng | Kiểm tra và xử lý | Xác minh |
|---|---|---|
| `backend` không khởi động, `migrate` ở trạng thái `Exited` khác `0` | Xem `docker compose logs migrate`. Thường do preflight phát hiện quyền thừa hoặc Flyway báo lỗi, xử lý theo các dòng dưới rồi chạy lại `docker compose up -d` | `migrate` thoát với mã `0`, `backend` khỏe |
| PostgreSQL từ chối kết nối | Kiểm tra `DB_URL`. Dùng `postgres:5432` trong Compose, `localhost:5435` từ máy chủ. Nếu lỗi múi giờ, đặt `-Duser.timezone=Asia/Ho_Chi_Minh` | Nhật ký có `Database migration preflight passed` |
| Flyway báo sai checksum | Đối chiếu `public.flyway_schema_history`, phiên bản ứng dụng và cơ sở dữ liệu đích. Không tự động xóa dữ liệu hoặc chạy `repair` để bỏ qua khác biệt | Flyway xác thực thành công |
| Thiếu quyền kiểm toán | Kiểm tra hai tài khoản, quyền `USAGE` trên `audit`, `INSERT` và `SELECT` trên `audit.audit_log` | Backend hoàn tất kiểm tra quyền |
| Backend báo lỗi khóa | Đối chiếu tên biến, định dạng Base64 và độ dài sau giải mã với mục 7.2 | `/readyz` trả `200`, đăng nhập 2FA thành công |
| Cổng đã được sử dụng | Dùng `docker ps` và `Get-NetTCPConnection -State Listen` để xác định tiến trình | Truy cập đúng địa chỉ ở mục 7.5 |
| Không nhận OTP | Kiểm tra SMTP, hộp thư và nhật ký tiến trình gửi thư. Tối đa 8 lần thử. Worker bỏ qua thư đã bị thay thế hoặc mã chỉ còn hiệu lực tối đa 30 giây | Nhận và xác minh được mã mới |
| Swagger UI trả `404` | Kiểm tra `API_DOCS_ENABLED`, profile và cổng API | Trên `dev`, mở `/swagger-ui/index.html` hoặc `/v3/api-docs` |
| `/readyz` trả `401` trong khi Actuator báo `UP` | Kiểm tra phiên bản JAR trong container. Với Compose cục bộ, chạy lại `docker compose up -d --build` nếu image đã cũ | Gọi `GET /readyz` trên cổng API mà không gửi token |
| HTTP `401` hoặc `403` | Kiểm tra phiên, CSRF, quyền sở hữu, vai trò và 2FA theo [ma trận quyền](05-api-design.md#ma-trận-quyền-tổng-quát) | Gọi lại bằng phiên có quyền phù hợp |
| HTTP `429` khi xác thực | Kiểm tra cửa sổ giới hạn và địa chỉ IP qua proxy tin cậy | Thử lại sau thời gian chờ |
| HTTP `503` khi xác thực với Redis | Kiểm tra kết nối Redis và thời gian chờ trong `Retry-After` | Kiểm tra lại API xác thực sau khi Redis phục hồi |

### Khôi phục thư hủy chuyến

- **Thử lại** — Khoảng cách giữa hai lần gửi tối đa 15 phút.
- **Hết thời gian thử lại** — `retry_window_elapsed` khi gửi lỗi sau ít nhất 7 ngày kể từ lúc tạo tác vụ.
- **Mất phản hồi SMTP** — `smtp_ack_unknown` khi đã bắt đầu truyền nội dung nhưng chưa xác định được kết quả. Dừng gửi ngay để đối soát.
- **Lease hết hạn** — `delivery_uncertain` khi nhận lại tác vụ do lease hết hạn từ lượt nhận thứ ba.
- **Tra cứu** — Tra `TRIP_NOTICE_DELIVERY_FAILED` theo `jobId` và đối chiếu `deliveryId` với `X-BusBooking-Delivery-Id` hoặc `Message-ID` nếu nhà cung cấp giữ nguyên header.
- **Đối soát** — Tìm các thư cần xử lý bằng truy vấn sau.

```sql
SELECT id, attempts, created_at, failed_at
FROM public.notification_jobs
WHERE kind = 'TRIP_CANCELLED' AND failed_at IS NOT NULL
ORDER BY failed_at, id;
```

**Nhà cung cấp đã nhận thư** — Sau khi đối chiếu đúng tác vụ và lượt nhận, đánh dấu hoàn tất để tránh gửi trùng. Thay `123` và `3` bằng `id` và `attempts` đã kiểm tra. Nếu không có dòng trả về, kiểm tra lại trạng thái.

```sql
UPDATE public.notification_jobs
SET finished_at = CURRENT_TIMESTAMP, failed_at = NULL, payload = ''::bytea
WHERE id = 123 AND attempts = 3 AND kind = 'TRIP_CANCELLED'
  AND failed_at IS NOT NULL AND finished_at IS NULL AND lease_until IS NULL
RETURNING id, finished_at;
```

**Nhà cung cấp chưa nhận thư** — Nếu chưa đủ bằng chứng, giữ nguyên tác vụ.

1. Khôi phục SMTP và xác nhận cần gửi bù.
2. Dùng tài khoản sở hữu hàm hoặc tài khoản có quyền `EXECUTE` trên hàm và quyền đọc, cập nhật `public.notification_jobs`.
3. Gọi [hàm gửi bù của V4](../src/main/resources/db/migration/V4__notification.sql) trên đúng cơ sở dữ liệu. Thay `123` bằng mã tác vụ đã xác minh.

```sql
SELECT * FROM public.retry_trip_notice(123);
```

| Kết quả | Trạng thái hoặc thao tác tiếp theo |
|---|---|
| Hàm trả về một dòng | Tác vụ đã vào lại hàng đợi. |
| Hàm trả về 0 dòng | Kiểm tra trạng thái trước khi thao tác tiếp. |
| Gửi thành công | Tiến trình đặt `finished_at` và xóa nội dung thư. |
| Gửi thất bại | Áp dụng lại chính sách thử lại theo tuổi tác vụ và trạng thái lease. |

- Giữ nguyên `OTP_OUTBOX_SECRET` để giải mã thư tồn đọng.
- Chỉ chạy worker tương thích với trạng thái `failed_at` của hàng đợi.

### Sao lưu và khôi phục dữ liệu (Backup and Restore)

1. Xác nhận bản sao lưu hoặc điểm khôi phục trước khi thay đổi schema.
2. Khi diễn tập, khôi phục `public` và `audit` về cùng thời điểm trên cơ sở dữ liệu cô lập.
3. Cô lập tiến trình gửi thư khỏi SMTP thật trong lúc đối soát.
4. Kiểm tra vai trò, quyền, lịch sử Flyway, số ghế, trạng thái vé và nhật ký.

### Quay lui phiên bản (Rollback)

1. Xác định commit của API và worker, DB đích và lịch sử `flyway_schema_history` tương ứng. Đối chiếu phiên bản, tên script và checksum.
2. Trước khi chuyển DB, khởi động thử bản mới và bản cần quay lui trên bản sao cô lập. Kiểm tra `/readyz`, quyền DB, vé hiện có và khả năng xử lý hàng đợi. Không gửi email thật trong diễn tập.
3. Khi hai lịch sử Flyway không tương thích, chờ CI thành công, tạm ngừng ghi và dừng worker cũ trước khi đồng bộ phần dữ liệu cuối. Chuyển ứng dụng và kết nối DB theo cặp. Xác minh phiên bản, `/readyz`, tìm chuyến, đăng nhập, tồn ghế và hàng đợi trước khi mở ghi.
4. Nếu chưa nhận ghi mới, có thể khôi phục cặp ứng dụng và DB cũ đã giữ lại. Sau khi có ghi mới, ưu tiên phát hành bản sửa tương thích với DB hiện tại. Chỉ chuyển ngược khi đã đối soát và bảo toàn các thay đổi, bao gồm vé, quyền truy cập, nhật ký và email đã xử lý.

**Giới hạn đã ghi nhận.** Bản `0b269b8` dùng lịch sử V1–V14 không khởi động được với DB V1–V5 của `9746723`. Việc quay lui riêng ứng dụng sẽ lặp lại lỗi checksum. Xem [bằng chứng triển khai](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị).

Ghi thời gian và kết quả diễn tập vào [ma trận kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr). ASR-05 đánh giá phục hồi và quay lui. ASR-07 đánh giá tương thích giữa ứng dụng, schema và worker.

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 08 · Kiểm chứng và đánh giá](08-verification-and-validation.md)
