# ADR-011 — Phiên trình duyệt và CSRF

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập)

Lưu refresh token trong cookie HttpOnly, xoay token và kiểm tra CSRF khi dùng cookie.

## Bối cảnh (Context)

Bản gốc cấp một JWT có hạn 24 giờ và không thu hồi được. BR-19 yêu cầu:

- đăng xuất hoặc đổi mật khẩu thì quyền truy cập cũ mất hiệu lực;
- người dùng vẫn đặt vé tiếp được khi JWT hết hạn, không phải đăng nhập lại.

Nếu lưu refresh token ở nơi JavaScript đọc được, một đoạn mã độc chèn vào trang có thể lấy token đó để gia hạn phiên.

## Quyết định (Decision)

| Thành phần | Lưu ở đâu | Hạn | Kiểm tra |
|---|---|---|---|
| Access JWT | `sessionStorage` của trình duyệt | 15 phút | Claim `ver` phải bằng `users.token_version` |
| Refresh token | Cookie `HttpOnly`, `SameSite=Strict`. Production thêm `Secure` và tiền tố `__Host-` ([AuthSessionCookies](../../src/main/java/com/example/busbooking/identity/internal/security/AuthSessionCookies.java)) | 7 ngày với `USER`, 12 giờ với `ADMIN`, tính từ lúc đăng nhập | PostgreSQL lưu SHA-256 của token, phiên bản và hạn trong `refresh_tokens` |
| Mã CSRF | Cookie và header `X-XSRF-TOKEN`, lấy từ `GET /api/auth/csrf` | — | Hai giá trị phải khớp |

**Đăng nhập** theo [ADR-009](ADR-009-use-two-phase-authentication.md).

**Làm mới phiên.** [AuthService](../../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) khóa dòng tài khoản, rồi xoay refresh token trong cùng một giao dịch. Mỗi lần xoay giữ nguyên hạn đã lưu, nên phiên không kéo dài quá hạn tính từ lúc đăng nhập. Token hết hạn được dọn theo lô.

**Giới hạn riêng cho `ADMIN`**

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `AUTH_ADMIN_SESSION_ABSOLUTE` | 12 giờ | Hạn tối đa của phiên kể từ lúc đăng nhập |
| `AUTH_ADMIN_SESSION_IDLE` | 30 phút | Nếu refresh token hiện tại đã được cấp từ 30 phút trở lên, lần làm mới bị từ chối bằng `401` và ghi `auth.token_refreshed` `DENIED` với lý do `idle_timeout` |

**CSRF.** [Client](../../frontend/shared/api.js) và [quy tắc phía server](../../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java) áp dụng như sau:

- Yêu cầu refresh hoặc logout có gửi refresh cookie thì phải kèm cả cookie CSRF và header `X-XSRF-TOKEN`, kể cả khi đã gửi Bearer JWT.
- Client không có refresh cookie có thể đăng xuất chỉ bằng Bearer JWT.
- Hai giao diện (người dùng và quản trị) gọi `/api` cùng origin.

Chi tiết hợp đồng HTTP xem ở [05 §5.3.1](../05-api-design.md#531-xác-thực-authentication).

**Thu hồi phiên.** Đăng xuất, đổi mật khẩu hoặc đặt lại mật khẩu làm tăng `token_version`, mọi phiên của tài khoản mất hiệu lực. Cấp quyền hoặc thay yếu tố 2FA cũng buộc đăng nhập lại ([ADR-007](ADR-007-manage-admin-privileges-externally.md)).

## Hệ quả (Consequences)

**Phát hiện dùng lại token.** Hệ thống thu hồi mọi phiên của tài khoản và trả `401` khi một refresh token đã xoay được gửi lại mà vẫn thỏa cả ba điều kiện: token còn hạn, tài khoản hợp lệ, `token_version` khớp phiên bản hiện tại.

Trường hợp này cũng xảy ra với người dùng thật nếu phản hồi bị mất sau khi giao dịch đã commit và client gửi lại token cũ. Để giảm rủi ro, client gộp các lần refresh chạy đồng thời thành một, và chỉ thử lại yêu cầu ban đầu một lần.

**Thời gian chờ thực tế của `ADMIN`.** Giao diện chỉ làm mới khi access token hết hạn (sau 15 phút). Vì vậy mốc 30 phút được tính từ lần làm mới gần nhất, và `ADMIN` thực tế bị đăng xuất sau khoảng 15–30 phút không thao tác. Phiên `ADMIN` cấp trước khi có thay đổi này vẫn giữ hạn tuyệt đối cũ, nhưng bị giới hạn 30 phút như phiên mới.

**Rủi ro chấp nhận.** Phiên `USER` kéo dài 7 ngày để việc đặt vé không bị gián đoạn. Do đó `USER` chỉ đạt mức L1 của ASVS 3.3.2.

## Kiểm chứng (Compliance)

| Kiểm tra | Test |
|---|---|
| Cookie được xoay; yêu cầu dùng cookie nhưng thiếu mã CSRF bị trả `403`; phiên cũ bị từ chối sau đăng xuất | [`AuthHttpIntegrationTest`](../../src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java) |
| Hạn tuyệt đối và hạn không hoạt động của phiên `ADMIN` | [`AdminSessionHardeningIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminSessionHardeningIntegrationTest.java), `AuthServiceTest` |

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
