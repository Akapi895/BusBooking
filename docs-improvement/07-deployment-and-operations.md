# 7. Triển khai và vận hành (Deployment and Operations)

- [7.1. Tổng quan triển khai](#71-tổng-quan-triển-khai-deployment-overview)
- [7.2. Cấu hình hệ thống](#72-cấu-hình-hệ-thống-system-configuration)
- [7.3. Local Deployment](#73-local-deployment)
- [7.4. Cloud Deployment](#74-cloud-deployment)
- [7.5. Giám sát và xác minh](#75-giám-sát-và-xác-minh-monitoring-and-verification)
- [7.6. Quản trị hệ thống](#76-quản-trị-hệ-thống-system-administration)

## 7.1. Tổng quan triển khai (Deployment Overview)

| Thành phần | [Local Deployment](#73-local-deployment) | [Cloud Deployment](#74-cloud-deployment) | [Self-hosted Deployment](#self-hosted-deployment) |
|---|---|---|---|
| Điều kiện | Docker với Linux containers và Compose | Quyền cấu hình GitHub Actions, Render, Neon và SMTP | Máy chủ riêng, Docker Compose, tên miền và chứng chỉ TLS |
| Frontend | Nginx trên cổng `5173` | Render Static Site | Nginx trên cổng `80` và `443` |
| Backend | Spring Boot, `dev` | Render Web Service, `prod` | Spring Boot, `prod` |
| PostgreSQL | PostgreSQL 16, volume `busbooking_data` | Neon, kết nối trực tiếp qua TLS | PostgreSQL 16, volume riêng trên máy chủ |
| Email | Mailpit | Resend SMTP qua STARTTLS | SMTP có xác thực |

Mỗi tiến trình backend chạy đủ [9 module và 27 thành phần logic](03-system-architecture.md#321-thành-phần-logic-logical-components). Frontend chuyển tiếp `/api/*` đến backend. Xem [sơ đồ triển khai](diagrams/deployment/README.md).

## 7.2. Cấu hình hệ thống (System Configuration)

### Biến môi trường

| Nhóm | Biến môi trường | Quy tắc |
|---|---|---|
| Kết nối ứng dụng | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Tài khoản chỉ có quyền cần thiết để chạy ứng dụng |
| Flyway | `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` | Tài khoản sở hữu đối tượng trong cùng cơ sở dữ liệu |
| Ký JWT | `JWT_SECRET` | Khóa Base64, tối thiểu 32 byte sau giải mã |
| Xác minh OTP qua email | `EMAIL_OTP_SECRET` | Khóa Base64 độc lập, tối thiểu 32 byte sau giải mã |
| Mã hóa dữ liệu | `OTP_OUTBOX_SECRET` | Khóa Base64 độc lập, đúng 32 byte sau giải mã |
| Gửi thư | `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS` | Cấu hình theo máy chủ SMTP của môi trường |

Docker Compose đọc `.env` qua [compose.yaml](../compose.yaml), Render dùng [render.yaml](../render.yaml).

Các tham số còn lại đã có giá trị mặc định trong [application.properties](../src/main/resources/application.properties) và [compose.yaml](../compose.yaml). [.env.docker.example](../.env.docker.example) liệt kê những tham số thường đổi.

### Quản lý khóa bí mật

- **Tạo khóa** - Chạy `openssl rand -base64 32` ba lần trong phiên riêng tư cho mỗi môi trường.
- **Lưu trữ** - Lưu khóa trong kho bí mật, dùng chung giữa các bản sao backend. Loại mật khẩu, khóa và `.env` khỏi Git.
- **Triển khai lại và khôi phục** - Giữ nguyên `OTP_OUTBOX_SECRET` kể cả khi hàng đợi trống.

### Khởi tạo và phân quyền PostgreSQL

- **Schema** - [Flyway V1–V5](04-database-design.md#41-tổng-quan) quản lý `public` (nghiệp vụ) và `audit` (kiểm toán) trong cùng cơ sở dữ liệu.

| Vai trò PostgreSQL | Docker Compose | Yêu cầu trên môi trường production |
|---|---|---|
| Chủ sở hữu chạy Flyway | `busbooking_user` | Có quyền tạo schema, bảng, hàm, trigger và extension `btree_gist` |
| Tài khoản ứng dụng | `busbooking_app` | Có thuộc tính `LOGIN`, không sở hữu cơ sở dữ liệu và không thuộc vai trò chạy Flyway |

- **Tài khoản** - Dùng hai mật khẩu riêng. Tên tài khoản ứng dụng phải khớp `[a-zA-Z_][a-zA-Z0-9_]*`. [Script khởi tạo](../deploy/postgres/01-runtime.sh) chỉ tạo tài khoản trên volume trống. Với tài khoản đã tồn tại, đổi mật khẩu trong PostgreSQL và cập nhật `.env`.
- **Cài đặt lần đầu** - Dùng cơ sở dữ liệu trống. [Flyway V1–V5](adr/ADR-010-manage-data-ownership-and-schema.md) có checksum khác lịch sử cũ, kể cả khi DB cũ cũng dừng ở V5.
- **DB đã có dữ liệu** - Kiểm tra lịch sử và checksum trước khi phát hành. Nếu khác, tạo DB mới, chạy Flyway, chuyển dữ liệu cần giữ và đối soát trước khi chuyển kết nối. Giữ DB cũ để [quay lui phiên bản](#quay-lui-phiên-bản-rollback). Không dùng `repair` hoặc sửa bảng lịch sử để bỏ qua sai lệch.
- **Docker Compose** - Service `migrate` dùng tài khoản chủ sở hữu để chạy Flyway rồi thoát. `backend` khởi động sau đó, chỉ nhận tài khoản ứng dụng và đặt `SPRING_FLYWAY_ENABLED=false`.
- **Render** - API tự chạy Flyway lúc khởi động. Khi cần DB mới, chuẩn bị song song và giữ bản đang phục vụ kết nối với DB cũ cho đến khi phát hành được bản mới.
- **Kiểm tra quyền** - [MigrationPreflight](../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra kết nối và quyền của cả hai tài khoản mỗi khi Flyway chạy. Backend tắt Flyway không chạy bước này, nên sau khi đổi quyền thủ công cần chạy lại `migrate`.

```powershell
# Chạy riêng bước migration ngoài Compose, cùng JAR với backend
java -jar target/busbooking-0.0.1-SNAPSHOT.jar --app.migrate-only=true
```

### Spring Profiles

| Profile | Dữ liệu khởi tạo | Swagger UI và OpenAPI mặc định |
|---|---|---|
| `dev` | Chạy thêm [danh mục và chuyến](../src/main/resources/db/catalogue/R__demo_catalogue.sql) và [tài khoản và vé](../src/main/resources/db/seed/R__dev_seed_data.sql) | Bật |
| `prod` | Chỉ chạy `classpath:db/migration`. Có hai vai trò `USER` và `ADMIN`, chưa có tài khoản demo trên cơ sở dữ liệu mới | Tắt |
| `test` | [Cơ sở dữ liệu kiểm thử riêng](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động), không nạp dữ liệu demo mặc định | Bật |

Chọn profile bằng `SPRING_PROFILES_ACTIVE`. Flyway chạy lại *repeatable migrations* khi checksum thay đổi. Dữ liệu demo vẫn tồn tại sau khi chuyển từ `dev` sang `prod`.

## 7.3. Local Deployment

### Docker Compose

1. Sao chép [.env.docker.example](../.env.docker.example) nếu chưa có `.env`. Trong `.env`, thay các giá trị mẫu bằng hai mật khẩu và ba khóa ở mục 7.2.

   ```powershell
   if (-not (Test-Path .env)) { Copy-Item .env.docker.example .env }
   ```

2. Kiểm tra cấu hình rồi khởi động các dịch vụ. `migrate` ở trạng thái `Exited (0)` là bình thường.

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
| ADMIN | `admin@busbooking.local` | `matkhau123` | [Thiết lập 2FA](#76-quản-trị-hệ-thống-system-administration) bằng mã `DE0000000000000000000001` và đăng nhập lại |

> Cổng `5173` mặc định chỉ lắng nghe trên `127.0.0.1`. Đặt `FRONTEND_BIND=0.0.0.0` để máy khác truy cập, và khi đó dùng `SPRING_PROFILES_ACTIVE=prod` vì profile `dev` có tài khoản demo với mật khẩu đã biết.

- **Dừng hệ thống** - `docker compose down` giữ dữ liệu. Tùy chọn `-v` xóa volume.
- **Phạm vi** - Các bản sao kho mã nguồn cùng dùng tên dự án Compose `busbooking` theo mặc định.

### Mở rộng theo chiều ngang (Horizontal Scaling)

Đặt số bản sao backend theo [cấu hình nhiều bản sao](../deploy/compose.scale.yaml), rồi khởi động lại Nginx để cập nhật danh sách backend. Khi dùng HTTPS, thêm `-f deploy/compose.tls.yaml` sau các tệp Compose khác trong cả hai lệnh.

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
| Cấu hình | Dùng cùng `BOOKING_CANCELLATION_NOTICE_MINUTES` trên mọi bản sao để các vé mới có cùng hạn hủy. |

## 7.4. Cloud Deployment

### Render và Neon

#### Cấu hình dịch vụ

1. **Neon** - Chọn dự án, nhánh dữ liệu và cơ sở dữ liệu. Chuẩn bị [hai tài khoản PostgreSQL](#khởi-tạo-và-phân-quyền-postgresql).
2. **HikariCP** - Dùng *direct endpoint* để giữ cấu hình múi giờ và `lock_timeout` cho từng kết nối.
3. **Render** - Áp dụng [render.yaml](../render.yaml). Chọn nhánh `dev` cho cả `busbooking-api` và `busbooking-web` trong Render.
4. **Biến môi trường** - Nhập bảy biến `sync: false` trong bảng dưới.
5. **Khóa bí mật** - Blueprint tạo ba khóa cho dịch vụ mới. Với cơ sở dữ liệu hiện có, khôi phục khóa tương ứng trước khi chạy.
6. **Định tuyến** - Để trống [URL gốc của API](../frontend/config.js) cho các yêu cầu cùng nguồn. Chuyển tiếp `/api/*` đến URL HTTPS của backend.
7. **CORS** - Đặt `CORS_ALLOWED_ORIGINS` khớp với nguồn của frontend. Xem [cookie phiên và CSRF](adr/ADR-011-secure-browser-sessions.md).

| Biến cần nhập | Giá trị |
|---|---|
| `DB_URL` | `jdbc:postgresql://<direct-host>/<database>?sslmode=require` |
| `DB_USERNAME`, `DB_PASSWORD` | Thông tin đăng nhập của ứng dụng |
| `DB_MIGRATION_USERNAME`, `DB_MIGRATION_PASSWORD` | Thông tin đăng nhập của Flyway |
| `SMTP_PASSWORD`, `SMTP_FROM` | Khóa API Resend và địa chỉ gửi đã xác minh. Blueprint dùng `smtp.resend.com:2587` với STARTTLS |

> **Rủi ro chấp nhận cho môi trường demo.** Gói miễn phí của Render chưa có bước tiền triển khai, nên `busbooking-api` tự chạy Flyway và giữ `DB_MIGRATION_*`. Với gói trả phí, đặt `preDeployCommand: java -jar /app/app.jar --app.migrate-only=true`, `SPRING_FLYWAY_ENABLED=false` và chỉ cấp `DB_MIGRATION_*` cho bước tiền triển khai.

#### Tích hợp và triển khai liên tục (CI/CD)

[GitHub Actions](../.github/workflows/ci.yml) chạy ba công việc song song khi có thay đổi trên `dev`. Hai dịch vụ Render chỉ tự triển khai khi cả ba thành công (`autoDeployTrigger: checksPass`).

| Công việc | Phạm vi kiểm tra |
|---|---|
| `verify` | Maven, ranh giới module trong JAR, HTTP, SMTP và frontend trên Chromium |
| `docker-image` | Tạo Docker image và kiểm tra cấu hình Compose với các tùy chọn mở rộng và TLS |
| `load-harness` | Kiểm thử bộ công cụ tạo tải. [Kiểm tải hệ thống](../load-tests/README.md) được chạy riêng |

- **Trước phát hành** - Kiểm tra lịch sử Flyway, khả năng tương thích của phiên bản cũ với schema mới và điểm khôi phục dữ liệu.
- **Sau khi CI thành công** - Đối chiếu commit, xác nhận cả hai dịch vụ ở trạng thái `Live` và thực hiện [kiểm tra sau triển khai](#75-giám-sát-và-xác-minh-monitoring-and-verification).
- **Khi tăng số bản sao** - Kiểm tra tổng số kết nối tối đa của các pool PostgreSQL. Blueprint hiện tại chưa cấu hình Redis hoặc *autoscaling*, nên cần thêm Redis với `AUTH_RATE_LIMIT_BACKEND=redis`, `SPRING_DATA_REDIS_*`, cùng `AUTH_RATE_REDIS_PREFIX` và `maxmemory-policy volatile-ttl` như [cấu hình nhiều bản sao](../deploy/compose.scale.yaml). Chính sách này giúp Redis bỏ cửa sổ sắp hết hạn khi đầy bộ nhớ, thay vì báo lỗi ghi khiến API xác thực trả `503`.

#### Quay lui phiên bản (Rollback)

| Thời điểm | Cách xử lý |
|---|---|
| Trước khi chuyển phiên bản | Sao lưu dữ liệu và ghi lại commit của API, worker cùng lịch sử Flyway. Thử từng cặp ứng dụng và DB trên bản sao cô lập, không gửi email thật. |
| Khi lịch sử Flyway không tương thích | Tạm dừng ghi và dừng worker trước khi đồng bộ dữ liệu lần cuối. Chuyển ứng dụng và DB theo cặp. [Bản V1–V14 không khởi động được trên DB V1–V5](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị). |
| Khi cần quay lui | Nếu chưa phát sinh ghi mới, khôi phục cặp ứng dụng và DB cũ. Nếu đã có ghi mới, ưu tiên bản sửa tương thích với DB hiện tại. Chỉ chuyển ngược sau khi đối soát và bảo toàn vé, quyền truy cập, nhật ký và trạng thái gửi thư. |
| Trước khi mở lại ghi | Kiểm tra `/readyz`, đăng nhập, tìm chuyến, tồn ghế và hàng đợi email. Ghi nhận thời gian và kết quả [diễn tập chuyển phiên bản](08-verification-and-validation.md#chuyển-phiên-bản-và-phục-hồi-local). |

### Self-hosted Deployment

Dùng máy chủ riêng với volume trống cho lần cài đầu. Tạo `.env` từ [.env.docker.example](../.env.docker.example) và điền [mật khẩu, khóa bí mật](#biến-môi-trường).

- **Email** - Cấu hình `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM`, `SMTP_AUTH=true` và `SMTP_STARTTLS=true`. Ngoài profile `dev`, backend từ chối khởi động nếu `SMTP_HOST` không phải loopback hay `mailpit` mà `SMTP_STARTTLS=false`, để mã OTP không đi qua mạng ở dạng rõ.
- **Chứng chỉ và khóa riêng** - Đặt tại `deploy/certs/fullchain.pem` và `deploy/certs/privkey.pem`.

```powershell
docker compose -f compose.yaml -f deploy/compose.tls.yaml up -d --build
```

- **Overlay TLS** - [Cấu hình TLS](../deploy/compose.tls.yaml) thay cổng `5173` bằng `80` và `443`, luôn chạy `migrate` và `backend` bằng profile `prod`, bất kể `SPRING_PROFILES_ACTIVE` trong `.env`.
- **Volume có dữ liệu demo** - Flyway từ chối khởi động với lỗi `Detected applied migration not resolved locally: dev seed data`. Dùng cơ sở dữ liệu mới. `docker compose down -v` xóa toàn bộ volume của project, nên sao lưu trước nếu còn dữ liệu cần giữ.
- **Tài khoản ADMIN** - Cơ sở dữ liệu mới chưa có ADMIN. Đăng ký tài khoản rồi [cấp quyền](#76-quản-trị-hệ-thống-system-administration).
- **Nginx** - [Cấu hình HTTPS](../deploy/nginx/nginx-tls.conf) chuyển HTTP sang HTTPS, trừ đường dẫn xác minh ACME. Kiểm tra phạm vi HSTS `includeSubDomains`. [Proxy](../deploy/nginx/nginx-app.conf) ghi đè `X-Forwarded-For` bằng địa chỉ kết nối trực tiếp. Chỉ tin cậy địa chỉ reverse proxy đã cấu hình.

## 7.5. Giám sát và xác minh (Monitoring and Verification)

### Kiểm tra trạng thái và khả năng phục vụ

| Điểm truy cập | Docker Compose mặc định | Render |
|---|---|---|
| Giao diện | `http://localhost:5173` | URL HTTPS của `busbooking-web` |
| API | `http://localhost:5173/api` qua Nginx | `/api` trên cùng nguồn với giao diện |
| Trạng thái sẵn sàng | `http://localhost:8086/readyz` | `/readyz` trên `busbooking-api` |
| Actuator | `127.0.0.1:8087` | Nội bộ |
| Hộp thư thử nghiệm | `http://localhost:8026` | Hộp thư của người nhận |

`GET /readyz` trả `200` với `{"status":"UP"}` khi Spring Boot, PostgreSQL và [bước làm nóng](adr/ADR-008-cache-catalogue-snapshots.md#làm-nóng-trước-khi-nhận-tải) đã sẵn sàng, `503` khi chưa. Lỗi khi gọi API đọc bắt buộc trong bước làm nóng sẽ dừng khởi động. SMTP không nằm trong kiểm tra này, cần gửi thư thử nghiệm riêng.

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

- **Thử nghiệm** - Đăng ký, xác minh OTP qua Mailpit và [giữ chỗ, xác nhận, hủy vé](05-api-design.md#534-booking).
- **Production** - Ưu tiên thao tác chỉ đọc với tài khoản đã cấp.
- **Tham khảo** - [kiểm thử tự động](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động) và [đồng bộ OpenAPI](05-api-design.md#55-openapi-swagger).

### Nhật ký và chỉ số vận hành

- **Actuator** - Chỉ mở `health`, `metrics` và `prometheus` trong mạng nội bộ. [Script kiểm tải](../load-tests/phase-comparison/README.md) đọc trực tiếp `/actuator/prometheus` của từng JVM. Hệ thống không triển khai máy chủ Prometheus.
- **Nhật ký kiểm toán** - Dùng `audit.audit_log` trong PostgreSQL để [tra cứu sự kiện](#tra-cứu-nhật-ký-kiểm-toán). Tệp `security-audit.log` chỉ hỗ trợ chẩn đoán và có thể chứa giao dịch đã hoàn tác.
- **Yêu cầu bị chặn** - `401`, `403`, `429` theo IP và lần nhập sai OTP email chỉ có trong `security-audit.log`. Đăng nhập, làm mới phiên và đặt lại mật khẩu bị từ chối được ghi vào `audit.audit_log`. Xem [ghi nhật ký bảo mật](09-security-architecture.md#nhật-ký-bảo-mật).
- **Xoay tệp log bảo mật** - [Logback](../src/main/resources/logback-spring.xml) xoay `security-audit.log` hằng ngày trong volume `audit_logs`, mặc định giữ tối đa 90 ngày (`SECURITY_AUDIT_RETENTION_DAYS`) và 1 GiB. Biến này không ảnh hưởng đến [thời hạn bảo vệ bản ghi trong DB](adr/ADR-006-isolate-audit-schema.md#quyền-và-thời-hạn-lưu).
- **Chờ khóa** - PostgreSQL trong Compose ghi các lần chờ khóa dài hơn 1 giây vào log qua `log_lock_waits`.
- **Redis** - Đặt `MANAGEMENT_HEALTH_REDIS=true` để đưa Redis vào trạng thái sức khỏe tổng thể.

#### Chỉ số cần theo dõi

Đọc qua `/actuator/metrics/{tên chỉ số}` trên cổng quản trị.

| Phạm vi | Chỉ số | Khi nào cần xử lý |
|---|---|---|
| BCrypt | `auth.bcrypt.waiting`, `auth.bcrypt.rejected` | Số luồng chờ hoặc số lần từ chối tăng. Đối chiếu với CPU và P95 đăng nhập |
| Kết nối DB | `hikaricp.connections.pending`, `hikaricp.connections.timeout`, `http.db.connection.timeouts` | Kiểm tra giao dịch giữ kết nối lâu và khóa DB trước khi đổi kích thước pool. Nhãn `phase` tách bước xác thực và nghiệp vụ |
| Tìm và xem chuyến | `trip.read.queue.timeouts` | Yêu cầu hết hạn chờ suất đọc. Đối chiếu với số phản hồi `503` |
| JVM | `process.cpu.usage`, `jvm.memory.used`, `jvm.gc.pause` | Heap sau nhiều chu kỳ GC vẫn tăng dưới tải ổn định |
| Bộ nhớ đệm danh mục | `catalogue.cache.requests`, `catalogue.cache.failures`, `catalogue.cache.revision.failures` | Có lỗi nạp hoặc tỷ lệ `hit` giảm. Với lỗi đọc phiên bản, kiểm tra quyền `SELECT` trên `public.catalogue_revision` |
| Hàng đợi email | `notification.queue.pending`, `notification.queue.oldest`, `notification.queue.exhausted` | Thư tồn lâu hoặc hết 8 lượt thử. Kiểm tra SMTP và hạn mức gửi |
| Thư hủy chuyến | `notification.queue.failed` | Lớn hơn 0 thì cần đối soát thủ công như dưới đây |
| Tác vụ nền | `background.worker.success.age`, `background.worker.failures` | Lọc theo `worker=mail_delivery` hoặc `worker=hold_expiry` |
| Giữ chỗ quá hạn | `booking.hold.expiry.lag` | Ghế quá hạn chưa được thu hồi trên 60 giây |

- **Cảnh báo trong log** - `NOTIFICATION_CODE_DELAYED` khi OTP chờ từ 60 giây, `HOLD_EXPIRY_DELAYED` khi ghế quá hạn trên 60 giây, `WORKER_STALLED` khi worker không có lượt thành công trong 180 giây, `TRIP_NOTICE_DELIVERY_FAILED` khi thư hủy chuyến cần đối soát.
- **Bộ nhớ đệm** - Nếu cần tắt bước làm nóng danh mục khi khởi động, đặt `CATALOGUE_WARMUP_ENABLED=false`.
- **Gửi email** - `EMAIL_OUTBOX_CONCURRENCY` giới hạn số tác vụ gửi đồng thời trên mỗi instance. `EMAIL_OUTBOX_BATCH_SIZE` quy định kích thước lô.
- **Nhiều instance** - `notification.queue.pending`, `notification.queue.oldest`, `notification.queue.failed` và `booking.hold.expiry.lag` đọc từ PostgreSQL dùng chung, nên lấy `max` thay vì cộng. Hạn mức SMTP phải tính tổng lưu lượng của mọi instance dùng chung tài khoản.

#### Đối soát thư hủy chuyến

1. Tìm `jobId` và `deliveryId` trong log `TRIP_NOTICE_DELIVERY_FAILED`, rồi đối chiếu với nhà cung cấp SMTP.
2. Chỉ khi xác nhận nhà cung cấp chưa nhận thư, dùng tài khoản sở hữu hàm để chạy `SELECT * FROM public.retry_trip_notice(<jobId>);` và [gửi bù](adr/ADR-005-use-transactional-email-outbox.md).

## 7.6. Quản trị hệ thống (System Administration)

### Cấp và thu hồi quyền ADMIN

Chạy [deploy/admin-account.sql](../deploy/admin-account.sql) bằng `psql` với role chủ sở hữu bảng `users`. Xác minh cơ sở dữ liệu đích, rồi thay `action`, `account_email` và `change_ref` theo yêu cầu đã duyệt. Ví dụ dùng dịch vụ PostgreSQL `busbooking-prod`.

```powershell
psql -X "service=busbooking-prod" --set=action=grant --set=account_email=operator@example.com --set=change_ref=OPS-123 --file=deploy/admin-account.sql
```

| `action` | Điều kiện | Kết quả |
|---|---|---|
| `grant` | USER đang `ACTIVE`, đã xác minh email | Cấp quyền ADMIN, in mã thiết lập 2FA |
| `revoke` | ADMIN | Chuyển về USER |
| `recover` | ADMIN đang `ACTIVE`, đã xác minh email | Giữ quyền ADMIN, gỡ 2FA hiện có (nếu có) và in mã thiết lập mới |

- **Tác động chung** - Cả ba thao tác đều thu hồi phiên, xóa cấu hình TOTP cũ, gỡ khóa TOTP và ghi nhật ký kiểm toán trong cùng giao dịch.
- **Mã thiết lập** - `grant` và `recover` in `totp_setup_code` một lần, hạn 24 giờ. Gửi mã cho đúng chủ tài khoản qua kênh khác email đăng nhập, ví dụ trực tiếp hoặc điện thoại. Không ghi mã vào ticket hay log. Nếu mã hết hạn trước khi bật 2FA, chạy `recover`.
- **Đổi vai trò ngoài script** - Trigger ghi sự kiện `admin.role_changed` với `metadata.source = direct_sql`. Xem [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md).

### Xác thực hai yếu tố (2FA)

| Tình huống | Thao tác |
|---|---|
| Thiết lập lần đầu | Mở **Quản trị → Tài khoản & bảo mật**, nhập mật khẩu và mã thiết lập, thêm khóa vào ứng dụng xác thực. Xác nhận mã TOTP rồi đăng nhập lại bằng mã mới. |
| Thay thiết bị | Chọn **Thay thiết bị xác thực**, nhập mật khẩu và mã chưa dùng từ thiết bị cũ. Thiết bị cũ còn hiệu lực đến khi xác nhận mã trên thiết bị mới. |
| Mất thiết bị | Xác minh chủ tài khoản qua kênh đã biết rồi chạy `recover` với mã yêu cầu mới. Nếu nghi lộ mật khẩu, yêu cầu đổi mật khẩu trước. |
| TOTP bị khóa | Sai mã 5 lần liên tiếp thì khóa 1 giờ (`auth.totp_locked`). Mật khẩu đã được nhập đúng trong cả 5 lần, nên coi như đã lộ. Liên hệ chủ tài khoản qua kênh đã biết và yêu cầu đổi mật khẩu sau khi hết khóa. Nếu cần mở khóa sớm, chạy `recover`. |

### Tra cứu nhật ký kiểm toán

1. Mở **Quản trị → Nhật ký kiểm toán** (`/admin.html#audit-logs`).
2. Chọn **Từ lúc** và **Đến trước** theo giờ Việt Nam, hành động hoặc kết quả.
3. Dùng **Bộ lọc nâng cao** để tìm theo người thực hiện, đối tượng hoặc mã yêu cầu. Chọn **Áp dụng**.
4. Với HTTP, đối chiếu `requestId` với `X-Request-Id` theo [hợp đồng API nhật ký](05-api-design.md#nhật-ký-kiểm-toán).

Sự kiện do script quản trị ghi có `actor_id` và `request_id` là `NULL`, nên đối chiếu bằng `subject_id` và `change_ref`. Tài khoản tra cứu cần `USAGE` trên schema `audit` và `SELECT` trên `audit.audit_log`.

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

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 08 · Kiểm chứng và đánh giá](08-verification-and-validation.md)
