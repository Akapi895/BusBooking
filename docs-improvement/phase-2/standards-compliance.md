# Đối chiếu tiêu chuẩn

Tài liệu đối chiếu hệ thống BusBooking (nhánh `dev`, sau Phase 2 và các thay đổi auth, giữ ghế V26, hoàn tiền V25, giờ Việt Nam V27, refresh token V28, 2FA TOTP V29) với các chuẩn được chọn. Mỗi dòng ghi trạng thái và nơi kiểm chứng trong mã nguồn hoặc test.

Trạng thái: **Đạt** · **Một phần** (đạt cốt lõi, còn giới hạn đã nêu) · **Chưa đạt** (còn việc phải làm, xem mục 7).

| Chuẩn | Dùng cho |
|---|---|
| ISO/IEC 25010 | Khung đánh giá chất lượng tổng thể |
| OWASP ASVS (mức 1–2), OWASP API Security Top 10 (2023) | Bảo mật ứng dụng và API |
| NIST SP 800-63B | Mật khẩu, mã OTP, giới hạn thử |
| RFC 7519, RFC 8725 | JWT |
| RFC 9110, OpenAPI 3 | Ngữ nghĩa HTTP và mô tả API |
| ISTQB (CT-PT), ISO/IEC 25023 | Kiểm thử chức năng và kiểm thử tải |
| Conventional Commits | Lịch sử commit |

## 1. ISO/IEC 25010 — khung chất lượng

| Đặc tính | Trạng thái | Bằng chứng |
|---|---|---|
| Phù hợp chức năng | Đạt | 332 test JUnit chạy mặc định (cộng 3 smoke test `*IT`), gồm test tích hợp trên PostgreSQL thật (`src/test/java/.../integration`, `.../api`), và 19 test frontend (`frontend/app.test.cjs`) |
| Hiệu năng | Một phần | SLO và kịch bản tải trong [`acceptance.yaml`](../../load-tests/config/acceptance.yaml), [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md); kết quả trước/sau ở [`phase2-before-after.json`](../../load-tests/results/phase2-before-after.json) và soak 1 vs 3 backend ở [`load-tests/results/soak/`](../../load-tests/results/soak/). Chưa có lượt acceptance đầy đủ sau các thay đổi auth |
| Tương thích | Đạt | REST + JSON, đặc tả OpenAPI qua springdoc ([`openapi.json`](../openapi.json)); chạy bằng Docker Compose |
| Tương tác (giao diện) | Một phần | Frontend demo tĩnh (`frontend/`); trọng số thấp theo phạm vi đề tài |
| Độ tin cậy | Đạt | `Idempotency-Key` cho đặt vé (V17), chống trùng lịch xe (V18), outbox gửi OTP (V19), hoàn tiền hủy chuyến (V25), giữ ghế tạm `HELD → CONFIRMED/EXPIRED` (V26), đối soát ghế/tiền 0 lệch sau load test |
| Bảo mật | Đạt | Xem mục 2–5; đã hoàn tất chống dò tài khoản, access token ngắn hạn + refresh token (V28), giới hạn ghế/user/chuyến, audit log tập trung có retention (Loki/Promtail + file 90 ngày) và 2FA TOTP cho `ADMIN`/`SUPER_ADMIN` (V29) |
| Khả năng bảo trì | Đạt | Layered + Ports & Adapters (`api` → `business` → `business/port` ← `data`/`security`/`notification`); Flyway V1–V29; bộ biểu đồ ở [`diagrams/`](../diagrams/) |
| Linh hoạt (triển khai) | Đạt | Cấu hình qua biến môi trường (`.env.example`, `.env.docker.example`), rate limit `local`/`redis`, overlay `deploy/`, triển khai cloud `render.yaml`, Actuator chỉ trên cổng loopback |

## 2. OWASP API Security Top 10 (2023)

| Mục | Trạng thái | Bằng chứng |
|---|---|---|
| API1 Broken Object Level Authorization | Đạt | Booking kiểm tra chủ sở hữu (`BookingService`, `ForbiddenOperationException`); test `TripBookingIntegrationTest` |
| API2 Broken Authentication | Đạt | JWT HS256 + kiểm tra DB mỗi request (`CurrentUserLoader`); giới hạn theo IP và theo tài khoản; thu hồi token bằng `token_version` (V23) |
| API3 Broken Object Property Level Authorization | Đạt | DTO từ chối trường lạ (`@JsonAnySetter rejectUnknown`); đổi role chỉ qua endpoint `SUPER_ADMIN` |
| API4 Unrestricted Resource Consumption | Đạt | `PageQuery` tối đa 100 bản ghi/trang; rate limit cho mọi endpoint auth công khai (`AuthRateLimitFilter`); `BookingAdmission` giới hạn đặt vé đồng thời |
| API5 Broken Function Level Authorization | Đạt | Quy tắc theo method + path, mặc định `denyAll` (`SecurityConfig`) |
| API6 Unrestricted Access to Sensitive Business Flows | Đạt | Có giới hạn đăng nhập/OTP/refresh; giới hạn tối đa 10 ghế (`HELD` + `CONFIRMED`) mỗi tài khoản cho một chuyến (`booking.max-seats-per-user-per-trip` trong `BookingService`) |
| API7 SSRF | Không áp dụng | API không gọi URL do người dùng cung cấp |
| API8 Security Misconfiguration | Đạt | CORS chỉ nhận origin cụ thể; Swagger tắt mặc định; Actuator loopback, `show-details=never`; Spring Security + Nginx + Render gửi đủ `Content-Security-Policy`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`; `client_max_body_size 1m`; HTTPS + TLS 1.2/1.3 cipher hardening + HSTS `includeSubDomains` + tự động gia hạn ACME Certbot (`--profile acme`) qua `deploy/compose.tls.yaml`; Compose chỉ publish DB, backend, Mailpit, Loki trên loopback |
| API9 Improper Inventory Management | Đạt | OpenAPI sinh tự động (springdoc); [`openapi.json`](../openapi.json) xuất lại từ `/v3/api-docs`, bỏ `/error` nội bộ |
| API10 Unsafe Consumption of APIs | Không áp dụng | Chỉ dùng SMTP, PostgreSQL, Redis nội bộ |

## 3. OWASP ASVS — các nhóm liên quan

| Nhóm | Trạng thái | Bằng chứng |
|---|---|---|
| Xác thực, lưu mật khẩu | Đạt | BCrypt (`BCryptPasswordHasher`); so sánh với dummy hash khi email không tồn tại để không lộ qua thời gian phản hồi (`AuthService.login`) |
| Quản lý phiên/token | Đạt | Logout, đổi mật khẩu và đặt lại mật khẩu đều thu hồi mọi token cũ (V23, `JwtAuthIntegrationTest`, `ProfileAndRolesIntegrationTest`, `PasswordResetIntegrationTest`) |
| Kiểm soát truy cập | Đạt | Như API1/API5 |
| Kiểm tra đầu vào | Đạt | `AuthFieldValidator`, `AuthInputPolicy`, Bean Validation trên DTO |
| Xử lý lỗi | Đạt | Body lỗi chung, không lộ SQL/stack (`GlobalExceptionHandler`); lỗi 500 ghi log phía server (`event=unexpected_error`) |
| Ghi log bảo mật | Đạt | Log `security.audit` (`login_succeeded`, `login_failed`, `login_throttled`, `token_refreshed`, `token_refresh_failed`, `totp_setup`, `totp_enabled`, `totp_disabled`, `logout`, `password_changed`, `password_reset`, `password_reset_failed`) và `RoleChangeAudit` ghi ra file xoay vòng 90 ngày (`logback-spring.xml`) đồng thời đẩy tập trung sang Loki + Promtail (retention 30 ngày) trong `compose.yaml --profile metrics` |
| Chống dò tài khoản | Đạt | Đăng ký (`202` + email báo chủ tài khoản khi trùng, vẫn băm mật khẩu để tránh lộ qua thời gian), gửi lại OTP và quên mật khẩu đều trả cùng phản hồi |

## 4. NIST SP 800-63B — mật khẩu và OTP

| Yêu cầu | Trạng thái | Bằng chứng |
|---|---|---|
| Tối thiểu 8 ký tự, không ép quy tắc ký tự | Đạt | `AuthInputPolicy.registrationPassword` |
| Cho phép mật khẩu dài | Đạt | Hỗ trợ tối đa 128 ký tự Unicode (kể cả tiếng Việt có dấu, vượt mốc 64 ký tự của NIST) qua SHA-256 pre-hash + BCrypt (`$sha256-bcrypt$`), vẫn tương thích ngược với hash BCrypt cũ (`BCryptPasswordHasher`, `AuthInputPolicy`) |
| Chặn mật khẩu phổ biến | Đạt | Danh sách mật khẩu phổ biến trong `AuthInputPolicy`, áp dụng khi đăng ký, đổi và đặt lại mật khẩu; test `AuthInputPolicyTest` |
| Giới hạn số lần thử | Đạt | Theo IP và theo tài khoản (`AUTH_RATE_LOGIN_ACCOUNT_LIMIT`), kể cả endpoint đổi mật khẩu |
| Không bắt đổi mật khẩu định kỳ | Đạt | Không có cơ chế hết hạn mật khẩu |
| OTP: ngẫu nhiên, hạn ngắn, dùng một lần, giới hạn thử | Đạt | 6 số, 10 phút, tối đa 5 lần sai, lưu dạng HMAC, so sánh constant-time (`EmailVerificationRepositoryAdapter`, `PasswordResetRepositoryAdapter`) |
| Xác thực nhiều yếu tố | Đạt | Hỗ trợ TOTP RFC 6238 (6 số, chu kỳ 30 giây, mã hóa secret AES-256-GCM, chống replay theo time-step) cho `ADMIN`/`SUPER_ADMIN` (`V29`, `/api/auth/2fa/{setup,enable,disable}`, `TotpService`) |

## 5. JWT (RFC 7519, RFC 8725) và HTTP (RFC 9110)

| Yêu cầu | Trạng thái | Bằng chứng |
|---|---|---|
| Cố định thuật toán, không chấp nhận `none` | Đạt | Parser chỉ giữ HS256 (`JwtService`) |
| Khóa đủ mạnh | Đạt | `JWT_SECRET` tối thiểu 32 byte, kiểm tra khi khởi động (`JwtProperties`) |
| Kiểm tra `iss`, `exp`, `iat` | Đạt | `requireIssuer`, kiểm tra biên hết hạn chính xác |
| Thu hồi token | Đạt | Claim `ver` so với `users.token_version` |
| Thời hạn token ngắn | Đạt | Access token mặc định 15 phút (`900s`), kết hợp refresh token opaque 7 ngày (`V28`, `POST /api/auth/refresh`) có rotation một lần và phát hiện dùng lại (thu hồi toàn bộ phiên) |
| Claim `aud` | Không áp dụng | Một dịch vụ duy nhất phát hành và nhận token |
| Mã trạng thái, `Retry-After`, `Cache-Control: no-store` | Đạt | `201/202/204/409/429/503` theo đúng ngữ nghĩa; `no-store` trên mọi response auth |

## 6. Kiểm thử và quy trình

| Yêu cầu | Trạng thái | Bằng chứng |
|---|---|---|
| Phân loại kiểm thử tải theo ISTQB CT-PT | Đạt | Smoke, read/write/mixed, spike, phục hồi, soak trong [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md) |
| Ngưỡng theo percentile và tỉ lệ lỗi | Đạt | p95 đọc ≤ 300 ms, ghi ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1% (`acceptance.yaml`) |
| CI chạy test | Đạt | [`ci.yml`](../../.github/workflows/ci.yml) với PostgreSQL và Redis |
| Conventional Commits | Đạt | Lịch sử từ Phase 2 dùng `<type>(scope): description` |

## 7. Việc còn lại

Tất cả các hạng mục bảo mật (header Nginx/TLS, cập nhật [`openapi.json`](../openapi.json), chống dò email khi đăng ký, access token ngắn hạn + refresh token V28, giới hạn số ghế mỗi tài khoản/chuyến, log `security.audit` tập trung có retention, và 2FA TOTP cho `ADMIN`/`SUPER_ADMIN` V29) đã hoàn tất. Hạng mục vận hành còn lại khi chạy trên môi trường có Docker/PostgreSQL:

| # | Việc | Chuẩn liên quan | Mức |
|---:|---|---|---|
| 1 | Chạy lại bộ acceptance tải đầy đủ (cần bật Docker/PostgreSQL) sau các thay đổi auth (V28–V29) | ISO/IEC 25010 (hiệu năng) | Trung bình |
