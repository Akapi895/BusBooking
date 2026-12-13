# Phase 2 · Những thay đổi so với bản gốc

Backend có 8 module, quy trình giữ ghế và hoàn tiền, cùng nhật ký kiểm toán trong schema `audit`.

[Kiến trúc](#1-kiến-trúc-và-dữ-liệu) · [Đặt vé](#2-tìm-chuyến-và-đặt-vé) · [Tài khoản](#3-tài-khoản-và-quản-trị) · [Triển khai](#4-triển-khai-và-giám-sát) · [Thay đổi API](#5-thay-đổi-api-cần-xử-lý) · [Khởi tạo DB](#6-chuyển-sang-schema-theo-module)

| Hạng mục | [Bản gốc `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) | Kiến trúc hiện tại |
|---|---|---|
| Backend | Phân lớp `api`, `business`, `data`, `domain` | Modular monolith, kiểm tra ranh giới bằng Spring Modulith và ArchUnit |
| Cơ sở dữ liệu | Flyway `V1`–`V16`, 9 bảng | Một DB, hai schema và 14 bảng, Flyway `V1`–`V5` |
| Kiểm thử | 37 lớp `*Test` | JUnit, kiểm thử tích hợp, trình duyệt, bộ công cụ kiểm tải và kiểm tra kiến trúc |
| Vận hành | Docker Compose cơ bản | Nhiều backend qua Nginx và Redis, TLS, giám sát tùy chọn, CI và Render |

Xem [báo cáo kiểm chứng](verification-report.md) để đối chiếu kết quả theo phiên bản. Mốc so sánh mã nguồn `fd6b5f3` khác với mốc đo hiệu năng `919bcef`.

## 1. Kiến trúc và dữ liệu

### Ranh giới giữa các module

Tám module gồm `core`, `catalogue`, `discovery`, `identity`, `notification`, `audit`, `workflows` và `platform`. Mỗi module công bố hợp đồng trong `api/` và giữ phần triển khai trong `internal/`.

| Quyết định | Thay đổi trong mã nguồn |
|---|---|
| [ADR-001 · Ranh giới module](adr/ADR-001-modular-monolith.md) | CI kiểm tra phụ thuộc bằng `ModularityTests`, `ArchitectureRulesTest` và `GateRejectsViolationsTest`. |
| [ADR-002 · Tìm chuyến](adr/ADR-002-discovery-read-composition.md) | `discovery` lấy dữ liệu theo lô từ `core` và `catalogue`, thay cho truy vấn nối 5 bảng. |
| [ADR-003 · Quản trị chuyến](adr/ADR-003-catalogue-usage-guard.md) | `catalogue` kiểm tra dữ liệu đang được sử dụng qua `CatalogueUsageGuard`. `workflows` điều phối nghiệp vụ quản trị chuyến. |
| [ADR-008 · Bản sao danh mục](adr/ADR-008-catalogue-snapshot.md) | Dữ liệu danh mục được lưu trong bộ nhớ khi tìm chuyến. `catalogue.snapshot-ttl` mặc định là 30 giây. |

`platform.api.ApiException` mang mã lỗi và trạng thái HTTP để `GlobalExceptionHandler` xử lý chung. `ApiSurfaceTest` và `ErrorContractTest` kiểm tra hợp đồng HTTP và phản hồi lỗi.

### Tính nhất quán của vé và dữ liệu demo

Script seed tạo tài khoản và chuyến trước khi phát sinh vé, sau đó mới tính thời điểm hoàn tiền. V3 kiểm tra tổng tiền theo đơn giá và số lượng, hạn giữ ghế theo trạng thái `HELD` và thời điểm hoàn tiền sau lúc đặt đối với `REFUNDED`.

### Email và nhật ký kiểm toán

- **Tra cứu.** `ADMIN` đã xác thực 2FA có thể mở [Nhật ký kiểm toán](../06-running-guide.md#tra-cứu-nhật-ký-kiểm-toán) trong Dashboard, lọc theo giờ Việt Nam, hành động, kết quả, người thực hiện, đối tượng và mã yêu cầu. API `GET /api/admin/audit-logs` lọc thời gian trước khi đếm và phân trang.
- **Lưu trữ.** Hàm `audit.prune_expired()` trong V5 dọn tối đa 1.000 sự kiện quá 90 ngày mỗi lượt. Trigger vẫn bảo vệ lịch sử, tài khoản ứng dụng không có quyền xóa trực tiếp.
- **Email.** [`notification_jobs`](adr/ADR-005-notification-jobs.md) tiếp nhận OTP, đặt lại mật khẩu, cảnh báo đăng ký trùng và thông báo hủy chuyến. Payload được mã hóa bằng AES-256-GCM. Worker thử gửi lại nếu SMTP gián đoạn.
- **Kiểm toán.** Hệ thống ghi thay đổi nghiệp vụ và sự kiện trong [`audit.audit_log`](adr/ADR-006-audit-schema.md) cùng giao dịch. Một số lần từ chối dùng giao dịch riêng. Tài khoản ứng dụng tách riêng chỉ có quyền thêm và đọc trên bảng này.
- **Dữ liệu mẫu.** Danh mục chung nằm trong `db/catalogue/R__demo_catalogue.sql`. Tài khoản và vé mẫu nằm trong `db/seed/R__dev_seed_data.sql`. Cả hai chỉ được nạp với profile `dev`. Chuyến mới có đủ ghế theo sức chứa. Mỗi vé mẫu được xác nhận chỉ trừ ghế một lần, kể cả khi chạy lại seed.

## 2. Tìm chuyến và đặt vé

### Vòng đời một vé

| Bước | Hành vi của hệ thống |
|---|---|
| Tạo yêu cầu | `Idempotency-Key` được lưu 24 giờ trong `booking_idempotency`. Gửi lại cùng khóa và nội dung sẽ nhận lại booking cũ (`V3`). |
| Giữ ghế | Booking bắt đầu ở `HELD`. Mặc định, mỗi người có tối đa 10 ghế ở hai trạng thái `HELD` và `CONFIRMED` cộng lại trên một chuyến (`booking.max-seats-per-user-per-trip`). |
| Xác nhận hoặc hết hạn | `USER` xác nhận để chuyển sang `CONFIRMED`. Sau 10 phút, `BookingService.expireHolds` chuyển vé chưa xác nhận sang `EXPIRED` và hoàn ghế (`V3`). |
| Hủy chuyến | Vé đã xác nhận chuyển sang `REFUND_PENDING`. Job `TRIP_CANCELLED` gửi email. Sau khi hoàn tiền, `ADMIN` đánh dấu `REFUNDED` (`V3`). |

### Tính nhất quán và xử lý đồng thời

- **Lịch xe.** Tầng dịch vụ và ràng buộc GiST của PostgreSQL chặn hai chuyến chưa hủy trùng giờ trên cùng xe (`V3`). `TravelTime` dùng `Asia/Ho_Chi_Minh` để xử lý lỗi lệch 7 giờ khi đặt chuyến sắp khởi hành (`V3`).
- **Số ghế.** Mỗi chuyến lưu [`seat_capacity`](adr/ADR-004-trip-seat-capacity.md) và ràng buộc `available_seats <= seat_capacity` (`V3`). `TripRepositoryAdapter.reserveSeats` dùng một câu `UPDATE ... RETURNING`. Hủy lặp lại chỉ hoàn ghế một lần. Hệ thống chặn đặt và hủy vé khi chuyến đã khởi hành.
- **Quá tải.** `BookingAdmission` giới hạn số yêu cầu đồng thời trên từng instance. Khi chạm ngưỡng, API trả `503` kèm `Retry-After`.
- **Truy vấn và số tiền.** Core tạo chỉ mục tìm chuyến còn ghế và theo dõi trạng thái chuyến, vé. `bookings.total_amount` dùng `NUMERIC(22,2)` để tránh tràn số.

## 3. Tài khoản và quản trị

### Đăng nhập và mật khẩu

- Đăng ký trả cùng một thông báo cho email mới và email đã tồn tại. Chủ tài khoản nhận email cảnh báo khi có đăng ký trùng.
- `USER` và `ADMIN` đổi mật khẩu qua `PUT /api/users/me/password`. `GUEST` có thể yêu cầu đặt lại bằng OTP 6 chữ số qua `POST /api/auth/forgot-password` (`V1`, `PasswordResetService`). Mã mới có hiệu lực ngay khi phát hành và hủy hiệu lực mã cũ.
- `AuthInputPolicy` chặn mật khẩu phổ biến. Mật khẩu mới dài 8–128 điểm mã Unicode và phải có chữ hoa A–Z cùng ký tự đặc biệt. Hệ thống băm SHA-256 trước BCrypt (`$sha256-bcrypt$`) cho cả tài khoản thật và tài khoản demo.
- [Đăng nhập và đổi mật khẩu hai giai đoạn](adr/ADR-009-two-phase-login.md) trả kết nối DB trước khi so khớp BCrypt. Giao dịch ngắn sau đó khóa tài khoản và kiểm tra lại trạng thái bảo mật. Hai yêu cầu đổi mật khẩu đồng thời dùng cùng mật khẩu cũ chỉ có thể thành công một lần. `findActiveVerifiedPrincipal` chỉ nạp các trường cần cho xác thực.

### Phiên đăng nhập

| Cơ chế | Quy tắc |
|---|---|
| Access token | Thời hạn mặc định giảm từ 24 giờ xuống 15 phút. Giao diện lưu trong `sessionStorage`. |
| Refresh token | Hạn mặc định là 7 ngày tính từ lúc đăng nhập. Trình duyệt nhận token qua cookie `HttpOnly`. Mỗi lần đổi token giữ nguyên hạn của phiên. Token đã cấp giữ hạn lưu trong DB. |
| Đổi và thu hồi token | Thay token trong một giao dịch. Dùng lại token cũ còn hạn thuộc phiên bản tài khoản hiện tại sẽ thu hồi phiên, kể cả khi client mất phản hồi sau khi giao dịch đã hoàn tất. Token hết hạn được dọn theo lô. |
| Đăng xuất hoặc đổi mật khẩu | `users.token_version` và claim `ver` vô hiệu hóa JWT khi đăng xuất, đổi hoặc đặt lại mật khẩu (`V1`). |

### ADMIN và 2FA

[Vai trò tài khoản](adr/ADR-007-super-admin-demotion.md) gồm `USER` và `ADMIN`. `ADMIN` cần bật 2FA và đăng nhập lại trước khi dùng API quản trị.

1. **Cấp quyền.** Người vận hành dùng [`admin-account.sql`](../../deploy/admin-account.sql) để cấp quyền cho `USER` đang hoạt động và đã xác minh email.
2. **Thiết lập.** `GET /api/auth/2fa` trả trạng thái. Gửi `currentPassword` tới `POST /api/auth/2fa/setup`. Khi thay thiết bị, gửi thêm `code` từ thiết bị hiện tại. Thiết bị cũ vẫn hoạt động trong lúc chờ xác nhận.
3. **Kích hoạt.** Gửi mã từ thiết bị mới tới `POST /api/auth/2fa/enable` trong 10 phút rồi đăng nhập lại bằng mật khẩu và mã TOTP tiếp theo. Trước khi hoàn tất, API quản trị trả `403`.
4. **Khôi phục hoặc thu hồi.** Khi mất thiết bị, người vận hành xác minh chủ tài khoản rồi dùng `recover`. Thao tác này giữ vai trò, xóa yếu tố cũ và thu hồi phiên. Dùng `revoke` khi cần gỡ quyền. Xem [quy trình vận hành](../06-running-guide.md#69-quản-trị-tài-khoản-admin).

`TotpService` và `Rfc6238TotpProvider` dùng TOTP 6 chữ số theo RFC 6238, chu kỳ 30 giây. Khóa bí mật được mã hóa bằng AES-256-GCM. `totp_last_step` ngăn dùng lại một mã khi đăng nhập đồng thời.

### Giao diện

Giao diện tĩnh trong `frontend/` chạy trực tiếp, hỗ trợ tìm chuyến, đếm ngược thời gian giữ ghế theo header `Date`, xem lịch sử vé, cập nhật hồ sơ và đổi mật khẩu. Giao diện hướng tới WCAG 2.1 AA.

Trang quản trị từ nhánh `vyndm/dev` nằm ở `/admin.html`, có đường dẫn ngắn `/admin`. Cả hai giao diện dùng chung [`frontend/shared/api.js`](../../frontend/shared/api.js) để quản lý phiên và CSRF.

## 4. Triển khai và giám sát

| Thành phần | Cấu hình và phạm vi |
|---|---|
| Nhiều backend | [Compose scale](../../deploy/compose.scale.yaml) dùng Nginx và Redis. Đặt `AUTH_RATE_LIMIT_BACKEND=redis` và `SPRING_DATA_REDIS_*` để chia sẻ hạn mức. Chỉ tin `X-Forwarded-For` từ proxy đã cấu hình. |
| Bảo vệ tài khoản | Giới hạn theo tài khoản cho đăng nhập, đổi mật khẩu và thao tác thiết lập 2FA. |
| HTTPS và mạng | [Compose TLS](../../deploy/compose.tls.yaml) dùng TLS 1.2/1.3 AEAD và Certbot ACME. Nginx giới hạn body ở `1m`. PostgreSQL, backend, Mailpit, Actuator (`8081`) và các cổng giám sát cục bộ chỉ lắng nghe trên địa chỉ loopback (`127.0.0.1`). |
| Header bảo mật | CSP, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy` và HSTS với `includeSubDomains`. |
| Mặc định | Health check, log console và file `security-audit.log` trong volume `audit_logs`. Logback xoay file hằng ngày, mặc định giữ tối đa 90 ngày và giới hạn tổng dung lượng file nén ở 1 GiB. Stack local đã bỏ Loki và Promtail, giữ lại volume cũ. |
| Khi kiểm tải | [`--profile metrics`](../../deploy/observability/README.md) bật Prometheus và `postgres-exporter`. `--profile dashboard` thêm Grafana với dashboard `BusBooking`. |
| CI và Render | [GitHub Actions](../../.github/workflows/ci.yml) kiểm tra ứng dụng, bộ công cụ kiểm tải và image. [Render Blueprint](../../render.yaml) đặt `checksPass` cho cả API và web trên `dev`. |

## 5. Thay đổi API cần xử lý

| API | Điều chỉnh phía client |
|---|---|
| `POST /api/auth/register` | `GUEST` đăng ký tài khoản `USER`. Đọc `202 Accepted` và `MessageResponse`. Luồng cũ dùng `201 Created` với `UserResponse` hoặc `409`. |
| `POST /api/auth/login` | Đọc `refreshExpiresIn` và nhận cookie phiên. Sau khi khớp mật khẩu, xử lý `403 EMAIL_NOT_VERIFIED` hoặc `403 TOTP_REQUIRED`. Với `ADMIN` đã bật 2FA, gửi thêm `totpCode` 6 số. |
| `POST /api/auth/refresh` và `POST /api/auth/logout` | Khi dùng cookie, lấy mã từ `GET /api/auth/csrf` và gửi header `X-XSRF-TOKEN` cùng cookie phiên. |
| `POST /api/bookings` | Đọc `HELD` và `holdExpiresAt`. Gọi `POST /api/bookings/{bookingId}/confirm` trước khi hết hạn. |
| `POST /api/admin/bookings/{id}/refund` | Ghi nhận việc hoàn tiền sau khi xử lý vé `REFUND_PENDING`. |
| `GET /api/trips` và `GET /api/users/me/bookings` | Xử lý phân trang theo `PageQuery`. Mặc định `page=0`, `size=20`, tối đa 100 bản ghi. |
| `POST /api/auth/2fa/disable` | Bỏ thao tác tự tắt 2FA của `ADMIN`. Dùng quy trình thay thiết bị hoặc khôi phục ở mục 3. |
| `PUT /api/admin/users/{userId}/role` | Bỏ lời gọi này vì endpoint đã bị xóa và trả `404`. Dùng quy trình cấp quyền ở mục 3. |

Tìm chuyến, lịch sử vé, danh sách booking quản trị và nhật ký kiểm toán trả các header `X-Page`, `X-Page-Size`, `X-Total-Count` và `X-Total-Pages`. Khi trang tìm kiếm đầy, hệ thống chạy thêm một truy vấn `COUNT`. [SLO đọc sau thay đổi này vẫn cần được đo lại](verification-report.md#6-việc-cần-kiểm-chứng-và-cách-chạy-lại).

## 6. Chuyển sang schema theo module

DB mới khởi tạo theo năm module có bảng dữ liệu. Xem [cách khởi tạo và phân quyền](db/02-migration-map.md).

**Tài liệu liên quan** · [Bản gốc](../../docs-upstream/) · [Tài liệu hệ thống 01–06](../) · [Kiến trúc](../03-system-architecture.md) · [Sơ đồ](diagrams/) · [Kiểm tải](../../load-tests/README.md) · [Đối chiếu tiêu chuẩn](standards-compliance.md)
