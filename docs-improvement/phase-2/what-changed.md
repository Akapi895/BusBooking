# Current V30 — ADMIN / USER và Admin Frontend

Ngày cập nhật: 11/12/2026. Runtime chỉ còn ADMIN và USER; V30 chuyển legacy accounts và thu hồi session tương ứng. Role-granting API đã gỡ, provisioning ADMIN là operator opt-in. Hai UI dùng shared auth/API client, một Nginx. Specification hiện có 42 business operations và 13 application tables.

Kết quả kiểm thử và giới hạn hiện tại: [admin-console-verification.md](admin-console-verification.md). Hướng dẫn local/provisioning: [06-running-guide.md](../06-running-guide.md).

**Phần bên dưới được giữ nguyên như báo cáo lịch sử trước V30.** Các role names, counts, compliance labels và benchmark results trong phần đó chỉ áp dụng snapshot cũ; không phải claims runtime/certification hoặc kết quả đo mới. Không dùng benchmark cũ để khẳng định current performance. Current refresh expiry là sliding, TOTP optional và tokens còn ở sessionStorage; provisioning không có HTTP role grant.

---

# Changelog

Baseline: [`BuiHuy16/Bus-booking-system@fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system) · Branch: `dev` · Schema: Flyway `V1`–`V16` (9 bảng) → `V1`–`V29` (13 bảng) · Format: [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/)

Tài liệu upstream tại `fd6b5f3` giữ nguyên ở [`docs-upstream/`](../../docs-upstream/). Tài liệu hệ thống `01`–`06` tại [`docs-improvement/`](../) đã được cập nhật theo mã nguồn hiện tại.

| Hạng mục | Upstream (`fd6b5f3`) | Hiện tại (`dev`) |
|---|---|---|
| Commit (không tính merge) | Mốc gốc | +120 commit |
| Flyway migration / số bảng | `V1`–`V16` (9 bảng) | `V1`–`V29` (13 bảng) |
| Automated tests | 37 `*Test` | 46 `*Test` (332 JUnit) + 3 `*IT`, 29 frontend (`app.test.cjs`), 35 load-harness (`load-tests/tests/`) |
| Deployment & Observability | Compose cơ bản | Compose scale (Nginx + Redis), TLS/ACME, Prometheus/Grafana/Loki/Promtail, `render.yaml`, CI |

## Added

- Seat hold 2 bước (`HELD` → `CONFIRMED` hoặc `EXPIRED` sau 10 phút) qua `POST /api/bookings/{bookingId}/confirm` và scheduler `BookingService.expireHolds` (`V26`).
- `Idempotency-Key` cho `POST /api/bookings` lưu 24 giờ trong `booking_idempotency` (`V17`).
- Quy trình hoàn tiền khi hủy chuyến: chuyển vé `CONFIRMED` sang `REFUND_PENDING`, gửi thông báo bất đồng bộ qua `TripCancellationNoticeWorker` (`FOR UPDATE SKIP LOCKED`), admin xác nhận `REFUNDED` tại `POST /api/admin/bookings/{id}/refund` (`V25`).
- Transactional outbox `verification_outbox` (payload mã hóa AES-256-GCM) và `VerificationOutboxWorker` giúp đăng ký không lỗi khi SMTP gián đoạn (`V19`).
- Đổi mật khẩu (`PUT /api/users/me/password`) và đặt lại mật khẩu bằng OTP 6 số (`V24`, `PasswordResetService`).
- Giới hạn tối đa 10 ghế hoạt động (`HELD` + `CONFIRMED`) mỗi user trên một chuyến (`booking.max-seats-per-user-per-trip`).
- Partial index cho tìm kiếm chuyến còn ghế (`V20`), index vòng đời chuyến/booking (`V22`) và load shedding qua `BookingAdmission` (trả `503` + `Retry-After` khi chạm ngưỡng đồng thời).
- Static frontend (`frontend/`, không cần build step) hỗ trợ tìm chuyến, seat hold đồng bộ countdown theo header `Date`, lịch sử vé, auth + TOTP 2FA, cập nhật profile, đổi mật khẩu và WCAG 2.1 AA accessibility.
- Observability stack (`--profile metrics` trong `compose.yaml`: Prometheus, Grafana dashboard `BusBooking`, `postgres-exporter`, Loki, Promtail; cấu hình tại `deploy/observability/`).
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

## Security

Chi tiết đối chiếu tiêu chuẩn xem ở [standards-compliance.md](standards-compliance.md).

- Thu hồi JWT tức thì qua `users.token_version` (claim `ver`) khi logout, đổi hoặc đặt lại mật khẩu (`V23`).
- Refresh token opaque 7 ngày (`refresh_tokens`, `V28`, `POST /api/auth/refresh`) với single-use rotation và thu hồi toàn bộ phiên nếu phát hiện reuse.
- TOTP 2FA theo RFC 6238 (6 chữ số, bước 30 giây, secret mã hóa AES-256-GCM, chống replay qua `totp_last_step`) cho `ADMIN`/`SUPER_ADMIN` tại `/api/auth/2fa/{setup,enable,disable}` (`V29`, `TotpService`, `Rfc6238TotpProvider`).
- Shared rate limiting qua Redis khi chạy nhiều backend (`AUTH_RATE_LIMIT_BACKEND=redis`), chỉ tin `X-Forwarded-For` từ trusted proxy.
- Throttling theo tài khoản cho login/đổi mật khẩu và blocklist mật khẩu phổ biến (`AuthInputPolicy`).
- Security headers (`CSP`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, HSTS `includeSubDomains`), Nginx `client_max_body_size 1m` và bind loopback (`127.0.0.1`) cho PostgreSQL, backend, Mailpit, Actuator, Loki.
- Audit log bảo mật (`security.audit`, `RoleChangeAudit`) xoay vòng 90 ngày (`logback-spring.xml`) và thu thập về Loki qua Promtail (retention 30 ngày).

## Fixed

- Chặn trùng lịch hai chuyến chưa hủy trên cùng xe ở cả tầng service và DB bằng PostgreSQL GiST exclusion constraint (`V18`).
- Khắc phục lệch 7 giờ giữa Hibernate UTC và SQL giờ Việt Nam làm lỗi đặt chuyến khởi hành trong 7 giờ tới (`V27`).
- Chặn đặt/hủy vé cho chuyến đã khởi hành và đảm bảo hủy lặp lại cùng booking chỉ hoàn ghế 1 lần (`BookingService`).
- Mở rộng `bookings.total_amount` lên `NUMERIC(22,2)` tránh overflow (`V21`).

## Upgrade Notes (`V16` → `V29`)

1. **Database:** trước khi chạy `V18`, kiểm tra không có chuyến chưa hủy trùng giờ trên cùng xe và cấp quyền tạo extension `btree_gist` (truy vấn kiểm tra ở [`02-database-design.md`](../02-database-design.md#26-migration-phase-2)). `V27` cộng 7 giờ vào các cột `TIMESTAMP` cũ để chuẩn hóa về `Asia/Ho_Chi_Minh`.
2. **Environment:** bắt buộc cấu hình `OTP_OUTBOX_SECRET` (Base64 giải mã đúng 32 byte, dùng chung giữa các instance chia sẻ DB). Khi scale nhiều backend, đặt `AUTH_RATE_LIMIT_BACKEND=redis` và cấu hình `SPRING_DATA_REDIS_*`.
3. **Breaking API changes:**
   - `POST /api/auth/register` trả `202 Accepted` + `MessageResponse` (thay vì `201 Created` + `UserResponse`).
   - `POST /api/bookings` tạo booking trạng thái `HELD` kèm `holdExpiresAt`; client cần gọi `POST /api/bookings/{bookingId}/confirm` trước khi hết hạn.
   - `POST /api/auth/login` trả thêm `refreshToken` (nhận tùy chọn `totpCode` 6 số với admin đã bật 2FA; trả `403 EMAIL_NOT_VERIFIED` / `403 TOTP_REQUIRED` sau khi khớp mật khẩu nếu cần kích hoạt hoặc bước 2FA); làm mới phiên qua `POST /api/auth/refresh`.
   - `GET /api/trips` và `GET /api/users/me/bookings` trả dữ liệu phân trang (mặc định `page=0`, `size=20`).
