# Changelog

Baseline: [`BuiHuy16/Bus-booking-system@fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system) · Branch: `dev` · Schema: Flyway `V1`–`V16` (9 bảng) → `V1`–`V34` (15 bảng + DB audit riêng) · Format: [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/)

Tài liệu upstream tại `fd6b5f3` giữ nguyên ở [`docs-upstream/`](../../docs-upstream/). Tài liệu hệ thống `01`–`06` tại [`docs-improvement/`](../) đã được cập nhật theo mã nguồn hiện tại.

| Hạng mục | Upstream (`fd6b5f3`) | Hiện tại (`dev`) |
|---|---|---|
| Commit (không tính merge) | Mốc gốc | +148 commit |
| Kiến trúc | Phân lớp (`api`/`business`/`data`/`domain`) | Modular monolith 8 module, ranh giới kiểm tra bằng Spring Modulith + ArchUnit |
| Flyway migration / số bảng | `V1`–`V16` (9 bảng) | `V1`–`V34` (15 bảng) + DB audit `V1` (`audit_log`) |
| Automated tests | 37 `*Test` | 393 JUnit + 2 `*SmokeIT`, 33 frontend (`app.test.cjs`), 35 load-harness (`load-tests/tests/`) |
| Deployment & Observability | Compose cơ bản | Compose scale (Nginx + Redis), TLS/ACME, metrics kiểm tải Prometheus + postgres-exporter, Grafana tùy chọn, `render.yaml`, CI |

## Added

- **Modular monolith:** 8 module (`core`, `catalogue`, `discovery`, `identity`, `notification`, `audit`, `workflows`, `platform`), mỗi module công bố hợp đồng trong `api/` và giấu hiện thực trong `internal/`. Ranh giới được `ModularityTests`, `ArchitectureRulesTest`, `GateRejectsViolationsTest` kiểm tra trong CI; bề mặt HTTP và hợp đồng lỗi được cố định bằng `ApiSurfaceTest`, `ErrorContractTest`. Xem [ADR-001](adr/ADR-001-modular-monolith.md) và [`03-system-architecture.md`](../03-system-architecture.md).
- **Nhật ký kiểm toán** (`V34`, DB audit riêng): sự kiện được ghi cùng transaction với thay đổi rồi chuyển sang `audit_log` chỉ ghi thêm; có metric và cảnh báo khi sink lỗi ([ADR-006](adr/ADR-006-audit-separate-database.md)).
- **Hàng đợi email chung** `notification_jobs` (`V33`) cho OTP, đặt lại mật khẩu, cảnh báo đăng ký trùng và thông báo hủy chuyến ([ADR-005](adr/ADR-005-notification-jobs.md)).
- **Sức chứa theo chuyến** `trips.seat_capacity` (`V32`) và ràng buộc `available_seats <= seat_capacity` ([ADR-004](adr/ADR-004-trip-seat-capacity.md)).
- **Bản sao danh mục trong bộ nhớ** cho tìm chuyến (`catalogue.snapshot-ttl`, mặc định 30 s) ([ADR-008](adr/ADR-008-catalogue-snapshot.md)).
- Seat hold 2 bước (`HELD` → `CONFIRMED` hoặc `EXPIRED` sau 10 phút) qua `POST /api/bookings/{bookingId}/confirm` và scheduler `BookingService.expireHolds` (`V26`).
- `Idempotency-Key` cho `POST /api/bookings` lưu 24 giờ trong `booking_idempotency` (`V17`).
- Quy trình hoàn tiền khi hủy chuyến: chuyển vé `CONFIRMED` sang `REFUND_PENDING`, gửi thông báo bất đồng bộ (nay qua job `TRIP_CANCELLED` của `notification_jobs`), admin xác nhận `REFUNDED` tại `POST /api/admin/bookings/{id}/refund` (`V25`).
- Transactional outbox cho email OTP (`V19`, payload mã hóa AES-256-GCM) giúp đăng ký không lỗi khi SMTP gián đoạn; từ `V33` được thay bằng `notification_jobs`.
- Đổi mật khẩu (`PUT /api/users/me/password`) và đặt lại mật khẩu bằng OTP 6 số (`V24`, `PasswordResetService`).
- Giới hạn tối đa 10 ghế hoạt động (`HELD` + `CONFIRMED`) mỗi user trên một chuyến (`booking.max-seats-per-user-per-trip`).
- Partial index cho tìm kiếm chuyến còn ghế (`V20`), index vòng đời chuyến/booking (`V22`) và load shedding qua `BookingAdmission` (trả `503` + `Retry-After` khi chạm ngưỡng đồng thời).
- Static frontend (`frontend/`, không cần build step) hỗ trợ tìm chuyến, seat hold đồng bộ countdown theo header `Date`, lịch sử vé, auth + TOTP 2FA, cập nhật profile, đổi mật khẩu và WCAG 2.1 AA accessibility.
- Monitoring tùy chọn: `--profile metrics` bật Prometheus + `postgres-exporter` cho kiểm tải; `--profile dashboard` thêm Grafana dashboard `BusBooking`. Mặc định giữ health check, console và audit log. Cách bật/tắt tại [`deploy/observability/README.md`](../../deploy/observability/README.md).
- Deployment overlays: scale nhiều backend với Nginx + Redis (`deploy/compose.scale.yaml`), TLS 1.2/1.3 AEAD + Certbot ACME (`deploy/compose.tls.yaml`, `deploy/nginx/`), `render.yaml` và Spring Boot Actuator tách port loopback `:8081`.
- CI pipeline [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml), load-test suite [`load-tests/`](../../load-tests/README.md) và 5 sơ đồ hệ thống (Mermaid, PlantUML, DBML) tại [`diagrams/`](diagrams/).

## Changed

- `POST /api/auth/register` trả `202 Accepted` với message đồng nhất thay vì `201`/`409` để chống user enumeration (gửi email cảnh báo nếu email đã đăng ký).
- Access token TTL giảm từ 24 giờ xuống 15 phút (`900s`), đi kèm refresh token 7 ngày (`V28`).
- Danh sách chuyến công khai và lịch sử booking phân trang mặc định 20 bản ghi, tối đa 100 (`PageQuery`).
- Tối ưu giữ ghế bằng 1 câu `UPDATE ... RETURNING` (`TripRepositoryAdapter.reserveSeats`) và nạp principal xác thực bằng projection gọn (`findActiveVerifiedPrincipal`). Xem benchmark ở [verification-report.md](verification-report.md).
- Chuẩn hóa toàn bộ local timestamp sang múi giờ `Asia/Ho_Chi_Minh` (`V27`, `TravelTime`).
- Băm mật khẩu bằng SHA-256 pre-hash + BCrypt (`$sha256-bcrypt$`), hỗ trợ tối đa 128 Unicode code point và tương thích ngược hash BCrypt cũ.
- Tách seed data thành catalogue dùng chung (`db/catalogue/R__demo_catalogue.sql`) và tài khoản/vé demo chỉ chạy ở profile `dev` (`db/seed/R__dev_seed_data.sql`).
- Tách tài liệu upstream (`docs-upstream/`), tài liệu hiện hành (`docs-improvement/`) và hồ sơ Phase 2 (`docs-improvement/phase-2/`).
- **Đăng nhập và đổi mật khẩu hai giai đoạn:** so BCrypt ngoài transaction, rồi một transaction ngắn khóa tài khoản, đối chiếu lại trạng thái bảo mật, kiểm TOTP, cấp phiên và ghi audit ([ADR-009](adr/ADR-009-two-phase-login.md)).
- Tìm chuyến ghép dữ liệu Core và Catalogue theo lô thay vì JOIN năm bảng ([ADR-002](adr/ADR-002-discovery-read-composition.md)); Catalogue hỏi Core qua SPI `CatalogueUsageGuard`, use case quản trị chuyến chuyển sang `workflows` ([ADR-003](adr/ADR-003-catalogue-usage-guard.md)).
- `POST /api/auth/forgot-password` gửi mã bất đồng bộ qua hàng đợi thay vì gửi SMTP trong request. Mã OTP mới có hiệu lực ngay và làm mã cũ hết hiệu lực.
- Exception tự mang status và mã lỗi (`platform.api.ApiException`); `GlobalExceptionHandler` không còn liệt kê từng loại.

## Removed

- Vai trò `SUPER_ADMIN`, cơ chế bootstrap `SUPER_ADMIN` và `PUT /api/admin/users/{userId}/role` (`V31`). Tài khoản `SUPER_ADMIN` cũ chuyển thành `ADMIN`, phiên cũ bị thu hồi; `ADMIN` được cấp ngoài hệ thống ([ADR-007](adr/ADR-007-super-admin-demotion.md)).

## Security

Chi tiết đối chiếu tiêu chuẩn xem ở [standards-compliance.md](standards-compliance.md).

- Thu hồi JWT tức thì qua `users.token_version` (claim `ver`) khi logout, đổi hoặc đặt lại mật khẩu (`V23`).
- Refresh token hết hạn sau 7 ngày kể từ lúc đăng nhập theo cấu hình mặc định. Mỗi lần làm mới giữ nguyên hạn đó. Việc đổi token và lưu token mới nằm trong một giao dịch. Hệ thống thu hồi phiên khi phát hiện dùng lại token còn hạn thuộc phiên bản tài khoản hiện tại, và dọn token hết hạn định kỳ theo lô. Token đã cấp trước bản sửa giữ nguyên hạn đã lưu trong DB. Nếu giao dịch đã commit nhưng client mất phản hồi, dùng lại token cũ sẽ kích hoạt cơ chế thu hồi và yêu cầu đăng nhập lại.
- TOTP 2FA theo RFC 6238 (6 chữ số, bước 30 giây, secret mã hóa AES-256-GCM, chống replay qua `totp_last_step`) cho `ADMIN` tại `/api/auth/2fa/{setup,enable,disable}` (`V29`–`V30`, `TotpService`, `Rfc6238TotpProvider`). Lần thiết lập đầu có thể bỏ body. Khi thay thiết bị, gửi `currentPassword` và `code` của thiết bị hiện tại. Thiết bị cũ vẫn hoạt động cho đến khi xác minh mã của thiết bị mới trong 10 phút. Migration V30 giữ 2FA đã bật. Phiên thiết lập dang dở từ V29 cần bắt đầu lại.
- Shared rate limiting qua Redis khi chạy nhiều backend (`AUTH_RATE_LIMIT_BACKEND=redis`), chỉ tin `X-Forwarded-For` từ trusted proxy.
- Throttling theo tài khoản cho login/đổi mật khẩu và blocklist mật khẩu phổ biến (`AuthInputPolicy`).
- Security headers (`CSP`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, HSTS `includeSubDomains`), Nginx `client_max_body_size 1m` và bind loopback (`127.0.0.1`) cho PostgreSQL, backend, Mailpit, Actuator và các cổng monitoring tùy chọn.
- Nhật ký kiểm toán chính thức nằm trong DB audit chỉ ghi thêm (xem Added). Log file `security.audit` xoay vòng 90 ngày (`logback-spring.xml`) trong volume `audit_logs` chỉ còn là log vận hành phụ. Loki/Promtail đã bỏ khỏi stack local; không xóa dữ liệu volume cũ.

## Fixed

- Chặn trùng lịch hai chuyến chưa hủy trên cùng xe ở cả tầng service và DB bằng PostgreSQL GiST exclusion constraint (`V18`).
- Khắc phục lệch 7 giờ giữa Hibernate UTC và SQL giờ Việt Nam làm lỗi đặt chuyến khởi hành trong 7 giờ tới (`V27`).
- Chặn đặt/hủy vé cho chuyến đã khởi hành và đảm bảo hủy lặp lại cùng booking chỉ hoàn ghế 1 lần (`BookingService`).
- Mở rộng `bookings.total_amount` lên `NUMERIC(22,2)` tránh overflow (`V21`).
- Đăng nhập không còn giữ connection DB trong lúc BCrypt chạy, nên bão đăng nhập không còn làm cạn pool và gây lỗi cho request đọc ([verification-report.md §6.3](verification-report.md#63-đọc-trong-lúc-bão-đăng-nhập)).
- Đổi mật khẩu song song với cùng mật khẩu cũ chỉ thành công một lần; một mã TOTP chỉ dùng được cho một lần đăng nhập kể cả khi gửi đồng thời.

## Upgrade Notes (`V16` → `V34`)

1. **Database:** trước khi chạy `V18`, kiểm tra không có chuyến chưa hủy trùng giờ trên cùng xe và cấp quyền tạo extension `btree_gist` (truy vấn kiểm tra ở [`02-database-design.md`](../02-database-design.md#26-migration-phase-2-v17v34)). `V27` cộng 7 giờ vào các cột `TIMESTAMP` cũ để chuẩn hóa về `Asia/Ho_Chi_Minh`.
2. **Environment:** bắt buộc cấu hình `OTP_OUTBOX_SECRET` (Base64 giải mã đúng 32 byte, dùng chung giữa các instance chia sẻ DB). Khi scale nhiều backend, đặt `AUTH_RATE_LIMIT_BACKEND=redis` và cấu hình `SPRING_DATA_REDIS_*`.
3. **Breaking API changes:**
   - `POST /api/auth/register` trả `202 Accepted` + `MessageResponse` (thay vì `201 Created` + `UserResponse`).
   - `POST /api/bookings` tạo booking trạng thái `HELD` kèm `holdExpiresAt`; client cần gọi `POST /api/bookings/{bookingId}/confirm` trước khi hết hạn.
   - `POST /api/auth/login` trả thêm `refreshExpiresIn` và đặt refresh token trong cookie HttpOnly (nhận tùy chọn `totpCode` 6 số với admin đã bật 2FA; trả `403 EMAIL_NOT_VERIFIED` / `403 TOTP_REQUIRED` sau khi khớp mật khẩu nếu cần kích hoạt hoặc bước 2FA); làm mới phiên qua `POST /api/auth/refresh`.
   - `GET /api/trips` và `GET /api/users/me/bookings` trả dữ liệu phân trang (mặc định `page=0`, `size=20`).
   - `PUT /api/admin/users/{userId}/role` bị xóa (`404`); vai trò `SUPER_ADMIN` không còn tồn tại.
4. **Từ `V30` lên `V34`:**
   - Trước khi lên `V33`, dừng bản cũ và xả hết hàng đợi cũ (`verification_outbox` không còn yêu cầu chưa kết thúc, `bookings.notice_due_at` đều `NULL`): bản mới không đọc chúng nữa.
   - `V31` chuyển tài khoản `SUPER_ADMIN` thành `ADMIN` và thu hồi phiên của họ; người dùng đó phải đăng nhập lại.
   - Ngoài profile `dev`/`test`, cấu hình DB audit: `AUDIT_DB_URL`, `AUDIT_DB_USERNAME`, `AUDIT_DB_PASSWORD` (tài khoản chỉ có `INSERT`/`SELECT`), `AUDIT_DB_MIGRATION_USERNAME`, `AUDIT_DB_MIGRATION_PASSWORD` (chủ schema). Compose có sẵn service `audit-db`; cần đặt `AUDIT_DB_PASSWORD` và `AUDIT_DB_MIGRATION_PASSWORD` trong `.env`.
   - Mọi chỗ chèn thẳng vào `trips` (script dữ liệu, fixture tải) phải có cột `seat_capacity`.

## Admin Console (gộp từ nhánh `vyndm/dev`)

- Giao diện quản trị tĩnh tại `/admin.html` (alias `/admin`); dùng chung `frontend/shared/api.js` với giao diện người dùng: access token trong `sessionStorage`, refresh token trong cookie HttpOnly kèm CSRF.
- `GET /api/auth/2fa` trả trạng thái TOTP; `setup`, `enable`, `disable` giới hạn số lần theo tài khoản.
- Mật khẩu mới phải có ít nhất một chữ hoa A–Z và một ký tự đặc biệt.
- Tìm chuyến, lịch sử đặt vé và danh sách booking quản trị trả header `X-Page`, `X-Page-Size`, `X-Total-Count`, `X-Total-Pages`. Tìm chuyến chạy thêm một câu `COUNT` khi trang đầy; **chưa đo lại SLO đọc sau thay đổi này**.
