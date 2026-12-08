# Changelog — Những thay đổi so với Upstream

| Upstream Baseline | Phạm vi | Schema Evolution | Chuẩn trình bày |
|---|---|---|---|
| [BuiHuy16/Bus-booking-system@`fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system) | Nhánh `dev` (Phase 2 & Security Hardening) | Flyway `V1`–`V16` → `V1`–`V29` (`9` → `13` bảng) | [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/) · [Conventional Commits](https://www.conventionalcommits.org/) |

Tài liệu gốc tại mốc `fd6b5f3` được giữ nguyên ở [`docs-upstream/`](../../docs-upstream/). Các tài liệu `01`–`06` trong [`docs-improvement/`](../) đã được cập nhật theo mã nguồn hiện tại.

## Tổng quan quy mô thay đổi

| Hạng mục | Upstream (`fd6b5f3`) | Hiện tại (`dev`) |
|---|---|---|
| Commit không tính merge | Mốc gốc | +120 commit |
| Flyway migration / số bảng | `V1`–`V16` (9 bảng) | `V1`–`V29` (13 bảng) |
| Kiểm thử Java | 37 lớp `*Test` | 46 lớp `*Test` (332 JUnit mặc định) + 3 `*IT` smoke test |
| Kiểm thử Frontend & Load-test | Chưa có | 24 test frontend (`frontend/app.test.cjs`), 35 unit test harness (`load-tests/tests/`) |
| Triển khai & Quan sát | Compose cơ bản | Compose scale (Nginx + Redis), TLS/ACME, Prometheus/Grafana/Loki/Promtail, `render.yaml`, CI |

## Added

### Nghiệp vụ & độ tin cậy
- Giữ ghế tạm trước khi xác nhận (`HELD` → `CONFIRMED` hoặc tự `EXPIRED` trả ghế sau 10 phút) qua `POST /api/bookings/{bookingId}/confirm` và job nền `BookingService.expireHolds` (`V26`).
- Chống đặt vé trùng khi client retry bằng header `Idempotency-Key` lưu 24 giờ trong `booking_idempotency` (`V17`).
- Quy trình hủy chuyến tự động: chuyển vé `CONFIRMED` sang `REFUND_PENDING`, gửi email thông báo qua `TripCancellationNoticeWorker` (`SKIP LOCKED`), admin đánh dấu `REFUNDED` qua `POST /api/admin/bookings/{id}/refund` (`V25`).
- Hàng đợi gửi OTP bất đồng bộ `verification_outbox` mã hóa AES-256-GCM và `VerificationOutboxWorker` giúp đăng ký không lỗi khi SMTP gián đoạn (`V19`).
- Luồng đổi mật khẩu (`PUT /api/users/me/password`) và quên/đặt lại mật khẩu qua mã 6 số gửi email (`V24`, `PasswordResetService`).
- Giới hạn tối đa 10 ghế hoạt động (`HELD` + `CONFIRMED`) mỗi tài khoản trên một chuyến (`booking.max-seats-per-user-per-trip` trong `BookingService`).

### Bảo mật & xác thực
- Cơ chế thu hồi toàn bộ JWT đã cấp qua `users.token_version` (claim `ver`) khi đăng xuất, đổi hoặc đặt lại mật khẩu (`V23`).
- Access token ngắn hạn (15 phút) kết hợp refresh token opaque 7 ngày (`refresh_tokens`, `V28`, `POST /api/auth/refresh`) có rotation một lần và tự thu hồi toàn bộ phiên nếu phát hiện dùng lại token cũ.
- Xác thực hai yếu tố TOTP (RFC 6238, chu kỳ 30 giây, mã hóa secret AES-256-GCM, chống replay theo `totp_last_step`) cho `ADMIN`/`SUPER_ADMIN` qua `/api/auth/2fa/{setup,enable,disable}` (`V29`, `TotpService`, `Rfc6238TotpProvider`).
- Ghi log bảo mật `security.audit` và `RoleChangeAudit` ra file xoay vòng 90 ngày (`logback-spring.xml`) và thu thập tập trung về Loki + Promtail (retention 30 ngày).

### Giao diện, vận hành & kiểm thử
- Giao diện web tĩnh (`frontend/`, không cần bước build) hỗ trợ tìm chuyến, giữ ghế có đếm ngược đồng bộ header `Date`, lịch sử vé, xác thực kèm 2FA, cập nhật hồ sơ/đổi mật khẩu và ngữ nghĩa tiếp cận WCAG 2.1 AA.
- Cụm quan sát `--profile metrics` trong `compose.yaml` (Prometheus, Grafana dashboard "BusBooking", `postgres-exporter`, Loki, Promtail; cấu hình tại `deploy/observability/`).
- Overlay triển khai trong `deploy/`: chạy nhiều backend sau Nginx với Redis rate limit dùng chung (`deploy/compose.scale.yaml`), HTTPS + TLS 1.2/1.3 AEAD + ACME renewal (`deploy/compose.tls.yaml`, `deploy/nginx/`), cấu hình cloud `render.yaml` và Actuator tách cổng loopback `:8081`.
- Pipeline CI [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) (PostgreSQL 16, Redis 7, JUnit, `node --test`, `unittest`, Docker build, kiểm tra Compose) và bộ kiểm thử tải Phase 2 tại [`load-tests/`](../../load-tests/README.md).
- Bộ 5 biểu đồ hệ thống (Mermaid, PlantUML, DBML) tại [`diagrams/`](diagrams/).

## Changed

- Đăng ký tài khoản (`POST /api/auth/register`) trả `202 Accepted` với thông điệp đồng nhất thay vì `201`/`409` để chống dò email (gửi email thông báo cho chủ tài khoản nếu email đã tồn tại).
- Thời hạn mặc định của access token giảm từ 24 giờ xuống 15 phút (`900s`), đi kèm refresh token 7 ngày (`V28`).
- Danh sách công khai và lịch sử đặt vé áp dụng phân trang mặc định 20 bản ghi, tối đa 100 bản ghi/trang (`PageQuery`).
- Chuẩn hóa lưu và hiển thị toàn bộ mốc thời gian địa phương theo giờ Việt Nam `Asia/Ho_Chi_Minh` (`V27`, `TravelTime`).
- Nâng cấp băm mật khẩu sang SHA-256 pre-hash + BCrypt (`$sha256-bcrypt$`) hỗ trợ tới 128 ký tự Unicode (giữ tương thích ngược với hash BCrypt cũ).
- Tách tài liệu gốc sang `docs-upstream/`, cập nhật tài liệu hiện hành vào `docs-improvement/` và gom hồ sơ Phase 2 vào `docs-improvement/phase-2/`.
- Tách dữ liệu mẫu thành danh mục/chuyến dùng chung (`db/catalogue/R__demo_catalogue.sql`) và tài khoản/vé demo chỉ cho profile `dev` (`db/seed/R__dev_seed_data.sql`).

## Performance

Chi tiết số liệu đo trước/sau (`919bcef` → `e43c7c5`), `EXPLAIN (ANALYZE, BUFFERS)` V22 và soak 1 vs 3 backend xem ở [results.md](results.md).

- Bổ sung partial index cho truy vấn tìm chuyến còn ghế (`V20`) và index vòng đời chuyến/booking (`V22`).
- Gộp bước trừ ghế và đọc đơn giá/giờ đi thành một câu `UPDATE ... RETURNING` (`TripRepositoryAdapter.reserveSeats`), giảm round-trip và thời gian giữ khóa.
- Bổ sung `BookingAdmission` giới hạn số yêu cầu đặt vé đồng thời theo chuyến và tổng trên từng instance, trả `503` + `Retry-After` thay vì làm cạn Hikari pool.
- Nạp thông tin xác thực mỗi request bằng projection gọn (`findActiveVerifiedPrincipal`) thay vì load toàn bộ entity `User`.

## Security

Đối chiếu chi tiết theo ISO/IEC 25010, OWASP API Top 10 (2023), OWASP ASVS v4.0.3, NIST SP 800-63B và RFC 7519/8725/6238/9110 xem ở [standards-compliance.md](standards-compliance.md).

- Chuyển rate limit xác thực sang Redis dùng chung khi scale nhiều backend (`AUTH_RATE_LIMIT_BACKEND=redis`) và chỉ tin `X-Forwarded-For` từ proxy nội bộ.
- Thêm giới hạn số lần thử theo từng tài khoản cho đăng nhập và đổi mật khẩu; chặn danh sách mật khẩu phổ biến (`AuthInputPolicy`).
- Bổ sung đầy đủ security headers (`CSP`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, HSTS `includeSubDomains`), giới hạn kích thước body Nginx (`1m`), và lắng nghe loopback cho PostgreSQL, backend, Mailpit, Actuator, Loki.

## Fixed

- Chặn xếp trùng lịch hai chuyến chưa hủy trên cùng một xe ở cả tầng service và database bằng PostgreSQL GiST exclusion constraint (`V18`).
- Sửa lỗi lệch 7 giờ giữa Hibernate UTC và SQL giờ Việt Nam khiến không đặt được chuyến khởi hành trong 7 giờ tới (`V27`).
- Chặn đặt vé và hủy vé cho chuyến đã khởi hành; đảm bảo hủy lặp lại cùng một booking chỉ hoàn ghế một lần (`BookingService`).
- Mở rộng `bookings.total_amount` lên `NUMERIC(22,2)` để tránh tràn số khi tổng tiền lớn (`V21`).

## Breaking Changes & Lưu ý nâng cấp (`V16` → `V29`)

1. **Migration cơ sở dữ liệu:**
   - Trước khi chạy `V18`, kiểm tra không có hai chuyến chưa hủy nào trùng giờ trên cùng xe và đảm bảo quyền tạo extension `btree_gist` (xem câu truy vấn kiểm tra ở [`02-database-design.md`](../02-database-design.md#26-migration-phase-2)).
   - `V27` cộng 7 giờ cho các cột `TIMESTAMP` cũ để chuyển từ UTC sang giờ Việt Nam (`Asia/Ho_Chi_Minh`).
2. **Biến môi trường:**
   - Bắt buộc cấu hình thêm `OTP_OUTBOX_SECRET` (Base64 giải mã đúng 32 byte, dùng chung giữa các instance chia sẻ DB).
   - Khi chạy nhiều backend, đặt `AUTH_RATE_LIMIT_BACKEND=redis` và cấu hình `SPRING_DATA_REDIS_*`.
3. **Thay đổi hợp đồng API cho client:**
   - `POST /api/auth/register` trả `202 Accepted` kèm `MessageResponse` (thay vì `201 Created` + `UserResponse`).
   - `POST /api/bookings` tạo booking ở trạng thái `HELD` kèm `holdExpiresAt`; client cần gọi `POST /api/bookings/{bookingId}/confirm` trước hạn giữ chỗ.
   - `POST /api/auth/login` trả thêm `refreshToken` (và nhận tùy chọn `totpCode` 6 số với tài khoản quản trị đã bật 2FA); gia hạn phiên qua `POST /api/auth/refresh`.
   - `GET /api/trips` và `GET /api/users/me/bookings` trả kết quả phân trang (mặc định `page=0`, `size=20`).

## Bản đồ tài liệu

| Tài liệu | Nội dung |
|---|---|
| [01](../01-overview-and-requirements.md) – [06](../06-running-guide.md) | Tổng quan, database, kiến trúc, API, mã nguồn, cách chạy và deploy theo code hiện tại |
| [results.md](results.md), [standards-compliance.md](standards-compliance.md) | Kết quả kiểm chứng/benchmark Phase 2 và ma trận đối chiếu tiêu chuẩn |
| [diagrams/](diagrams/) | 5 biểu đồ hệ thống: Use Case, System Architecture, ERD (kèm DBML), Sequence và Deployment |
| [openapi.json](../openapi.json) | Đặc tả OpenAPI 3 xuất từ `/v3/api-docs` |
