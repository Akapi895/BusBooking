# 7. Triển khai và vận hành

[Các thành phần cần chạy](#71-các-thành-phần-cần-chạy) · [Yêu cầu môi trường](#72-yêu-cầu-môi-trường) · [Chuẩn bị cấu hình](#73-chuẩn-bị-cấu-hình) · [Docker Compose](#74-cách-1-chạy-bằng-docker-compose-khuyến-nghị) · [Render và Neon](#deploy-lên-render-và-neon) · [Windows](#75-cách-2-chạy-spring-boot-trực-tiếp-trên-windows) · [Kiểm tra sau khi khởi chạy](#76-kiểm-tra-sau-khi-khởi-chạy) · [Kiểm thử và benchmark](#77-kiểm-thử-và-benchmark) · [Xử lý lỗi thường gặp](#78-xử-lý-lỗi-thường-gặp) · [Quản trị tài khoản ADMIN](#79-quản-trị-tài-khoản-admin)

## 7.1. Các thành phần cần chạy

Mỗi instance backend chạy đủ [8 module và 27 Logical Components](03-system-architecture.md#321-thành-phần-logic-logical-components). LC-26 giới hạn tải theo từng JVM. LC-22a và LC-22b dùng chung hàng đợi PostgreSQL giữa các instance.

- **Spring Boot backend:** REST API, mặc định ở `http://localhost:8085` khi chạy local với cấu hình hiện dùng.
- **PostgreSQL 16** lưu nghiệp vụ trong schema `public` và nhật ký kiểm toán trong `audit`. Flyway quản lý cả hai.
- **SMTP:** gửi OTP, thông báo đăng ký và thư hủy chuyến. Có thể dùng **Mailpit** để kiểm tra email trong môi trường phát triển.
- **Frontend Nginx:** phục vụ giao diện tĩnh trong `frontend/` và chuyển `/api/` sang backend; Compose publish ở `http://localhost:5173`.
- **Swagger/OpenAPI:** thử các endpoint; hệ thống hiện có **44 endpoint REST** (xem [Thiết kế API](05-api-design.md)).

## 7.2. Yêu cầu môi trường

| Công cụ | Yêu cầu / ghi chú |
|---|---|
| Git | Clone source từ GitHub |
| Docker Desktop + Docker Compose | Cách chạy ưu tiên; bật Linux containers |
| JDK 21 | Cần khi build/chạy backend trực tiếp trên Windows |
| Maven | **Không cần cài riêng** nếu dùng Maven Wrapper (`mvnw.cmd`) |
| PostgreSQL | Có thể chạy bằng Docker; không cần cài trên Windows nếu Compose đã cung cấp database |

Kiểm tra nhanh:

```powershell
java -version
.\mvnw.cmd -v
docker version
docker compose version
```

## 7.3. Chuẩn bị cấu hình

1. Clone repository, mở PowerShell ở thư mục gốc repository (nơi có `compose.yaml`, `pom.xml`).
2. Kiểm tra `compose.yaml`, `.env.docker.example` (cho Compose), `.env.example` (danh sách biến khi chạy Maven trực tiếp) và `src/main/resources/application*.properties` trước khi chạy.
3. Compose tự đọc `.env` ở thư mục gốc. Sao chép mẫu dành cho Compose và **tự điền các giá trị còn thiếu** (`DB_PASSWORD`, `DB_MIGRATION_PASSWORD`, `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`), không đưa mật khẩu/secret thật lên GitHub:

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.docker.example .env }
   ```

   `.env` là cấu hình cá nhân và đã được `.gitignore` loại trừ.
4. Tạo ba secret độc lập. `JWT_SECRET` và `EMAIL_OTP_SECRET` phải là Base64 giải mã ra ít nhất 32 byte. `OTP_OUTBOX_SECRET` phải giải mã ra đúng 32 byte. Dùng cùng giá trị outbox trên mọi instance chung DB và giữ giá trị ổn định qua các lần khởi động khi vẫn còn email chờ gửi.

   | Nhóm | Biến tiêu biểu |
   |---|---|
   | Database | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_LOCK_TIMEOUT` |
   | Flyway | `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` cho tài khoản sở hữu schema |
   | JWT | `JWT_SECRET`, `JWT_EXPIRATION_MS` (mặc định 15 phút), `JWT_REFRESH_EXPIRATION_MS` (mặc định 7 ngày), `JWT_ISSUER` |
   | OTP | `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET` |
   | SMTP | `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM`, `SMTP_AUTH`, `SMTP_STARTTLS` |
   | Docs / môi trường | `SPRING_PROFILES_ACTIVE`, `API_DOCS_ENABLED` |
   | Chính sách hủy | `BOOKING_CANCELLATION_NOTICE_MINUTES` (mặc định 30, số nguyên không âm). Áp dụng cho lần giữ mới. Cấu hình đồng nhất trên các instance. |
   | Hiệu năng | `CATALOGUE_SNAPSHOT_TTL` (thời gian sống của bản sao danh mục trong bộ nhớ, mặc định `30s`, `0s` là tắt), `BOOKING_MAX_IN_FLIGHT_PER_TRIP` (2), `BOOKING_MAX_IN_FLIGHT_TOTAL` (8), `BOOKING_MAX_WAITING` (160), `BOOKING_ADMISSION_WAIT_MS` (500) |

   `.env.example` mặc định dùng `localhost:5435/busbooking_dev_fresh`. Docker Compose đọc `.env`. Khi chạy Maven hoặc IDE, đặt biến môi trường trực tiếp cho tiến trình Java.

### Khởi tạo và phân quyền PostgreSQL

Lần cài đầu dùng **DB trống**. [Flyway V1–V7](04-database-design.md#46-migration-theo-module) quản lý `public` và `audit` trong cùng database. Nếu lịch sử hoặc checksum không khớp, kiểm tra phiên bản ứng dụng và DB đích. Với lịch sử cũ, chuẩn bị DB mới hoặc chỉ tạo lại DB phát triển khi dữ liệu có thể xóa. Backend không tự reset. Không dùng `repair` để bỏ qua sai lệch.

| Kết nối | Docker Compose | PostgreSQL tự quản lý hoặc trên cloud |
|---|---|---|
| Flyway | `busbooking_user` | Đặt `DB_MIGRATION_USERNAME` và `DB_MIGRATION_PASSWORD` cho chủ DB. Cần quyền tạo schema, bảng, hàm, trigger và extension `btree_gist`. |
| Ứng dụng | [Script khởi tạo](../deploy/postgres/01-runtime.sh) tạo `busbooking_app` trên volume trống | Đặt `DB_USERNAME` và `DB_PASSWORD` cho role `LOGIN` riêng, không sở hữu DB và không là thành viên của role chạy Flyway. |

Dùng chung `DB_URL` và hai mật khẩu khác nhau. Tên role ứng dụng phải khớp `[a-zA-Z_][a-zA-Z0-9_]*`. [MigrationPreflight](../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra cả hai kết nối và quyền trước khi migrate. V5 cấp quyền cho `app_role` lấy từ `spring.datasource.username`. Sau đó backend kiểm tra quyền đọc và ghi nhật ký. Với `dev` hoặc `test` cô lập, có thể dùng chung một role, nhưng cách này chỉ kiểm tra được trigger bảo vệ audit, không kiểm chứng được việc phân quyền giữa hai role.

### Dữ liệu theo profile

- `prod` chỉ chạy `classpath:db/migration`. DB mới có hai vai trò `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập. Để cấp quyền cho tài khoản đã xác minh email, xem [mục 7.9](#79-quản-trị-tài-khoản-admin).
- `dev` chạy thêm [danh mục và chuyến](../src/main/resources/db/catalogue/R__demo_catalogue.sql) rồi [tài khoản và vé](../src/main/resources/db/seed/R__dev_seed_data.sql). Flyway chỉ chạy lại từng script khi checksum thay đổi. Mã chuyến mẫu dựa trên ngày Việt Nam, hướng tuyến và khung giờ. Giữ nguyên ID hành lang khi sửa danh mục. Script tạo vé sau tài khoản và chuyến, tính thời điểm hoàn tiền sau khi đặt và chỉ trừ ghế của vé `CONFIRMED` vừa thêm.
- `test` mặc định không nạp hai script mẫu. [Kiểm tra Flyway theo module](#kiểm-tra-flyway-theo-module) dùng DB kiểm thử riêng.

## 7.4. Cách 1: Chạy bằng Docker Compose (khuyến nghị)

**Bước 1.** Kiểm tra Compose hợp lệ và xem tên service thực tế: `compose.yaml` (tên project cố định `busbooking`, nên volume/network luôn là `busbooking_*`) có `postgres`, `backend`, `frontend`, `mailpit`; PostgreSQL publish `127.0.0.1:5435:5432`, backend `127.0.0.1:8086:8085` và Actuator `127.0.0.1:8087:8081`, Mailpit UI `127.0.0.1:8026:8025` (chỉ máy host truy cập được); riêng frontend Nginx publish `5173:80` trên mọi interface, máy khác vào qua cổng này. SMTP 1025 chỉ dùng trong Docker network. `--profile metrics` bật `prometheus` và `postgres-exporter` khi kiểm tải; `--profile dashboard` bật thêm `grafana` (mục 7.6). Mặc định chạy profile `dev` (dữ liệu demo, Swagger); trên máy người khác truy cập được, đặt `SPRING_PROFILES_ACTIVE=prod` trong `.env`.

```powershell
docker compose config --quiet
docker compose config --services
```

Nếu repository chưa có `compose.yaml` hoặc lệnh kiểm tra báo lỗi, **không tiếp tục với lệnh khởi chạy**; kiểm tra lại bản bàn giao và cấu hình cần thiết.

**Bước 2.** Khởi động Compose sau khi kiểm tra [DB và quyền của hai tài khoản](#khởi-tạo-và-phân-quyền-postgresql).

```powershell
docker compose up -d --build
docker compose ps
```

**Bước 3.** Xem log khởi động để kiểm tra kết nối database và Flyway:

Log `Database migration preflight passed` xác nhận các kiểm tra trước migration đã đạt. Khi khởi tạo DB mới, Flyway cần quyền tạo schema và extension `btree_gist`. Sau V5, backend kiểm tra riêng [quyền của tài khoản ứng dụng](adr/ADR-006-isolate-audit-schema.md#quyền-và-thời-hạn-lưu) trên schema `audit` và bảng `audit.audit_log` trước khi phục vụ API.

```powershell
docker compose logs --tail=100
docker compose logs -f
```

Thoát chế độ xem log bằng `Ctrl+C` (không dừng container).

**Bước 4.** Mở giao diện tại `http://localhost:5173`, Swagger tại `http://localhost:8086/swagger-ui/index.html` và Mailpit UI tại `http://localhost:8026`. Gửi yêu cầu đăng ký, đợi email xuất hiện trong Mailpit rồi dùng OTP để xác minh.

[Dữ liệu demo của `dev`](#dữ-liệu-theo-profile) gồm tài khoản `demo@busbooking.local` (USER, có sẵn booking) và `admin@busbooking.local` (ADMIN), mật khẩu `matkhau123`, đã xác minh email; kèm danh mục, chuyến xe và các tài khoản `khach001`…`khach150@busbooking.local`.

**Dừng hệ thống** (không xóa database volume):

```powershell
docker compose down
```

**Dùng chung quota xác thực qua Redis.** `deploy/compose.scale.yaml` (xem mục 7.6) thêm Redis trên mạng riêng của Compose và bật `AUTH_RATE_LIMIT_BACKEND=redis`; backend chạy một mình dùng bộ đếm local. Khi triển khai nhiều backend, dùng chung Redis, `AUTH_RATE_REDIS_PREFIX` và các giá trị quota. Có thể cấu hình kết nối Redis ngoài Compose bằng các biến `SPRING_DATA_REDIS_*`.

Nginx ghi `X-Forwarded-For` từ kết nối trực tiếp. Cấu hình Compose tin địa chỉ proxy `172.31.241.2`. Khi triển khai ở mạng khác, dùng địa chỉ chính xác của proxy tin cậy và cấu hình proxy ghi đè header do client gửi.

**Triển khai trên máy người khác truy cập được.** Trong `.env` đặt thêm:

- `SPRING_PROFILES_ACTIVE=prod` tắt Swagger theo mặc định. Giữ `SPRING_FLYWAY_LOCATIONS=classpath:db/migration` để chỉ nạp schema và hai vai trò.
- `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH=true`, `SMTP_STARTTLS=true`, `SMTP_FROM`: nhà cung cấp email thật; mặc định gửi vào Mailpit.

Bật HTTPS bằng cách đặt chứng chỉ của tên miền vào `deploy/certs/fullchain.pem` và `deploy/certs/privkey.pem` (ví dụ từ Let's Encrypt; thư mục `deploy/certs/` không được commit), rồi chạy:

```powershell
docker compose -f compose.yaml -f deploy/compose.tls.yaml up -d --build
```

[Nginx TLS](../deploy/nginx/nginx-tls.conf) phục vụ HTTPS trên cổng 443 với TLS 1.2/1.3 và HSTS `includeSubDomains`. Cổng 80 chuyển hướng sang HTTPS trừ đường dẫn xác minh ACME. [Overlay TLS](../deploy/compose.tls.yaml) có profile `acme` để gia hạn qua Certbot. [Cấu hình chung](../deploy/nginx/nginx-app.conf) giới hạn body ở `1m` và gửi CSP, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy` và `Permissions-Policy`.

> **Không dùng `docker compose down -v`** khi muốn giữ dữ liệu. Compose hiện có backend service; khi dùng cách 2 để chạy Java local, dừng backend Compose nếu đang chạy (`docker compose stop backend`), chỉ khởi động `postgres` và dùng SMTP truy cập được từ host theo mục 7.5.

### Deploy lên Render và Neon

Render kiểm tra `GET /readyz` trên cổng ứng dụng. Endpoint chỉ công bố trạng thái tổng hợp của Spring Boot và kết nối DB. Khi sẵn sàng, ứng dụng trả HTTP 200 với `{"status":"UP"}`. Khi chưa sẵn sàng hoặc DB lỗi, ứng dụng trả HTTP 503. Các đường dẫn `/actuator/*` vẫn thuộc cổng quản trị.

[Blueprint Render](../render.yaml) đặt `autoDeployTrigger: checksPass` cho API và web. Khi dùng nhánh `dev`, cả hai dịch vụ chờ [CI](../.github/workflows/ci.yml) thành công trước khi tự triển khai. Blueprint mô tả backend (Docker, profile `prod`) và frontend (static site, không có bước build). `frontend/config.js` để trống URL API, trình duyệt gọi `/api` cùng origin và Render rewrite `/api/*` tới backend. Backend kết nối tới PostgreSQL quản trị bên ngoài và gửi email qua SMTP.

1. **PostgreSQL:** tạo database và lấy chuỗi kết nối của endpoint **direct**, không phải *pooled*, vì pooler bỏ các lệnh `SET lock_timeout`/`SET TIME ZONE` mà Hikari chạy cho mỗi kết nối. Đổi sang dạng JDBC: `jdbc:postgresql://<host>/<db>?sslmode=require`.
2. **SMTP:** chuẩn bị nhà cung cấp SMTP hỗ trợ cổng thay thế STARTTLS (`2587` trong `render.yaml`, vì nhiều nền tảng cloud miễn phí chặn cổng 25/465/587) và tạo SMTP credential / API key. Tùy cấu hình `SMTP_FROM`:
   - **Có domain riêng:** xác minh domain (SPF, DKIM) và đặt `SMTP_FROM` là địa chỉ thuộc domain đó (ví dụ `no-reply@tenmien.vn`) để gửi được cho mọi người.
   - **Không có domain (chế độ thử):** dùng địa chỉ sandbox của nhà cung cấp SMTP (thường chỉ giao thư tới email chủ tài khoản để tự xác minh tài khoản quản trị).
3. **Triển khai từ Blueprint (`render.yaml`):** trỏ vào repo và nhánh, rồi nhập các biến môi trường `sync: false` (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD`, `SMTP_PASSWORD`, `SMTP_FROM` và các biến SMTP tương ứng). Ba secret JWT/OTP được tự sinh.
4. Frontend gọi `/api` trên cùng origin để trình duyệt giữ refresh cookie `Secure`. Trong `render.yaml`, đặt `CORS_ALLOWED_ORIGINS` của backend thành origin của frontend và trỏ rule rewrite `/api/*` về đúng URL backend. Triển khai frontend và backend từ cùng bản phát hành. Tài khoản có phiên cũ trong `sessionStorage` cần đăng nhập lại một lần.
5. **Dữ liệu và quyền.** Trước khi bật tự triển khai, xác minh DB đích, lịch sử migration và hai tài khoản theo [hướng dẫn Flyway](#khởi-tạo-và-phân-quyền-postgresql).
6. **Tài khoản quản trị:** profile `prod` không nạp tài khoản demo. Dùng quy trình [cấp quyền và khôi phục 2FA](#79-quản-trị-tài-khoản-admin) sau khi backend đã áp dụng migration V1–V7.

Giới hạn trên gói tài nguyên miễn phí:

- Backend có thể ngủ sau khoảng 15 phút không có request. Đo local với `--cpus 0.1 --memory 512m`: khởi động mất khoảng 6–7 phút (lần đầu kèm migration khoảng 7 phút), RAM khoảng 375 MB. Nên mở trang trước buổi demo vài phút; email trong hàng đợi chỉ được gửi khi backend đang thức.
- Rate limit theo IP đọc `X-Forwarded-For` (`SERVER_FORWARD_HEADERS_STRATEGY=native`) và chỉ tin proxy trong dải địa chỉ nội bộ. Sau khi deploy, thử đăng nhập sai từ hai mạng khác nhau: nếu mạng thứ hai cũng bị `429` ngay thì proxy của nền tảng nằm ngoài dải đó.

## 7.5. Cách 2: Chạy Spring Boot trực tiếp trên Windows

Dùng cách này khi cần debug backend bằng VS Code/IntelliJ hoặc khi Compose chỉ chạy các dịch vụ phụ trợ.

**Bước 1.** Khởi động PostgreSQL (có thể dùng `docker compose up -d postgres`) và SMTP thử nghiệm trước; kiểm tra host/port đang publish:

```powershell
docker ps
```

Mailpit trong Compose không publish SMTP 1025 ra host, nên backend local không dùng được cổng đó của service này. Có thể chạy **một container Mailpit riêng** cho backend local, miễn là cổng 1025/8025 chưa bị chiếm:

```powershell
docker run -d --name busbooking-auth-mailpit `
  -p 127.0.0.1:1025:1025 `
  -p 127.0.0.1:8025:8025 `
  axllent/mailpit:v1.21
```

Mailpit UI: `http://localhost:8025`. Nếu container đã tồn tại, dùng `docker start busbooking-auth-mailpit` thay vì `docker run` lần nữa.

**Bước 2.** Khai báo biến môi trường cho tiến trình PowerShell. Ví dụ dưới dùng PostgreSQL của `compose.yaml` tại `5435/busbooking_dev_fresh`; nếu tự tạo database khác, thay cả cổng và tên DB theo môi trường thực tế. Cung cấp mật khẩu/secret **của môi trường phát triển**, không đưa chúng vào source code:

```powershell
$env:SPRING_PROFILES_ACTIVE = "dev"
$env:DB_URL = "jdbc:postgresql://localhost:5435/busbooking_dev_fresh"
$env:DB_USERNAME = "busbooking_app"
$env:DB_PASSWORD = Read-Host "Mật khẩu ứng dụng"
$env:DB_MIGRATION_USERNAME = "busbooking_user"
$env:DB_MIGRATION_PASSWORD = Read-Host "Mật khẩu Flyway"

# Tạo ba secret độc lập dùng trong phiên demo.
# Giữ giá trị ổn định qua các lần khởi động.
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$jwtBytes = New-Object byte[] 32
$otpBytes = New-Object byte[] 32
$outboxBytes = New-Object byte[] 32
$rng.GetBytes($jwtBytes)
$rng.GetBytes($otpBytes)
$rng.GetBytes($outboxBytes)
$env:JWT_SECRET = [Convert]::ToBase64String($jwtBytes)
$env:EMAIL_OTP_SECRET = [Convert]::ToBase64String($otpBytes)
$env:OTP_OUTBOX_SECRET = [Convert]::ToBase64String($outboxBytes)
$rng.Dispose()
$env:JWT_ISSUER = "busbooking"

$env:SMTP_HOST = "127.0.0.1"
$env:SMTP_PORT = "1025"
$env:SMTP_AUTH = "false"
$env:SMTP_STARTTLS = "false"
$env:SMTP_FROM = "noreply@example.com"
$env:API_DOCS_ENABLED = "true"
```

**Bước 3.** Build và chạy. Profile `dev` nạp sẵn tài khoản `admin@busbooking.local` (ADMIN). Với DB không có dữ liệu demo, cấp quyền ADMIN cho tài khoản `USER` đang ở trạng thái `ACTIVE` và đã xác minh email bằng script [`deploy/admin-account.sql`](../deploy/admin-account.sql) theo hướng dẫn tại mục 7.9.

```powershell
.\mvnw.cmd -DskipTests clean package
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.jvmArguments=-Duser.timezone=Asia/Ho_Chi_Minh'
```

Ứng dụng sử dụng cấu hình `dev` trong phiên PowerShell trên. Khi chạy bằng IDE, cần khai báo **cùng các biến môi trường** trong Run Configuration. Nếu PostgreSQL/SMTP chạy **trong container** và backend cũng chạy **trong container**, không dùng `localhost` để kết nối container khác; thay bằng hostname/service tương ứng của Docker network.

## 7.6. Kiểm tra sau khi khởi chạy

Với backend local cổng 8085 hoặc Compose publish 8086, khi tài liệu API được bật:

| Thành phần | URL |
|---|---|
| Giao diện web | http://localhost:5173 (Compose, qua Nginx; API cùng origin tại http://localhost:5173/api) |
| Swagger UI | http://localhost:8085/swagger-ui/index.html (local); http://localhost:8086/swagger-ui/index.html (Compose) |
| OpenAPI JSON | http://localhost:8085/v3/api-docs (local); http://localhost:8086/v3/api-docs (Compose) |
| Base API | http://localhost:8085/api (local); http://localhost:8086/api (Compose) |
| Mailpit (nếu có) | http://localhost:8025 (container riêng cho local); http://localhost:8026 (Compose) |
| Actuator health | http://127.0.0.1:8081/actuator/health (local); http://127.0.0.1:8087/actuator/health (Compose) |
| Metric pool DB | http://127.0.0.1:8081/actuator/metrics/hikaricp.connections.active (local); cổng 8087 với Compose. Xem thêm `hikaricp.connections.pending`, `.max`, `.idle`, `.acquire` |

Actuator chạy trên cổng riêng (`MANAGEMENT_PORT`, mặc định 8081). Khi chạy Java trực tiếp, `MANAGEMENT_ADDRESS` mặc định là `127.0.0.1`. Trong Compose, backend lắng nghe trên `0.0.0.0` bên trong container để Prometheus thu thập số liệu. Compose mặc định chỉ mở cổng này trên host tại `127.0.0.1:8087`. Cổng API 8085/8086 không phục vụ `/actuator`. Chỉ mở `health`, `metrics` và `prometheus` (bản scrape cho Prometheus); health không hiện chi tiết và không tính SMTP. Khi dùng Redis cho rate limit, đặt `MANAGEMENT_HEALTH_REDIS=true` để health phản ánh Redis.

**Monitoring tùy chọn cho kiểm tải.** Mặc định có Actuator health/metrics, console log và file `security-audit.log` xoay vòng hằng ngày. [Chính sách lưu file](../deploy/observability/README.md) mặc định giới hạn 90 ngày và 1 GiB cho các file nén. Collector và dashboard chỉ chạy khi bật profile tương ứng. Bật profile `metrics` khi cần thu metric của mọi backend (tìm theo DNS tên dịch vụ `backend`) và PostgreSQL qua `postgres_exporter` (gồm số lock đang chờ). PostgreSQL luôn bật `log_lock_waits`:

```powershell
docker compose --profile metrics up -d
```

Prometheus ở http://127.0.0.1:9090, thu mỗi 5 giây. `run_soak.py` chỉ cần profile `metrics`. Muốn xem biểu đồ, bật profile `dashboard` (tự khởi động cả Prometheus và postgres-exporter):

```powershell
docker compose --profile dashboard up -d
```

Grafana ở http://127.0.0.1:3000 (dashboard `BusBooking`, xem không cần đăng nhập, chỉ nghe loopback): request/s và mã phản hồi, p95/p99 theo endpoint, request/s theo instance, kết nối Hikari đang chờ/đang dùng, lock PostgreSQL đang chờ, heap JVM. Volume `audit_logs` chứa file log vận hành. PostgreSQL lưu [nhật ký kiểm toán](#tra-cứu-nhật-ký-kiểm-toán) độc lập với các profile monitoring.

Sau khi đo, dừng riêng monitoring; lệnh `up` mặc định không tự tắt các dịch vụ tùy chọn đã chạy:

```powershell
docker compose --profile dashboard stop grafana prometheus postgres-exporter
```

Xem cấu hình, log và cách dùng cùng overlay tại [`deploy/observability/README.md`](../deploy/observability/README.md). Stack có rule cảnh báo trong Prometheus nhưng chưa cấu hình gửi thông báo.

**Chạy nhiều backend sau Nginx.** `deploy/compose.scale.yaml` bỏ tên container và cổng publish của backend để chạy nhiều replica, thêm Redis để rate limit auth dùng chung; frontend Nginx chia request cho mọi replica:

```powershell
docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile metrics up -d --scale backend=3
```

Nginx chỉ phân giải tên `backend` lúc khởi động, nên đổi số replica xong phải restart service `frontend`. Truy cập API qua http://localhost:5173/api.

### Đồng bộ OpenAPI

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) lấy đặc tả từ `/v3/api-docs` qua MockMvc với profile `test`, ghi `target/openapi.actual.json` và so sánh với [bản trong repo](openapi.json). CI chạy kiểm tra này trong `mvn verify`. Phép so sánh bỏ qua `servers` ở cấp gốc và thứ tự khóa trong object JSON, giữ nguyên thứ tự phần tử trong mảng.

Khi so sánh với môi trường bật cookie `Secure`, kiểm tra cả tên cookie trong `components.securitySchemes`. Springdoc lấy tên từ cấu hình phiên đang chạy. Bản trong repo dùng tên cookie của profile `test`. Xem [hợp đồng phiên](05-api-design.md#55-openapi-swagger) để đối chiếu với môi trường triển khai.

Để kiểm tra riêng, chuẩn bị [DB kiểm thử](#77-kiểm-thử-và-benchmark) rồi chạy từ thư mục gốc.

```powershell
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

Nếu test báo `OpenAPI drift`, đối chiếu thay đổi với hợp đồng API. Khi thay đổi là chủ đích, dùng Python 3 để định dạng lại bản vừa sinh, kiểm tra diff rồi chạy lại test. Đưa bản JSON vào cùng commit với mã nguồn.

```powershell
@"
import json
from pathlib import Path

spec = json.loads(Path("target/openapi.actual.json").read_text(encoding="utf-8"))
Path("docs-improvement/openapi.json").write_text(
    json.dumps(spec, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
"@ | python -
git diff -- docs-improvement/openapi.json
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

Swagger có thể bị tắt ngoài profile `dev`/`test` nếu chưa bật `API_DOCS_ENABLED`; **404 từ Swagger không đồng nghĩa backend bị lỗi**.

### Kiểm tra chức năng tối thiểu

1. `POST /api/auth/register` — đăng ký một email thử nghiệm; chưa nhận JWT.
2. Mở Mailpit hoặc hộp thư đã cấu hình để lấy OTP; gọi `POST /api/auth/verify-email`.
3. `POST /api/auth/login` — nhận JWT, dùng Swagger **Authorize** với Bearer token.
4. `GET /api/auth/me`, `GET /api/locations`, `GET /api/trips` — kiểm tra xác thực và dữ liệu công khai.
5. `POST /api/bookings` — giữ ghế cho chuyến còn chỗ (vé `HELD`, giữ 10 phút theo `BOOKING_HOLD_MINUTES`); `POST /api/bookings/{bookingId}/confirm` để xác nhận trước hạn, quá hạn thì vé thành `EXPIRED` và ghế được trả lại; kiểm tra xem/hủy booking theo quyền.
6. Dùng tài khoản có quyền phù hợp để thử API quản trị; `USER` không được truy cập endpoint chỉ dành cho `ADMIN`.

Xem [hợp đồng 44 endpoint](05-api-design.md#52-danh-sách-các-api-đã-triển-khai), [đặc tả OpenAPI và phản hồi xác thực](05-api-design.md#55-openapi-swagger) và [cách cập nhật client](05-api-design.md#56-cập-nhật-client).

## 7.7. Kiểm thử và benchmark

Test dùng profile `test` với database riêng. `application-test.properties` đọc `TEST_DB_URL` (mặc định `jdbc:postgresql://localhost:55433/busbooking_test`), `TEST_DB_USERNAME` (mặc định `busbooking_test`) và `TEST_DB_PASSWORD`. Khởi động PostgreSQL test (tự chọn mật khẩu):

```powershell
docker run -d --rm --name busbooking-test-db -e POSTGRES_DB=busbooking_test -e POSTGRES_USER=busbooking_test -e POSTGRES_PASSWORD=<mật-khẩu-test> -p 127.0.0.1:55433:5432 postgres:16-alpine
```

Đặt mật khẩu tương ứng cho phiên PowerShell (URL và user đã khớp giá trị mặc định):

```powershell
$env:TEST_DB_PASSWORD = "<mật-khẩu-test>"
```

```powershell
# Chạy các bài kiểm thử Maven
.\mvnw.cmd test
```

```powershell
# Build JAR để đóng gói/bàn giao
.\mvnw.cmd -DskipTests clean package
```

Test Redis rate limit (`RedisRateLimitIntegrationTest`) chỉ chạy khi có biến `TEST_REDIS_PORT` trỏ tới một Redis trên `127.0.0.1`, như CI (`.github/workflows/ci.yml` chạy `mvn -B verify` với service PostgreSQL 16 và Redis 7, rồi build Docker image và kiểm tra `docker compose ... config` với cả hai overlay).

**Không trỏ integration test vào database development có dữ liệu cần giữ.** Kiểm tra `application-test.properties`, `TEST_DB_URL` và các biến liên quan trước khi chạy test. Lệnh `test` mặc định chưa bao gồm các class `*SmokeIT`; có thể chạy riêng bằng `.\mvnw.cmd "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" test` khi database test và Mailpit sẵn sàng.

Baseline hiệu năng GET Trip / POST Booking Pha 1 trên Kaggle CPU, script Locust, dữ liệu giả lập và kết quả nằm ở [`../load-tests/`](../load-tests/). Bài benchmark Kaggle chạy Java + PostgreSQL + Locust trong notebook, **không yêu cầu Docker bên trong Kaggle**.

Để kiểm tra kế hoạch truy vấn trên PostgreSQL, dùng [bộ script SQL trên DB tạm riêng](../load-tests/sql/README.md).

## 7.8. Xử lý lỗi thường gặp

| Hiện tượng | Kiểm tra / xử lý |
|---|---|
| `Connection refused` PostgreSQL | `docker compose ps` hoặc `docker ps`; kiểm tra đúng **cổng host**, database, user, password và network |
| Flyway checksum mismatch | Đối chiếu `public.flyway_schema_history` với `db/migration`. Chỉ khởi tạo mới trên DB trống. |
| Lỗi quyền audit | Kiểm tra `USAGE` trên `audit` cùng `INSERT` và `SELECT` trên `audit.audit_log`. Tài khoản ứng dụng phải khác tài khoản Flyway ở production. |
| PostgreSQL từ chối múi giờ `Asia/Saigon` | Đặt JVM option `-Duser.timezone=Asia/Ho_Chi_Minh` khi chạy từ IDE hoặc JAR trực tiếp. |
| Backend không lên vì JWT/OTP secret | Kiểm tra ba secret Base64 độc lập. JWT và HMAC OTP cần ít nhất 32 byte, còn khóa mã hóa hàng đợi email (`OTP_OUTBOX_SECRET`) cần đúng 32 byte sau giải mã. |
| Không nhận OTP | Kiểm tra SMTP, Mailpit và log worker. Khi chạy backend trên host, dùng cổng SMTP publish ra host. Worker thử lại với giãn cách tăng dần (5 giây đến 2 phút), tối đa 8 lần trong thời hạn OTP. |
| Swagger trả 404 | Kiểm tra profile `dev`, `API_DOCS_ENABLED` và cổng publish backend |
| HTTP `401` / `403` | Kiểm tra JWT, trạng thái xác minh email, role và ownership; đây có thể là phản hồi phân quyền đúng |
| HTTP `429` khi thử auth | Rate limit đăng ký/đăng nhập/OTP; chờ hết cửa sổ giới hạn thay vì gọi liên tục |
| HTTP `503` ở endpoint auth khi bật Redis | Kiểm tra kết nối Redis. Auth trả `Retry-After` trong khi chưa xác định được quota. |
| Port 5173/8085/8086/8087/5435/55433/1025/8025/8026 bị chiếm | Dùng `docker ps`, `Get-NetTCPConnection -State Listen`; điều chỉnh cổng phù hợp trong cấu hình |
| Chạy Java trong container không kết nối được DB | JDBC URL không được dùng `localhost` để chỉ container PostgreSQL khác; dùng tên service/network thực tế |


### Khôi phục thư hủy chuyến

Khi SMTP gián đoạn, worker thử lại thư hủy chuyến với khoảng cách tối đa 15 phút. Nếu lần gửi thất bại sau ít nhất 7 ngày kể từ khi tạo việc, log ERROR có mã `TRIP_NOTICE_DELIVERY_FAILED` và mã công việc. Dùng mã này làm điều kiện cảnh báo trong hệ thống thu thập log. Truy vấn các công việc chờ đối soát mà không xuất nội dung thư.

```sql
SELECT id, attempts, created_at, failed_at
FROM notification_jobs
WHERE kind = 'TRIP_CANCELLED' AND failed_at IS NOT NULL
ORDER BY failed_at, id;
```

Sau khi khôi phục SMTP và xác nhận nhà cung cấp chưa nhận thư, gọi [hàm gửi bù của V7](../src/main/resources/db/migration/V7__trip_notice_recovery.sql) trên đúng DB. Thay `123` bằng mã công việc đã xác minh. Flyway chỉ tạo hàm. Dùng tài khoản sở hữu hàm hoặc tài khoản vận hành được cấp quyền `EXECUTE` trên hàm và quyền đọc, cập nhật cần thiết trên `public.notification_jobs`.

```sql
SELECT * FROM public.retry_trip_notice(123);
```

Một dòng trả về nghĩa là đã xếp lại việc. Không có dòng nghĩa là chưa xếp lại, cần kiểm tra trạng thái trước khi thao tác tiếp. Khi gửi thành công, worker đặt `finished_at` và xóa payload. Nếu vẫn lỗi, công việc quay lại trạng thái chờ xử lý thủ công. Giữ nguyên khóa `OTP_OUTBOX_SECRET` để giải mã thư tồn đọng. Không chạy worker phiên bản V5 đồng thời với V7 vì quy tắc dọn sau 8 lượt ở bản cũ có thể làm mất thư.

### Kiểm tra Flyway theo module

Chạy riêng bằng lệnh dưới đây, hoặc chạy `.\mvnw.cmd -B verify` như CI:

```powershell
.\mvnw.cmd -B "-Dtest=FlywaySchemaIntegrationTest" test
```

Dùng PostgreSQL 16 dành riêng cho kiểm thử (container `busbooking-test-db` ở mục 7.7 là đủ). Tài khoản `TEST_DB_USERNAME` cần quyền CREATEDB để suite tạo và dọn các DB kiểm thử riêng trong cùng cụm.
Suite kiểm tra các bảng theo module, khả năng chạy lại, trigger thu hồi phiên khi thay đổi TOTP và việc từ chối lịch sử có checksum khác.

## 7.9. Quản trị tài khoản ADMIN

Người vận hành chạy [deploy/admin-account.sql](../deploy/admin-account.sql) trên **DB ứng dụng** bằng tài khoản DB có quyền cập nhật tài khoản, thu hồi refresh token và ghi sự kiện audit. Các ví dụ dùng cấu hình kết nối PostgreSQL tên `busbooking-prod`. Dùng kết nối trực tiếp và cơ chế lưu thông tin đăng nhập của PostgreSQL.

### Cấp và thu quyền

1. Kiểm tra tài khoản `USER` của người nhận quyền đang ở trạng thái `ACTIVE` và đã xác minh email. Xác minh người nhận quyền và ghi một mã yêu cầu trong hệ thống vận hành.
2. Chạy lệnh dưới đây từ thư mục gốc của dự án. Dùng `revoke` thay cho `grant` khi cần thu quyền.
3. `ADMIN` đăng nhập lại, vào **Quản trị → Tài khoản & bảo mật** và nhập mật khẩu hiện tại. Thêm khóa vào ứng dụng xác thực, xác nhận bằng mã 6 số, rồi đăng nhập lại bằng mật khẩu và mã mới. API quản trị trả `403` trước khi xác nhận 2FA.

```powershell
psql -X "service=busbooking-prod" --set=action=grant --set=account_email=operator@example.com --set=change_ref=OPS-123 --file=deploy/admin-account.sql
```

### Thay hoặc khôi phục thiết bị xác thực

- **Còn thiết bị cũ:** đăng nhập rồi chọn **Thay thiết bị xác thực**. Cung cấp mật khẩu và mã chưa dùng từ thiết bị cũ. Thiết bị cũ vẫn hoạt động cho đến khi xác nhận mã trên thiết bị mới. Xác nhận thay thiết bị sẽ thu hồi phiên cũ.
- **Mất thiết bị:** người vận hành xác minh danh tính qua kênh đã biết, xác nhận tài khoản đã nằm trong quyền kiểm soát của chủ sở hữu và thực hiện đổi mật khẩu nếu nghi ngờ lộ thông tin đăng nhập. Sau đó chạy lệnh `recover` và thông báo cho chủ tài khoản qua kênh đã xác minh. Chủ tài khoản đăng nhập lại và thiết lập 2FA trên thiết bị mới. Khôi phục giữ vai trò `ADMIN`, xóa yếu tố cũ và thu hồi phiên. API quản trị tiếp tục bị khóa đến khi hoàn tất thiết lập và đăng nhập lại.

```powershell
psql -X "service=busbooking-prod" --set=action=recover --set=account_email=operator@example.com --set=change_ref=OPS-124 --file=deploy/admin-account.sql
```

Mỗi thao tác cập nhật tài khoản và ghi sự kiện trong cùng giao dịch. Script chạy trực tiếp trên PostgreSQL nên `actor_id` và `request_id` là `NULL`. Trường `subject_id` chứa ID tài khoản được thay đổi.

### Tra cứu nhật ký kiểm toán

Mở **Quản trị → Nhật ký kiểm toán** (`/admin.html#audit-logs`). Chọn **Từ lúc** và **Đến trước** theo giờ Việt Nam, nhập hành động hoặc chọn kết quả rồi bấm **Áp dụng**. Trong **Bộ lọc nâng cao**, có thể tìm theo ID người thực hiện, loại và ID đối tượng hoặc mã yêu cầu. Chọn **Chi tiết** để xem từng sự kiện. **Làm mới** tải lại trang đầu với bộ lọc đã áp dụng.

Ví dụ để xem mọi sự kiện ngày 13/12/2026 theo giờ Việt Nam, nhập từ 00:00 ngày 13/12 đến trước 00:00 ngày 14/12. API tương ứng là `GET /api/admin/audit-logs?from=2026-12-12T17:00:00Z&to=2026-12-13T17:00:00Z`. API nhận từng mốc độc lập theo ISO 8601 có múi giờ, bao gồm `from` và loại trừ `to`. Khi dùng độ lệch dương trong URL, mã hóa dấu `+` thành `%2B`. Sai định dạng hoặc `from >= to` trả về HTTP 400.

`ADMIN` đã đăng nhập với 2FA có thể gọi `GET /api/admin/audit-logs?action=admin.role_granted&outcome=SUCCEEDED&page=0&size=20` bằng Bearer token. `GUEST` nhận `401`. `USER` và `ADMIN` chưa hoàn tất 2FA nhận `403`.

Mỗi sự kiện trả về `eventId`, `occurredAt`, `action`, `outcome`, `actorId`, `subjectType`, `subjectId`, `requestId` và hai trường metadata được phép là `reason`, `changeRef`. Dùng `requestId` để đối chiếu HTTP hoặc cặp `subjectType` và `subjectId` để xem lịch sử đối tượng. Mặc định trang 0, 20 dòng, tối đa 100 dòng mỗi trang. API chỉ đọc và phản hồi đặt `Cache-Control: no-store`.

Nếu cần xem role PostgreSQL đã thực hiện thao tác ngoài HTTP, dùng kết nối tới DB ứng dụng có `USAGE` trên schema `audit` và `SELECT` trên bảng `audit.audit_log`. Ví dụ sau đối chiếu hai mã yêu cầu ở trên. Thay chúng bằng mã thực tế khi kiểm tra.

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

Với thao tác qua HTTP, dùng `request_id` để đối chiếu với header `X-Request-Id`. Một request có thể tạo nhiều sự kiện. [ADR-006](adr/ADR-006-isolate-audit-schema.md) liệt kê các thao tác được ghi. File `security-audit.log` có thể chứa giao dịch đã rollback và không chứa các thao tác chạy trực tiếp qua SQL.

**Đọc tiếp** · [Mục lục](README.md) · [08 · Kiểm chứng và đánh giá](08-verification-and-validation.md)
