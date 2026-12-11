# 6. Running Guide — USER + ADMIN local

## Requirements

Docker Desktop/Engine với Compose support cho `!reset` overlays. Host Java 21/Maven chỉ cần khi chạy backend/tests ngoài container; frontend không có npm build. Không cần hai frontend servers.

## Local stack

1. Copy `.env.docker.example` thành `.env`; giữ `.env` ngoài Git.
2. Chọn DB password riêng. Sinh ba secrets độc lập bằng `openssl rand -base64 32` cho JWT_SECRET, EMAIL_OTP_SECRET, OTP_OUTBOX_SECRET. Outbox secret phải decode đúng 32 bytes.
3. Chạy:

```sh
docker compose up -d --build
```

| Service | URL / port |
|---|---|
| USER/shared login | http://127.0.0.1:5173/ |
| ADMIN | http://127.0.0.1:5173/admin.html hoặc /admin |
| Direct API | http://127.0.0.1:8086/api |
| Swagger dev | http://127.0.0.1:8086/swagger-ui/index.html |
| Management | http://127.0.0.1:8087/actuator/health |
| Mailpit | http://127.0.0.1:8026/ |
| PostgreSQL local | 127.0.0.1:5435 / busbooking_dev_fresh |

Compose mặc định dùng dev profile với USER demo data; đây là môi trường development. Frontend port mặc định bind host interfaces. Không dùng dev configuration/known USER password trên máy công khai. Hai UI dùng cùng Nginx, backend và authenticated session; login ADMIN tự chuyển dashboard, USER vào tìm chuyến.

## Provisioning ADMIN an toàn

Fresh database **không có ADMIN password mặc định**. Operator cần quyền điều khiển cấu hình local, chọn email chưa thuộc account nào và đặt các biến trong `.env`:

```dotenv
BOOTSTRAP_ADMIN_ENABLED=true
BOOTSTRAP_ADMIN_EMAIL=<email quản trị mới>
BOOTSTRAP_ADMIN_PASSWORD=<mật khẩu riêng, 8–128 ký tự, có A-Z và ký tự đặc biệt>
BOOTSTRAP_ADMIN_FULL_NAME=<họ tên>
BOOTSTRAP_ADMIN_PHONE=<số điện thoại Việt Nam hợp lệ>
```

```sh
docker compose up -d --force-recreate backend
```

- Chỉ dev/test profiles được phép bật provisioning; default/prod/mixed profiles bị từ chối.
- Account mới có ADMIN nhưng chưa verified. Đọc OTP tại Mailpit, mở shared login → Xác minh email, nhập email/code rồi đăng nhập.
- Nếu email đã thuộc USER, provisioning dừng; không nâng quyền USER. ADMIN cùng email thì idempotent: không đổi password, status, profile, factor hoặc resend OTP.
- Có thể provision các ADMIN khác nhau qua các lần operator opt-in. Không có HTTP role-granting endpoint.
- Sau provisioning, đặt `BOOTSTRAP_ADMIN_ENABLED=false`, xóa password khỏi cấu hình provisioning nếu không cần, recreate backend. Không cần giữ bootstrap credentials để login account đã tạo.
- Không đưa secrets vào commit, command history hoặc báo cáo. Thay đổi password qua Account & Security yêu cầu đăng nhập lại.

Trên database development cũ, ADMIN accounts tồn tại vẫn được giữ, không reset password. Legacy privileged accounts được V30 chuyển sang ADMIN, giữ ID/quan hệ/TOTP và buộc login lại. Nếu trước đây đã dùng known-password demo ADMIN, operator nên đổi password; migration không tự thay credentials của người dùng.

## Upgrade và code loading

V1–V29 immutable; V30 là forward migration. Backup database trước upgrade local có dữ liệu cần giữ. Không chạy `down -v`, Flyway clean, reset schema hoặc test suite vào database đó.

```sh
docker compose up -d --build backend frontend
docker compose logs --tail=100 backend
```

Backend source được COPY vào image; restart container không nạp source mới. Thay backend cần build và recreate. Frontend được bind mount read-only từ `frontend/`, nhưng thay Nginx configuration cần restart/recreate frontend. Kiểm tra image ID, container start time và Flyway logs; không suy ra đã upgrade chỉ vì Docker vừa restart.

## Admin module usage

Sidebar có Dashboard, Locations, Operators, Routes, Vehicles, Trips, Bookings và Account & Security. Catalogue lists dùng filters thực tế, không giả pagination. Bookings có page totals/filter userId/tripId/status và lookup theo booking ID. Datetime inputs luôn là giờ Việt Nam, kể cả browser ở timezone khác.

Cancel trip có confirmation; confirmed bookings chuyển REFUND_PENDING. Chỉ nhấn ghi nhận REFUNDED sau khi hoàn tiền ngoài hệ thống; API không chuyển tiền. Backend quyết định lịch trùng xe, capacity, booked itinerary và cancellation restrictions.

TOTP setup hiển thị secret/URI một lần trong UI hiện tại; nhập vào authenticator, xác minh code để bật. Status đọc từ backend; reload pending setup không lấy lại secret. Nếu mất pending secret, tạo mới khi chưa bật. Factor đang bật phải được disable bằng password + code trước khi đổi authenticator. Mã đã dùng cần chờ bước mã tiếp theo; mutations bị rate limit. Pending setup chưa có TTL/recovery codes.

## Testing trên database riêng

Không dùng `busbooking_dev_fresh` hoặc database có dữ liệu cần giữ cho tests. `application-test.properties` mặc định trỏ test DB trên 55433; override TEST_DB_URL/USERNAME/PASSWORD nếu khác. Flyway upgrade test cần quyền tạo/xóa database disposable.

```sh
./mvnw -B clean verify
./mvnw -B -Dtest=AuthLiveHttpSmokeIT,AdminLiveHttpSmokeIT,SmtpMailpitSmokeIT test
node --test frontend/app.test.cjs
```

Ví dụ tạo PostgreSQL test mới (chọn TEST_DB_PASSWORD riêng trước; không dùng tên/volume của development DB):

```sh
docker run -d --name busbooking-test-db -p 127.0.0.1:55433:5432 -e POSTGRES_DB=busbooking_test -e POSTGRES_USER=busbooking_test -e POSTGRES_PASSWORD="$TEST_DB_PASSWORD" postgres:16
```

Live smoke cần Mailpit riêng tại SMTP 1025/API 8025. Redis integration cần TEST_REDIS_PORT và Redis tại localhost của test process.

Browser suites dùng optional Playwright, không thêm runtime dependency vào frontend:

```sh
npm install --prefix /tmp/busbooking-browser --no-save playwright@1.65.2
/tmp/busbooking-browser/node_modules/.bin/playwright install chromium
PLAYWRIGHT_MODULE=/tmp/busbooking-browser/node_modules/playwright node --test frontend/browser.test.cjs frontend/admin.browser.test.cjs
```

Có thể đặt CHROME_PATH tới Chrome executable có sẵn. Test Cmd+A trên macOS hoặc Ctrl+A trên host khác theo platform; không coi một host là bằng chứng cho mọi OS.

`frontend/local.e2e.cjs` thực sự ghi records. Chỉ chạy với backend + Nginx + Mailpit trỏ **database disposable**, profile dev/schema-only để tránh fixture contamination; provision ADMIN mới và cung cấp environment riêng:

```sh
# Thiết lập BB_E2E_ADMIN_EMAIL / BB_E2E_ADMIN_PASSWORD bằng secret environment riêng.
BB_E2E_DISPOSABLE=1 BB_E2E_URL=http://127.0.0.1:15173 BB_E2E_MAILPIT_URL=http://127.0.0.1:18025 PLAYWRIGHT_MODULE=/tmp/busbooking-browser/node_modules/playwright node --test frontend/local.e2e.cjs
```

Script chỉ nhận localhost targets và cần explicit opt-in. Records tồn tại trong disposable database đến khi operator cleanup container/database đó. Nó không thực hiện cleanup destructive trên development database.

Python harness: cài `load-tests/requirements-kaggle.txt` vào virtualenv riêng, đặt BB_VALIDATION_DIR tới thư mục tạm rồi `python -B -m unittest discover -s load-tests/tests -v`. Full load acceptance là công việc riêng, không được suy ra PASS từ unit/browser tests.

## Optional topology

Scale: `compose.yaml` + `deploy/compose.scale.yaml`, Redis shared limiter; restart frontend khi đổi replica count do Nginx DNS resolution. Metrics: `--profile metrics`. TLS: `deploy/compose.tls.yaml` với operator-provided certificates. Các overlays giữ nguyên topology; parse validation không chứng minh HA, autoscaling hoặc TLS runtime.

`render.yaml` tiếp tục phục vụ cả hai static entry points, gồm /admin rewrite. Không deploy cloud trong đợt thay đổi này. Domain/CORS/CSP, generated-secret encoding và SMTP phải được xác minh trước deployment riêng.

Kết quả thực tế: [V30 Admin verification](phase-2/admin-console-verification.md); benchmark cũ giữ nguyên trong [verification report](phase-2/verification-report.md).
