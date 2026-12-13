# ADR-011 — Phiên trình duyệt với refresh cookie và CSRF

## Bối cảnh

Bản gốc cấp JWT mặc định 24 giờ. Hệ thống cần thu hồi quyền truy cập khi người dùng đăng xuất hoặc đổi mật khẩu (BR-19), đồng thời cho phép tiếp tục đặt vé khi JWT hết hạn. Lưu refresh token trong bộ nhớ mà JavaScript đọc được sẽ để lộ thông tin dùng để gia hạn phiên nếu mã trên trang bị can thiệp.

## Quyết định

- Sau [đăng nhập](ADR-009-two-phase-login.md), trình duyệt lưu access JWT trong `sessionStorage`. JWT mặc định có hạn 15 phút. Claim `ver` phải khớp `users.token_version`.
- [AuthSessionCookies](../../../src/main/java/com/example/busbooking/identity/internal/security/AuthSessionCookies.java) đặt refresh token trong cookie `HttpOnly`, `SameSite=Strict`. Production dùng `Secure` và tiền tố `__Host-`. PostgreSQL lưu giá trị băm SHA-256, phiên bản và thời điểm hết hạn trong `refresh_tokens`.
- Trình duyệt tự gửi cookie. Vì vậy [client dùng chung](../../../frontend/shared/api.js) lấy mã qua `GET /api/auth/csrf` rồi gửi `X-XSRF-TOKEN` khi refresh hoặc logout bằng cookie. Hai giao diện gọi `/api` cùng origin. Xem [hợp đồng HTTP](../../04-api-design.md#431-authentication).
- [AuthService](../../../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) khóa tài khoản và xoay refresh token trong một giao dịch. Hạn phiên mặc định là 7 ngày tính từ khi đăng nhập. Mỗi lần xoay giữ nguyên hạn đã lưu. Token hết hạn được dọn theo lô.
- Đăng xuất, đổi hoặc đặt lại mật khẩu làm tăng `token_version` và thu hồi mọi phiên của tài khoản. Việc cấp quyền hoặc thay yếu tố 2FA cũng buộc đăng nhập lại theo [ADR-007](ADR-007-super-admin-demotion.md).

## Hệ quả

Nếu dùng lại token đã xoay, còn hạn và thuộc phiên bản hiện hành của tài khoản hợp lệ, hệ thống thu hồi mọi phiên và trả `401`. Điều này cũng xảy ra nếu phản hồi bị mất sau khi giao dịch đã commit và client gửi lại token cũ. Client phối hợp các lần refresh đồng thời và chỉ thử lại yêu cầu ban đầu một lần.

## Kiểm chứng

Đối chiếu [kiểm thử HTTP về cookie và CSRF](../../../src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java) với [quy tắc CSRF](../../../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java). Khi kiểm tra qua trình duyệt, xác nhận cookie được xoay, yêu cầu dùng cookie thiếu mã CSRF trả `403` và phiên cũ bị từ chối sau khi đăng xuất.
