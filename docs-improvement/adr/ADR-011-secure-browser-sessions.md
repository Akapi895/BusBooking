# ADR-011 — Phiên trình duyệt với refresh cookie và CSRF

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Bản gốc cấp JWT mặc định 24 giờ. Hệ thống cần thu hồi quyền truy cập khi người dùng đăng xuất hoặc đổi mật khẩu (BR-19), đồng thời cho phép tiếp tục đặt vé khi JWT hết hạn. Lưu refresh token trong bộ nhớ mà JavaScript đọc được sẽ để lộ thông tin dùng để gia hạn phiên nếu mã trên trang bị can thiệp.

## Quyết định (Decision)

- Sau [đăng nhập](ADR-009-use-two-phase-authentication.md), trình duyệt lưu access JWT trong `sessionStorage`. JWT mặc định có hạn 15 phút. Claim `ver` phải khớp `users.token_version`.
- [AuthSessionCookies](../../src/main/java/com/example/busbooking/identity/internal/security/AuthSessionCookies.java) đặt refresh token trong cookie `HttpOnly`, `SameSite=Strict`. Production dùng `Secure` và tiền tố `__Host-`. PostgreSQL lưu giá trị băm SHA-256, phiên bản và thời điểm hết hạn trong `refresh_tokens`.
- [Client trình duyệt](../../frontend/shared/api.js) lấy mã từ `GET /api/auth/csrf`. Khi refresh hoặc logout với refresh cookie, client phải gửi cả CSRF cookie và header `X-XSRF-TOKEN`. Nếu có refresh cookie, gửi thêm Bearer JWT vẫn cần CSRF. Client không có refresh cookie có thể đăng xuất chỉ bằng Bearer JWT. Hai giao diện gọi `/api` cùng origin. Xem [hợp đồng HTTP](../05-api-design.md#531-authentication).
- [AuthService](../../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) khóa tài khoản và xoay refresh token trong một giao dịch. Hạn phiên tính từ khi đăng nhập: mặc định 7 ngày với `USER`, 12 giờ với `ADMIN` (`AUTH_ADMIN_SESSION_ABSOLUTE`). Mỗi lần xoay giữ nguyên hạn đã lưu. Với `ADMIN`, nếu refresh token hiện hành được cấp cách đây từ 30 phút trở lên (`AUTH_ADMIN_SESSION_IDLE`), lần làm mới bị từ chối bằng `401` và ghi `auth.token_refreshed` `DENIED` lý do `idle_timeout`. Token hết hạn được dọn theo lô.
- Đăng xuất, đổi hoặc đặt lại mật khẩu làm tăng `token_version` và thu hồi mọi phiên của tài khoản. Việc cấp quyền hoặc thay yếu tố 2FA cũng buộc đăng nhập lại theo [ADR-007](ADR-007-manage-admin-privileges-externally.md).

## Hệ quả (Consequences)

Nếu dùng lại token đã xoay, còn hạn và thuộc phiên bản hiện hành của tài khoản hợp lệ, hệ thống thu hồi mọi phiên và trả `401`. Điều này cũng xảy ra nếu phản hồi bị mất sau khi giao dịch đã commit và client gửi lại token cũ. Client phối hợp các lần refresh đồng thời và chỉ thử lại yêu cầu ban đầu một lần.

Giao diện chỉ làm mới khi access token hết hạn (15 phút), nên mốc 30 phút đo từ lần làm mới gần nhất: trên thực tế ADMIN bị đăng xuất sau khoảng 15–30 phút không thao tác. Phiên `ADMIN` cấp trước khi áp dụng thay đổi này giữ hạn tuyệt đối cũ nhưng vẫn chịu giới hạn 30 phút. Phiên `USER` giữ 7 ngày vì trải nghiệm đặt vé; đây là [rủi ro chấp nhận](../security-implementation-plan.md) với ASVS 3.3.2 (chỉ đạt L1 cho `USER`).

## Kiểm chứng (Compliance)

Đối chiếu [kiểm thử HTTP về cookie và CSRF](../../src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java) với [quy tắc CSRF](../../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java). Khi kiểm tra qua trình duyệt, xác nhận cookie được xoay, yêu cầu dùng cookie thiếu mã CSRF trả `403` và phiên cũ bị từ chối sau khi đăng xuất.

Kiểm tra hợp đồng HTTP của phiên trình duyệt và điều kiện làm mới phiên. Xem [`AuthHttpIntegrationTest`](../../src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java). Hạn phiên `ADMIN` được kiểm tra trong [`AdminSessionHardeningIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminSessionHardeningIntegrationTest.java) và `AuthServiceTest`.

**Yêu cầu liên quan** · [ASR-06](../02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
