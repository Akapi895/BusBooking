# 5. Thiết kế API

- [5.1. Quy ước chung](#51-quy-ước-chung)
- [5.2. Danh sách các API đã triển khai](#52-danh-sách-các-api-đã-triển-khai)
- [5.3. Hợp đồng và quy tắc nghiệp vụ chính](#53-hợp-đồng-và-quy-tắc-nghiệp-vụ-chính)
- [5.4. Phân quyền, bảo mật và xử lý lỗi](#54-phân-quyền-bảo-mật-và-xử-lý-lỗi)
- [5.5. OpenAPI, Swagger](#55-openapi-swagger)
- [5.6. Cập nhật client](#56-cập-nhật-client)

## 5.1. Quy ước chung

| Thuộc tính | Giá trị |
|---|---|
| Kiểu API | REST trên HTTP; JSON cho các request/response có body |
| Prefix | `/api` |
| URL phát triển tham khảo | `http://localhost:8085` (phụ thuộc cấu hình môi trường) |
| Xác thực | JWT: `Authorization: Bearer <token>` (15 phút); refresh token trong cookie HttpOnly (phiên `USER` 7 ngày; phiên `ADMIN` tối đa 12 giờ, hết sau 30 phút không hoạt động) |
| Tác nhân | `GUEST`, `USER`, `ADMIN` |
| Vai trò lưu trong DB | `USER`, `ADMIN` |
| Công cụ mô tả API | Springdoc OpenAPI / Swagger UI (khi được bật) |

`GUEST` là trạng thái chưa đăng nhập. API công khai dùng được cho cả `GUEST`, `USER` và `ADMIN`. API nghiệp vụ được bảo vệ yêu cầu JWT hợp lệ và tài khoản đủ điều kiện. Quy tắc riêng cho refresh và logout được mô tả ở [mục 5.3.1](#531-authentication). `ADMIN` phải xác nhận 2FA và đăng nhập lại trước khi gọi API quản trị hoặc dùng quyền quản trị trên API booking. Người vận hành cấp quyền bằng [script SQL](../deploy/admin-account.sql). `GET /api/auth/me` trả `twoFactorEnabled` để giao diện hiển thị trạng thái thiết lập. Thiết lập và xác nhận 2FA dùng chung giới hạn theo tài khoản, với ngưỡng `AUTH_RATE_LOGIN_ACCOUNT_LIMIT`. Quyền sở hữu Booking vẫn được kiểm tra tại tầng nghiệp vụ. Bearer token không hợp lệ nếu được gửi tới endpoint public có thể bị chặn theo cấu hình bảo mật hiện tại.

Các mã HTTP thường gặp: `200` (đọc/cập nhật/xác nhận/hủy mềm thành công), `201` (tạo), `202` (tiếp nhận yêu cầu), `204` (thành công không body), `400` (đầu vào không hợp lệ), `401` (chưa xác thực), `403` (không đủ quyền), `404` (không tìm thấy), `409` (xung đột nghiệp vụ), `429` (vượt giới hạn tần suất, có `Retry-After`), `503` (tạm thời không phục vụ được: quá tải đặt vé hoặc xử lý mật khẩu, DB/Redis tạm lỗi — có `Retry-After`; hoặc dịch vụ email không khả dụng). Mã và body cụ thể phải theo controller/handler; Xem [đặc tả OpenAPI](#55-openapi-swagger).

Các phản hồi của `/api/auth/**` và `PUT /api/users/me/password` có `Cache-Control: no-store`. `POST /api/bookings` nhận header tùy chọn `Idempotency-Key` (mục 5.3.4). CORS cho phép client gửi `Authorization`, `Content-Type`, `Idempotency-Key` và `X-Request-Id`. Trình duyệt được đọc các header phản hồi `Retry-After`, `Date` (đồng bộ đếm ngược giữ chỗ), `X-Request-Id`, `X-Page`, `X-Page-Size`, `X-Total-Count` và `X-Total-Pages`.

## 5.2. Danh sách các API đã triển khai

Hệ thống có **44 endpoint** REST. Danh sách method + path được cố định trong `src/test/resources/api-surface.txt` và kiểm tra bằng `ApiSurfaceTest`.

Cột LC chỉ ra trách nhiệm chính trên đường xử lý HTTP. Các API quản trị chuyến dùng chung `TripViews` của `discovery` để trình bày kết quả. Xem [bảng phân công](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) để tra các thành phần phối hợp, kể cả gửi thư, ghi nhật ký và tác vụ nền.

| # | Method | Endpoint | Nhóm | Quyền truy cập | Mô tả | LC liên quan |
|---:|---|---|---|---|---|---|
| 1 | POST | `/api/auth/register` | Authentication | GUEST / USER / ADMIN | Đăng ký USER, gửi OTP xác minh email | LC-01 |
| 2 | POST | `/api/auth/login` | Authentication | GUEST / USER / ADMIN | Đăng nhập, nhận JWT và refresh cookie | LC-04, LC-07 |
| 3 | GET | `/api/auth/csrf` | Authentication | GUEST / USER / ADMIN | Lấy CSRF token cho refresh và logout bằng cookie | LC-07 |
| 4 | POST | `/api/auth/refresh` | Authentication | USER / ADMIN (refresh cookie + CSRF) | Cấp access JWT mới, xoay vòng refresh token | LC-07 |
| 5 | POST | `/api/auth/verify-email` | Authentication | GUEST / USER / ADMIN | Xác minh email bằng OTP 8 số và mật khẩu đã đăng ký | LC-02 |
| 6 | POST | `/api/auth/resend-verification` | Authentication | GUEST / USER / ADMIN | Gửi lại OTP xác minh | LC-02 |
| 7 | POST | `/api/auth/forgot-password` | Authentication | GUEST / USER / ADMIN | Gửi mã đặt lại mật khẩu | LC-08 |
| 8 | POST | `/api/auth/reset-password` | Authentication | GUEST / USER / ADMIN | Đặt lại mật khẩu bằng mã | LC-08 |
| 9 | POST | `/api/auth/logout` | Authentication | USER / ADMIN (refresh cookie kèm CSRF hoặc Bearer khi không có refresh cookie) | Thu hồi mọi phiên của tài khoản | LC-07 |
| 10 | GET | `/api/auth/me` | Authentication | USER / ADMIN | Thông tin tài khoản hiện tại | LC-06, LC-07 |
| 11 | POST | `/api/auth/2fa/setup` | Two-factor | ADMIN | Bắt đầu thiết lập hoặc thay TOTP | LC-05 |
| 12 | POST | `/api/auth/2fa/enable` | Two-factor | ADMIN | Xác nhận mã và bật TOTP | LC-05 |
| 13 | GET | `/api/auth/2fa` | Two-factor | ADMIN | Trạng thái TOTP (đang bật, đang chờ xác nhận) | LC-05 |
| 14 | GET | `/api/users/me` | User Profile | USER / ADMIN | Xem profile | LC-03 |
| 15 | PUT | `/api/users/me` | User Profile | USER / ADMIN | Sửa họ tên, điện thoại | LC-03 |
| 16 | PUT | `/api/users/me/password` | User Profile | USER / ADMIN | Đổi mật khẩu | LC-04 |
| 17 | GET | `/api/users/me/bookings` | Booking History | USER (lịch sử của mình); ADMIN không được truy cập | Lịch sử Booking có phân trang | LC-19 |
| 18 | GET | `/api/locations` | Public Location | GUEST / USER / ADMIN | Danh sách Location | LC-09 |
| 19 | GET | `/api/trips` | Public Trip | GUEST / USER / ADMIN | Tìm chuyến còn ghế | LC-10 |
| 20 | GET | `/api/trips/{tripId}` | Public Trip | GUEST / USER / ADMIN | Chi tiết chuyến | LC-10 |
| 21 | POST | `/api/bookings` | Booking | USER | Giữ ghế (Booking `HELD`) | LC-16, LC-17, LC-18 |
| 22 | GET | `/api/bookings/{bookingId}` | Booking | USER sở hữu vé / ADMIN | Xem Booking | LC-19, LC-20 |
| 23 | POST | `/api/bookings/{bookingId}/confirm` | Booking | USER sở hữu vé / ADMIN | Xác nhận Booking `HELD` trước hạn giữ | LC-18 |
| 24 | DELETE | `/api/bookings/{bookingId}` | Booking | USER sở hữu vé / ADMIN | Hủy Booking, hoàn ghế | LC-21 |
| 25 | GET | `/api/admin/trips` | Admin Trip | ADMIN | Danh sách chuyến mọi trạng thái có phân trang | LC-13 |
| 26 | POST | `/api/admin/trips` | Admin Trip | ADMIN | Tạo chuyến | LC-13 |
| 27 | PUT | `/api/admin/trips/{tripId}` | Admin Trip | ADMIN | Sửa chuyến | LC-13 |
| 28 | DELETE | `/api/admin/trips/{tripId}` | Admin Trip | ADMIN | Hủy mềm chuyến | LC-14 |
| 29 | GET | `/api/admin/bookings` | Admin Booking | ADMIN | Danh sách Booking toàn hệ thống | LC-20 |
| 30 | POST | `/api/admin/bookings/{id}/refund` | Admin Booking | ADMIN | Đánh dấu đã hoàn tiền | LC-22 |
| 31 | GET | `/api/admin/locations` | Admin Location | ADMIN | Danh sách Location | LC-12 |
| 32 | POST | `/api/admin/locations` | Admin Location | ADMIN | Tạo Location | LC-12 |
| 33 | PUT | `/api/admin/locations/{locationId}` | Admin Location | ADMIN | Sửa Location | LC-12 |
| 34 | GET | `/api/admin/operators` | Admin Operator | ADMIN | Danh sách nhà xe | LC-11 |
| 35 | POST | `/api/admin/operators` | Admin Operator | ADMIN | Tạo nhà xe | LC-11 |
| 36 | PUT | `/api/admin/operators/{operatorId}` | Admin Operator | ADMIN | Sửa nhà xe | LC-11 |
| 37 | GET | `/api/admin/routes` | Admin Route | ADMIN | Danh sách tuyến | LC-12 |
| 38 | POST | `/api/admin/routes` | Admin Route | ADMIN | Tạo tuyến | LC-12 |
| 39 | PUT | `/api/admin/routes/{routeId}` | Admin Route | ADMIN | Sửa tuyến | LC-12 |
| 40 | GET | `/api/admin/vehicles` | Admin Vehicle | ADMIN | Danh sách phương tiện | LC-11 |
| 41 | POST | `/api/admin/vehicles` | Admin Vehicle | ADMIN | Tạo phương tiện | LC-11 |
| 42 | PUT | `/api/admin/vehicles/{vehicleId}` | Admin Vehicle | ADMIN | Sửa phương tiện | LC-11 |
| 43 | GET | `/api/admin/audit-logs` | Audit | ADMIN | Tra cứu sự kiện kiểm toán sau khi xác thực 2FA | LC-26 |
| 44 | GET | `/api/admin/dashboard/summary` | Admin Dashboard | ADMIN | Tổng số bản ghi danh mục và số chuyến, booking theo trạng thái | LC-27 |

## 5.3. Hợp đồng và quy tắc nghiệp vụ chính

### 5.3.1. Authentication

| API | Đầu vào / ý nghĩa | Thành công |
|---|---|---|
| `POST /api/auth/register` | `GUEST` gửi `fullName`, `email`, `password` và `phone`. Tài khoản mới có vai trò `USER` và cần xác minh email. | `202 Accepted` với cùng thông báo cho email mới và email đã đăng ký nếu dữ liệu hợp lệ. Phản hồi không chứa JWT hoặc OTP. Với email đã đăng ký, hệ thống không gửi mã mà gửi thư báo `REGISTRATION_NOTICE` (gợi ý dùng quên mật khẩu), tối đa một thư mỗi 24 giờ cho mỗi email để chống spam. |
| `POST /api/auth/login` | JSON gồm `email`, `password` và `totpCode` 6 số nếu `ADMIN` đã bật 2FA. Thiếu kích hoạt email hoặc mã 2FA trả `403 EMAIL_NOT_VERIFIED` hoặc `403 TOTP_REQUIRED` tương ứng. Mã TOTP sai trả `401`; sai 5 lần liên tiếp thì đăng nhập bằng TOTP bị khóa 1 giờ, trong thời gian đó mã đúng cũng trả `401` | `200`, JSON gồm `token`, `tokenType`, `expiresIn` (giây), `refreshExpiresIn`, `user`. Refresh token nằm trong `Set-Cookie` với `HttpOnly` và `SameSite=Strict`. Production bật `Secure` |
| `GET /api/auth/csrf` | Gọi từ cùng origin và lưu cookie CSRF do máy chủ cấp | `200`, JSON `{ "token": "…" }` dành cho header `X-XSRF-TOKEN`. Phản hồi có `Cache-Control: no-store` |
| `POST /api/auth/refresh` | Refresh cookie, CSRF cookie và header `X-XSRF-TOKEN`. Body rỗng | `200`, trả access JWT mới và xoay refresh cookie theo hạn phiên ban đầu. Trả `403` nếu CSRF thiếu hoặc sai, `401` nếu refresh token đã mất hiệu lực hoặc phiên `ADMIN` đã quá 30 phút không làm mới |
| `GET /api/auth/me` | JWT trong header | `200`, `CurrentUserResponse`: `id`, `fullName`, `email`, `phone`, `role`, `emailVerified`, `twoFactorEnabled` |
| `POST /api/auth/logout` | Nếu có refresh cookie, phải gửi cả CSRF cookie và `X-XSRF-TOKEN`, kể cả khi có Bearer JWT. Khi không có refresh cookie, có thể dùng Bearer JWT riêng. | `204`, xóa refresh cookie và thu hồi mọi phiên của tài khoản. Thiếu hoặc sai CSRF ở luồng cookie trả `403`. |
| `PUT /api/users/me/password` | JWT; `currentPassword`, `newPassword` | `204`; sai mật khẩu hiện tại trả `400`; tăng `token_version`, mọi token cũ (kể cả token đang dùng) trả `401`; giới hạn theo tài khoản như login |
| `POST /api/auth/forgot-password` | GUEST / USER / ADMIN · `email` | `202` với cùng thông điệp cho mọi email; tài khoản `ACTIVE` nhận mã 8 số, kể cả khi chưa xác minh email (hạn 10 phút, chờ 60 giây giữa hai lần gửi). Trong thời gian chờ vẫn trả `202` và giữ mã cũ. Giới hạn theo IP vẫn có thể trả `429` |
| `POST /api/auth/reset-password` | GUEST / USER / ADMIN · `email`, `code`, `newPassword` | `204`; mã sai/hết hạn/quá 5 lần trả `400 INVALID_VERIFICATION_CODE`; mã dùng một lần, tăng `token_version`. Đặt lại thành công cũng đánh dấu email đã xác minh và hủy mã xác minh email đang chờ, vì mã đến đúng hộp thư đã chứng minh quyền sở hữu email |
| `POST /api/auth/verify-email` | Bắt buộc `email`, `code` (chuỗi 8 chữ số, có thể bắt đầu bằng `0`), `password` (mật khẩu đã đặt khi đăng ký, 1–128 ký tự) | `204`, không có body |
| `POST /api/auth/resend-verification` | Bắt buộc `email` hợp lệ | `202`, thông báo chung, kể cả trong 60 giây chờ giữa hai lần gửi (khi đó không gửi mã mới). Giới hạn theo IP vẫn có thể trả `429` |
| `GET /api/auth/2fa` | ADMIN | `200`, `enabled` và `setupPending`; không bao giờ trả secret |
| `POST /api/auth/2fa/setup` | ADMIN. Cần `currentPassword`. Lần thiết lập đầu gửi thêm `setupCode` (24 ký tự hex do người vận hành cấp); khi thay thiết bị, gửi thêm `code` từ thiết bị hiện tại | `200`, `secret` và `otpauthUri` để thêm vào ứng dụng xác thực. Secret mới chỉ có hiệu lực sau khi xác nhận trong 10 phút |
| `POST /api/auth/2fa/enable` | ADMIN; `code` 6 số từ secret vừa thiết lập | `204`; thu hồi phiên cũ, xóa refresh cookie và yêu cầu đăng nhập lại bằng mật khẩu và mã mới |

**Ví dụ đăng ký:**

```http
POST /api/auth/register
Content-Type: application/json
```

```json
{
  "fullName": "Nguyen Van A",
  "email": "a@example.com",
  "password": "BusTrip2026!",
  "phone": "0901234567"
}
```

**Ví dụ xác minh OTP:**

```json
{
  "email": "a@example.com",
  "code": "012345"
}
```

**Các quy tắc đã mô tả trong thiết kế triển khai:**

- Đăng ký tạo tài khoản `USER`/`ACTIVE`, `emailVerified=false`; sau xác minh mới có thể đăng nhập. Tài khoản chưa xác minh sau 7 ngày bị xóa tự động; nếu ai đó đăng ký trước bằng email của người khác, chủ email giành lại tài khoản qua `forgot-password` và mật khẩu của người đăng ký trước mất hiệu lực. `verify-email` yêu cầu cả mã và mật khẩu đã đăng ký, nên chủ email không vô tình kích hoạt tài khoản mang mật khẩu của người khác. Sai mã hoặc sai mật khẩu đều trả `400 INVALID_VERIFICATION_CODE` và tính vào 5 lần sai của mã; mật khẩu được kiểm tra bằng BCrypt ngoài transaction. Tài khoản đăng ký không được tự chọn role, trạng thái hoặc `emailVerified`. Email được trim/lowercase, tối đa 100 ký tự (phần trước `@` tối đa 64); họ tên sau trim phải có 1–100 ký tự, không chứa ký tự điều khiển; điện thoại Việt Nam được chuẩn hóa `+84` thành `0`.
- OTP và mã đặt lại dài 8 chữ số, dùng một lần, hiệu lực 10 phút kể từ lúc tiếp nhận yêu cầu, tối đa 5 lần nhập sai mỗi mã. Hệ thống lưu HMAC digest để xác minh; email chờ gửi được mã hóa trong hàng đợi `notification_jobs`.
- Đăng ký, gửi lại mã và quên mật khẩu ghi challenge cùng job email trong một transaction. Worker gửi sau commit và thử lại khi SMTP tạm lỗi. Mã mới có hiệu lực ngay và làm mã cũ hết hiệu lực. Gửi lại cách ít nhất 60 giây và trả phản hồi chung để hạn chế dò tìm tài khoản.
- `BCryptPasswordHasher` băm SHA-256 trước BCrypt (`$sha256-bcrypt$`). Phản hồi JSON không chứa hash. `AuthInputPolicy` yêu cầu mật khẩu mới dài 12–128 điểm mã Unicode, không có quy tắc thành phần và không thuộc danh sách khoảng 10.000 mật khẩu phổ biến (`common-passwords.txt`, nạp một lần vào bộ nhớ); login chỉ yêu cầu mật khẩu không rỗng, tối đa 128 ký tự. JWT chỉ được cấp khi đăng nhập thành công.
- Bộ lọc bảo mật xác minh JWT. Quyền, tình trạng tài khoản và `token_version` được kiểm tra theo dữ liệu hiện hành. Access token mặc định sống 15 phút (`JWT_EXPIRATION_MS`). Phiên `USER` mặc định kéo dài 7 ngày kể từ khi đăng nhập (`JWT_REFRESH_EXPIRATION_MS`). Phiên `ADMIN` kéo dài tối đa 12 giờ kể từ khi đăng nhập (`AUTH_ADMIN_SESSION_ABSOLUTE`) và kết thúc nếu không làm mới trong 30 phút (`AUTH_ADMIN_SESSION_IDLE`), tính từ lần cấp refresh token gần nhất. `refreshExpiresIn` cho biết thời gian còn lại đến hạn tuyệt đối. Dùng lại token đã xoay vòng, còn hạn và thuộc phiên bản hiện hành của tài khoản hợp lệ sẽ [thu hồi mọi phiên](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences).
- Đăng nhập kiểm tra mật khẩu bên ngoài transaction, rồi khóa tài khoản để đối chiếu lại trạng thái và cấp phiên; nếu trạng thái bảo mật vừa đổi, đăng nhập bị từ chối bằng `401`.
- Mã TOTP được kiểm tra dưới cùng khóa dòng tài khoản. Mỗi lần sai được commit trước khi trả `401`; sai 5 lần liên tiếp thì khóa đăng nhập bằng TOTP 1 giờ và ghi `auth.totp_locked`. Nhập đúng đặt lại bộ đếm. Thiếu mã vẫn trả `403 TOTP_REQUIRED` để giao diện hiển thị ô nhập mã. `deploy/admin-account.sql` (`recover`) gỡ khóa.
- Theo IP, mỗi endpoint có bộ đếm riêng trong 60 giây. Mặc định `register`, `resend-verification` và `forgot-password` cho phép 5 lượt mỗi endpoint, `login` 10 lượt, `verify-email`, `reset-password` và `refresh` 20 lượt mỗi endpoint.
- Theo tài khoản, `login` và `PUT /api/users/me/password` có bộ đếm riêng. `2fa/setup` và `2fa/enable` dùng chung một bộ đếm. Mặc định mỗi bộ đếm cho phép 5 lượt trong 60 giây.
- Đăng ký, xác minh email, đăng nhập, đổi hoặc đặt lại mật khẩu và thiết lập 2FA cùng dùng [giới hạn BCrypt](adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt). Khi hàng đợi đầy hoặc hết thời gian chờ, API trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Yêu cầu đã qua bước kiểm tra tần suất vẫn tính vào hạn mức.
- Mười API trên trả `429 RATE_LIMITED` khi vượt giới hạn. Nếu dùng Redis để chia sẻ bộ đếm giữa các instance (`AUTH_RATE_LIMIT_BACKEND=redis`) và Redis gặp lỗi, API trả `503 SERVICE_UNAVAILABLE`. Cả hai phản hồi có `Retry-After`. Bộ giới hạn này không áp dụng cho `logout` và các yêu cầu `GET`.

### 5.3.2. User Profile, Booking History
| API | Ý nghĩa | Quy tắc chính |
|---|---|---|
| `GET /api/users/me` | Xem profile | `200 UserResponse` của JWT hiện tại; không nhận userId từ client |
| `PUT /api/users/me` | Sửa profile | Bắt buộc `fullName`, `phone` theo validation xác thực; trả `200 UserResponse`; không cho tự sửa email, role, password hoặc trạng thái |
| `GET /api/users/me/bookings` | Lịch sử Booking cá nhân | Chỉ USER được đọc danh sách Booking của mình; ADMIN bị từ chối |

Lịch sử cá nhân và danh sách booking quản trị nhận `page` (mặc định 0), `size` (mặc định 20, tối đa 100) và trả mảng JSON, sắp xếp theo thời điểm đặt mới nhất rồi theo ID giảm dần. Lịch sử cá nhân nhận thêm bộ lọc `status` (tùy chọn).

Mỗi vé trong lịch sử cá nhân giữ `tripId` và bổ sung `trip` gồm `origin`, `destination`, `departureTime` và `operatorName`. Đây là thông tin chuyến hiện tại. Giao diện hiển thị cả trang bằng một yêu cầu và dùng `tripId` khi thiếu thông tin chuyến.

Năm danh sách phân trang (`GET /api/trips`, `GET /api/admin/trips`, `GET /api/users/me/bookings`, `GET /api/admin/bookings`, `GET /api/admin/audit-logs`) trả kèm header `X-Page`, `X-Page-Size`, `X-Total-Count`, `X-Total-Pages`; CORS expose các header này.

```json
{
  "fullName": "Nguyen Van B",
  "phone": "0912345678"
}
```

### 5.3.3. Public Location và Public Trip

| API | Bộ lọc / tham số | Ý nghĩa |
|---|---|---|
| `GET /api/locations` | `q` và header `If-None-Match` (tùy chọn) | Danh sách công khai dùng bản sao trong bộ nhớ khi `q` trống. Truy vấn có từ khóa đọc trực tiếp PostgreSQL |
| `GET /api/trips` | `originId`, `destinationId`, `departureDate`, `page`, `size`, `compact` | Trả mảng chuyến `SCHEDULED` vẫn còn ghế và chưa khởi hành, sắp xếp theo giờ đi rồi ID. `departureDate` phải nằm trong khoảng từ hôm qua đến một năm sau (giờ Việt Nam), ngoài khoảng trả `400 VALIDATION_ERROR` |
| `GET /api/trips/{tripId}` | `tripId` | Chi tiết một chuyến xe |

- **Địa điểm** — Phản hồi `200` kèm `ETag` và `Cache-Control: no-cache, private`. Client có thể gửi lại ETag qua `If-None-Match` cho cùng URL. Khi nội dung còn khớp, API trả `304 Not Modified` không có thân phản hồi. Khi nội dung đổi, API trả `200` kèm danh sách và ETag mới.
- **Tìm chuyến** — Các lượt tìm đồng thời không có bộ lọc, cùng trang và kích thước trang có thể dùng chung kết quả. Nếu chờ quá thời hạn, API trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Client có thể thử lại sau 1 giây.

Ví dụ:

```http
GET /api/trips?originId=1&destinationId=2&departureDate=2026-11-10
```

Ngày có dạng `YYYY-MM-DD` theo giờ Việt Nam. Phân trang mặc định `page=0&size=20`, với `size` từ 1 đến 100. Kết quả tăng dần theo giờ khởi hành rồi đến ID. [Quy tắc phân trang](adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến) giữ tổng chính xác kể cả khi yêu cầu vượt trang cuối.

| Tham số | Phản hồi theo [OpenAPI](openapi.json) |
|---|---|
| Mặc định hoặc `compact=false` | `TripView` gồm thông tin chi tiết của tuyến và xe. |
| `compact=true` | `TripListItem` cho danh sách tìm chuyến của GUEST và USER. Giữ các trường hiển thị ở cấp gốc, bỏ `route`, `vehicle`, `routeId` và `vehicleId`. |

Hai chế độ dùng cùng bộ lọc, thứ tự và header phân trang. `GET /api/trips/{tripId}` và API quản trị vẫn trả về `TripView`.

### 5.3.4. Booking

| API | Ý nghĩa | Quy tắc chính |
|---|---|---|
| `POST /api/bookings` | Giữ ghế | Chỉ USER. Trip phải là `SCHEDULED`, chưa khởi hành và còn đủ ghế. Mỗi tài khoản được giữ và đặt tối đa 10 ghế (tổng số ghế của booking `HELD` và `CONFIRMED`) trên một chuyến. Booking lưu giá hiện hành, trạng thái `HELD`, `holdExpiresAt` = thời điểm đặt + 10 phút (`booking.hold-minutes`), và giảm ghế trong cùng transaction. |
| `GET /api/bookings/{bookingId}` | Xem chi tiết | USER chỉ xem Booking của mình; Booking của tài khoản khác trả `404` như Booking không tồn tại. ADMIN có thể xem Booking khác |
| `POST /api/bookings/{bookingId}/confirm` | Xác nhận | USER sở hữu vé hoặc ADMIN đã xác thực 2FA. Booking `HELD` còn hạn và chuyến vẫn `SCHEDULED`, chưa khởi hành → `200` với `CONFIRMED`, `holdExpiresAt = null`. Xác nhận lại Booking đã `CONFIRMED` trả nguyên trạng. Hết hạn giữ (kể cả khi job chưa chạy) trả `409 HOLD_EXPIRED`; trạng thái khác trả `400 BUSINESS_ERROR`. |
| `DELETE /api/bookings/{bookingId}` | Hủy đặt vé | Chỉ hủy vé `HELD` hoặc `CONFIRMED` trên chuyến `SCHEDULED` chưa khởi hành. Chủ vé phải hủy trước hạn đã chốt khi giữ chỗ, mặc định còn hơn 30 phút trước giờ đi. ADMIN có thể hủy đến trước giờ đi. |

Ví dụ tạo Booking:

```http
POST /api/bookings
Content-Type: application/json
Authorization: Bearer <token>
Idempotency-Key: 90cc8547268d49aa8e40df82d39157a3
```

```json
{
  "tripId": 5,
  "passengerName": "Nguyen Van A",
  "passengerPhone": "0901234567",
  "quantity": 2
}
```

Tạo thành công trả `201 Created` với booking `HELD` (các trường `id`, `bookingCode`, `tripId`, `passengerName`, `passengerPhone`, `quantity`, `unitPrice`, `totalAmount`, `status`, `bookedAt`, `holdExpiresAt`). Client phải gọi `POST /api/bookings/{bookingId}/confirm` trước `holdExpiresAt`; job chạy mỗi 15 giây (`booking.hold-expiry-interval-ms`) chuyển hold quá hạn sang `EXPIRED` và trả ghế cho chuyến. Tên hành khách sau chuẩn hóa dài 1–100 ký tự, điện thoại theo định dạng Việt Nam và số vé là số nguyên dương.

Mã chống đặt trùng theo [BR-16](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules) được gửi qua header tùy chọn `Idempotency-Key`, dài 1–128 ký tự ASCII hiển thị và có hiệu lực 24 giờ theo từng tài khoản. Khi thử lại cùng nội dung đã chuẩn hóa, API trả `201` với vé đã tạo ban đầu, kèm trạng thái hiện tại của vé (ví dụ `CANCELLED` nếu vé đã bị hủy sau đó). Dùng lại cùng key với nội dung khác trả `409 IDEMPOTENCY_CONFLICT`.

**Giới hạn giữ ghế trên mỗi JVM**

- Tối đa 8 giao dịch giữ ghế, trong đó tối đa 2 giao dịch trên cùng chuyến. Nhóm đã phải chờ lấy suất theo chuyến sử dụng tối đa 6 suất giao dịch.
- Trong 168 chỗ chờ chung, tối đa 160 yêu cầu được chờ ở bước lấy suất theo chuyến, tính trên tất cả các chuyến. Tổng thời gian chờ trước giao dịch tối đa 2.000 ms (`BOOKING_ADMISSION_WAIT_MS`). Sau khi lấy suất theo chuyến, các bước chờ suất giao dịch chung chỉ được dùng phần thời gian còn lại, tối đa 500 ms (`BOOKING_GLOBAL_WAIT_MS`).
- Khi quá tải hoặc hết hạn chờ khóa DB, API trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Nếu client hết hạn chờ phản hồi, giao dịch có thể đã commit. Trong cả hai trường hợp, thử lại với cùng `Idempotency-Key` và nội dung. Xem [hai phép kiểm tra riêng](../load-tests/ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập).
- Mỗi tài khoản chỉ có tối đa 2 yêu cầu giữ chỗ, xác nhận hoặc hủy vé đang xử lý trên mỗi instance (`BOOKING_MAX_IN_FLIGHT_PER_USER`); yêu cầu thứ ba bị từ chối ngay bằng cùng mã `503` và `Retry-After`, không chiếm chỗ chờ chung.
- Body đặt vé có trường lạ trả `400 INVALID_REQUEST`.

**Tác động đến số ghế.** Khi giữ chỗ, PostgreSQL trừ ghế và trả giá bằng `UPDATE … RETURNING` trong cùng giao dịch tạo vé. Không đủ ghế trả `409 INSUFFICIENT_SEATS`. Chuyến không nhận đặt trả `400 BUSINESS_ERROR`.

Khi xác nhận hoặc hủy vé, hệ thống khóa chuyến trước rồi khóa vé.

- **Xác nhận** chuyển `HELD` sang `CONFIRMED` và xóa hạn giữ. Số ghế trống giữ nguyên. Nếu đã hết hạn, API trả `409 HOLD_EXPIRED` ngay cả khi tác vụ nền chưa trả ghế.
- **Hủy** chuyển vé hợp lệ sang `CANCELLED` và trả ghế đúng một lần. Người có quyền hủy lại vé đã hủy nhận `200` với trạng thái `CANCELLED`. Hủy vé `EXPIRED`, `REFUND_PENDING`, `REFUNDED` hoặc hoàn ghế vượt sức chứa trả `400 BUSINESS_ERROR`.

### 5.3.5. Admin Trip và Booking

| API | Tham số / dữ liệu | Quy tắc chính |
|---|---|---|
| `GET /api/admin/dashboard/summary` | Không có | `catalogue` gồm số địa điểm, nhà xe, tuyến, phương tiện. `trips` và `bookings` chứa số lượng theo từng trạng thái, kể cả trạng thái có 0 bản ghi. |
| `GET /api/admin/trips` | `routeId`, `status`, `departureDate`, `page`, `size` (tùy chọn) | Mặc định trang 0, 20 chuyến, tối đa 100. Sắp xếp tăng theo giờ khởi hành rồi ID. Các header phân trang phản ánh bộ lọc hiện tại. |
| `POST /api/admin/trips` | `routeId`, `vehicleId`, `departureTime`, `arrivalTime`, `price` | Tạo `SCHEDULED`; sức chứa và số ghế ban đầu chép từ xe; trả `201`, header `Location: /api/trips/{tripId}` |
| `PUT /api/admin/trips/{tripId}` | Các trường Trip tương ứng | Chỉ cập nhật chuyến `SCHEDULED`; áp dụng kiểm tra đổi xe/sức chứa |
| `DELETE /api/admin/trips/{tripId}` | `tripId` | Hủy mềm Trip; không xóa DB record |
| `GET /api/admin/audit-logs` | `action`, `outcome`, `actorId`, `subjectType`, `subjectId`, `requestId`, `from`, `to`, `page`, `size` | Lọc theo `from <= occurred_at < to` với từng mốc tùy chọn (ISO 8601 có múi giờ). Các trường khác so khớp chính xác. Mới nhất trước, thứ tự `occurred_at DESC, id DESC`. [Ví dụ và trường trả về](#nhật-ký-kiểm-toán) |
| `GET /api/admin/bookings` | `userId`, `tripId`, `status`, `page`, `size` (tùy chọn) | Xem danh sách booking toàn hệ thống theo trang; lọc `status=REFUND_PENDING` để xem vé chờ hoàn tiền |
| `POST /api/admin/bookings/{id}/refund` | `id` | Đánh dấu vé `REFUND_PENDING` là `REFUNDED` sau khi đã hoàn tiền thủ công; trạng thái khác trả `400 BUSINESS_ERROR` |

Ví dụ tạo/cập nhật Trip:

```json
{
  "routeId": 1,
  "vehicleId": 1,
  "departureTime": "2026-11-10T08:00:00",
  "arrivalTime": "2026-11-10T11:00:00",
  "price": 150000
}
```

- Route và Vehicle phải tồn tại và đang hoạt động. Giờ đi phải nằm trong tương lai, giờ đến sau giờ đi. Hai chuyến trên cùng một xe có thể nối tiếp nhưng không được chồng giờ. Chuyến đã hủy được loại khỏi kiểm tra lịch.
- Chuyến có ghế đã được đặt (booking `CONFIRMED` hoặc `HELD`) giữ nguyên tuyến và giờ đi/đến. Vé quá hạn vẫn chiếm ghế khi còn ở trạng thái `HELD` cho đến khi giao dịch giải phóng ghế hoàn tất. Có thể đổi xe nếu đủ sức chứa hoặc đổi giá cho lượt đặt sau. Các booking đã tạo giữ nguyên đơn giá.
- Chỉ hủy chuyến còn `SCHEDULED` và chưa tới giờ đi; trạng thái khác trả `409 TRIP_CONFLICT`. Hủy lặp chuyến đã `CANCELLED` trả lại trạng thái hiện tại.
- Khi hủy, mọi booking `CONFIRMED` chuyển sang `REFUND_PENDING`, mọi booking `HELD` chuyển sang `CANCELLED` trong cùng transaction và ghế được trả lại. Mỗi booking vừa chuyển sang `REFUND_PENDING` có một job email `TRIP_CANCELLED` trong `notification_jobs`. Worker gửi sau commit và xử lý lỗi theo [ADR-005](adr/ADR-005-use-transactional-email-outbox.md). `USER` không tự hủy được vé `REFUND_PENDING`.
- Job chuyển chuyến từ `SCHEDULED` sang `IN_PROGRESS` khi đến giờ đi và sang `COMPLETED` khi đến giờ đến. Nếu job chạy trễ, chuyến đã qua giờ đến được chuyển thẳng sang `COMPLETED`.
- **Không có** API riêng cho `ADMIN` xem booking theo ID hoặc sửa tùy ý trạng thái Booking: dùng `GET /api/bookings/{bookingId}` và `DELETE /api/bookings/{bookingId}` có sẵn, để không bypass nghiệp vụ hoàn ghế.
- Chưa có cổng thanh toán: hệ thống chỉ ghi nhận khoản cần hoàn (`total_amount`), `ADMIN` thực hiện chuyển tiền thủ công.
- Tạo, sửa, hủy chuyến, hủy booking do `ADMIN` thực hiện và đánh dấu hoàn tiền đều được ghi vào nhật ký kiểm toán trong cùng transaction.

#### Nhật ký kiểm toán

Ví dụ để xem mọi sự kiện ngày 13/12/2026 theo giờ Việt Nam, nhập từ 00:00 ngày 13/12 đến trước 00:00 ngày 14/12. API tương ứng là `GET /api/admin/audit-logs?from=2026-12-12T17:00:00Z&to=2026-12-13T17:00:00Z`. API nhận từng mốc độc lập theo ISO 8601 có múi giờ, bao gồm `from` và loại trừ `to`. Khi dùng độ lệch dương trong URL, mã hóa dấu `+` thành `%2B`. Sai định dạng hoặc `from >= to` trả về HTTP 400.

`ADMIN` đã đăng nhập với 2FA có thể gọi `GET /api/admin/audit-logs?action=admin.role_granted&outcome=SUCCEEDED&page=0&size=20` bằng Bearer token. `GUEST` nhận `401`. `USER` và `ADMIN` chưa hoàn tất 2FA nhận `403`.

Mỗi sự kiện trả về `eventId`, `occurredAt`, `action`, `outcome`, `actorId`, `subjectType`, `subjectId`, `requestId` và hai trường metadata được phép là `reason`, `changeRef`. Dùng `requestId` để đối chiếu HTTP hoặc cặp `subjectType` và `subjectId` để xem lịch sử đối tượng. Mặc định trang 0, 20 dòng, tối đa 100 dòng mỗi trang. API chỉ đọc và phản hồi đặt `Cache-Control: no-store`.

Xem [hướng dẫn tra cứu trên giao diện và bằng SQL](07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán).

### 5.3.6. Admin Location

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/locations` | Tùy chọn `q`; tìm trên tên/tỉnh/địa chỉ |
| `POST /api/admin/locations` | Tạo mới với `name`, `province`, `address`; trả `201` |
| `PUT /api/admin/locations/{locationId}` | Cập nhật đầy đủ `name`, `province`, `address` |

Chuỗi được trim/gộp khoảng trắng, bộ ba `(name, province, address)` là duy nhất không phân biệt hoa/thường. Location đã có Route tham chiếu vẫn giữ nguyên ID khi sửa. Không có DELETE Location hoặc status ACTIVE/INACTIVE cho Location.

### 5.3.7. Admin Operator

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/operators` | Tùy chọn `q`, `status` |
| `POST /api/admin/operators` | Tạo với `name`, `address`, `phone`, `email`; trạng thái mặc định `ACTIVE`; trả `201` |
| `PUT /api/admin/operators/{operatorId}` | Cập nhật đầy đủ dữ liệu và `status` |

Tên/email không được trùng theo các quy tắc chuẩn hóa; email lưu lowercase, phone được chuẩn hóa theo chính sách đầu vào. Không cho vô hiệu hóa nhà xe khi còn phương tiện/chuyến đang khai thác trái quy tắc nghiệp vụ (`409 OPERATOR_IN_USE`). Không có DELETE Operator.

### 5.3.8. Admin Route

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/routes` | Tùy chọn `originId`, `destinationId`, `status` |
| `POST /api/admin/routes` | `originId`, `destinationId`, `estimatedDurationMinutes`; khởi tạo `ACTIVE`; trả `201` |
| `PUT /api/admin/routes/{routeId}` | Các trường tương ứng và `status` |

Cặp tuyến **có hướng** `(originId, destinationId)` là duy nhất; chiều ngược lại là tuyến khác. Route đã có Trip không được đổi điểm đầu/cuối; không được vô hiệu hóa khi còn Trip đang vận hành. Không có DELETE Route.

### 5.3.9. Admin Vehicle

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/vehicles` | Tùy chọn `q`, `operatorId`, `status` |
| `POST /api/admin/vehicles` | `operatorId`, `licensePlate`, `vehicleType`, `seatCapacity`; khởi tạo `ACTIVE`; trả `201` |
| `PUT /api/admin/vehicles/{vehicleId}` | Các trường tương ứng và `status` |

Biển số được chuẩn hóa, là duy nhất; sức chứa phải hợp lệ. Khi Vehicle đã có Trip, không thể tùy ý đổi định danh (Operator/biển số/loại xe); việc thay sức chứa hoặc trạng thái phải kiểm tra Trip đang vận hành. Không có DELETE Vehicle.

## 5.4. Phân quyền, bảo mật và xử lý lỗi

### Ma trận quyền tổng quát

`ADMIN` có thể thiết lập 2FA ngay sau khi đăng nhập. Quyền quản trị danh mục, chuyến, booking và tra cứu nhật ký kiểm toán chỉ có hiệu lực sau khi bật 2FA và đăng nhập lại với TOTP.

| Nhóm thao tác | GUEST | USER | ADMIN |
|---|:---:|:---:|:---:|
| Đăng ký, đăng nhập, xác minh email, gửi lại OTP, quên/đặt lại mật khẩu | ✓ | ✓ | ✓ |
| Xem địa điểm, tìm và xem chuyến, lấy mã CSRF | ✓ | ✓ | ✓ |
| Xem/cập nhật profile, đổi mật khẩu, làm mới phiên, đăng xuất | – | ✓ | ✓ |
| Xem trạng thái, thiết lập, thay thiết bị và bật TOTP | – | – | ✓ |
| Tạo Booking, xem lịch sử của chính mình | – | ✓ | – |
| Xem/xác nhận/hủy Booking của chính mình | – | ✓ | ✓ |
| Xem/xác nhận/hủy Booking của người khác | – | – | ✓ |
| Quản trị danh mục, chuyến và vé, xem Dashboard và tra cứu nhật ký kiểm toán | – | – | ✓ |

`USER` không được xem hoặc hủy Booking của người khác chỉ bằng cách đổi `bookingId`. Vai trò không đổi được qua API. Quy tắc theo method và path nằm ở `SecurityConfig`; quyền sở hữu booking được kiểm tra trong service.

### Error response

Ứng dụng sử dụng một định dạng JSON lỗi chung `ErrorResponse` (do `GlobalExceptionHandler` và các security handler tạo; mỗi exception tự mang status và mã lỗi, `ErrorContractTest` cố định chúng): `timestamp` là `OffsetDateTime` giờ Việt Nam (`+07:00`), `status`, `error` (mã lỗi), `message`, `path`, và `details` (map trường → thông báo, chỉ có khi không rỗng, ví dụ với `VALIDATION_ERROR`).

```json
{
  "timestamp": "2026-10-28T07:00:00+07:00",
  "status": 409,
  "error": "INSUFFICIENT_SEATS",
  "message": "Not enough available seats",
  "path": "/api/bookings"
}
```

| HTTP | Tình huống |
|---:|---|
| 400 | `VALIDATION_ERROR` khi request/validation sai (kèm `details`), `INVALID_REQUEST` khi body/enum/thời gian không đọc được, ngày vượt miền giá trị hoặc body đặt vé có trường lạ; `INVALID_VERIFICATION_CODE` khi OTP/mã đặt lại sai; `BUSINESS_ERROR` khi đặt Trip không `SCHEDULED`, xác nhận/hủy Booking sai trạng thái hoặc không thể hoàn ghế |
| 401 | `UNAUTHORIZED`: thiếu/không hợp lệ JWT; thông tin đăng nhập không hợp lệ (kèm `WWW-Authenticate: Bearer`) |
| 403 | `FORBIDDEN`: không đủ vai trò hoặc thiếu hay sai CSRF khi dùng cookie; `EMAIL_NOT_VERIFIED`: đúng mật khẩu nhưng tài khoản chưa xác minh email; `TOTP_REQUIRED`: đúng mật khẩu nhưng cần mã 2FA 6 số |
| 404 | `NOT_FOUND`: tài nguyên không tồn tại, hoặc Booking thuộc tài khoản khác (trước đây trả `403`) |
| 409 | Trùng dữ liệu danh mục (`LOCATION_ALREADY_EXISTS`, `OPERATOR_ALREADY_EXISTS`, `ROUTE_ALREADY_EXISTS`, `VEHICLE_ALREADY_EXISTS`), xung đột danh mục (`OPERATOR_IN_USE`, `ROUTE_IN_USE`, `VEHICLE_IN_USE`, `ROUTE_ENDPOINTS_LOCKED`, `VEHICLE_IDENTITY_LOCKED`, `OPERATOR_INACTIVE`), `TRIP_CONFLICT` khi sửa hoặc hủy chuyến trái điều kiện, `INSUFFICIENT_SEATS` khi thiếu ghế, `HOLD_EXPIRED` khi xác nhận vé hết hạn hoặc `IDEMPOTENCY_CONFLICT` khi dùng lại khóa với nội dung khác |
| 429 | `RATE_LIMITED`: vượt rate limit xác thực; có `Retry-After`. Thời gian chờ gửi lại OTP không còn trả `429` mà trả `202` |
| 503 | `SERVICE_UNAVAILABLE` (có `Retry-After: 1`): quá tải đặt vé hoặc xử lý mật khẩu, một tài khoản đã có 2 yêu cầu giữ, xác nhận, hủy vé đang xử lý, DB tạm lỗi/hết thời gian chờ khóa, Redis rate limit không khả dụng; `EMAIL_DELIVERY_UNAVAILABLE`: chỉ khi tắt hàng đợi email (`auth.email-outbox.enabled=false`) và SMTP lỗi lúc gửi OTP hoặc mã đặt lại |

Kết quả lỗi phải được chuẩn hóa bởi exception/security boundary, không để lộ password hash, OTP, JWT hoặc thông tin nội bộ vào response. CORS chỉ cho phép origin theo cấu hình hiện tại; thông số triển khai kiểm tra tại `SecurityConfig`.

## 5.5. OpenAPI, Swagger

Swagger UI và JSON OpenAPI phụ thuộc profile/cấu hình đang bật (mặc định bật ở `dev`/`test`, tắt ở profile khác trừ khi `API_DOCS_ENABLED=true`). Bản [`openapi.json`](openapi.json) có đủ 44 operation khớp controller, không còn `/error`. Bản xuất dùng đường dẫn tương đối, không gắn địa chỉ máy chạy kiểm thử. [OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) [đối chiếu bản trong repo với Springdoc](#đồng-bộ-openapi), kiểm tra quyền truy cập phiên, phản hồi giới hạn tần suất và các trường bắt buộc của [phản hồi xác thực](#531-authentication).

Các lỗi dùng schema `ErrorResponse`. Khi đọc đặc tả, tra các phản hồi dùng chung qua `$ref` trong `components.responses`.

| Phạm vi | Phản hồi cần phân biệt |
|---|---|
| 20 API `/api/admin/**` | `401` khi thiếu hoặc sai access token, `403` khi thiếu quyền ADMIN đã xác thực 2FA. |
| `/api/auth/2fa/**` | Cần vai trò ADMIN. Người chưa bật 2FA vẫn được thiết lập lần đầu theo mục 5.3. |
| Tra cứu, xác nhận và hủy vé | `403` khi thiếu quyền theo vai trò. Với USER, vé của tài khoản khác và vé không tồn tại cùng trả `404`. |
| Ghi danh mục và quản trị chuyến | `400` khi đầu vào không hợp lệ, `404` khi thiếu tài nguyên được tham chiếu, `409` khi xung đột nghiệp vụ. Xem từng operation để biết mã áp dụng. |

Trong OpenAPI, `refreshCookie`, `csrfCookie` và `csrfHeader` nằm trong cùng một nhóm bắt buộc. `refresh` chỉ chấp nhận nhóm này. `logout` còn chấp nhận `bearerAuth` riêng khi không có refresh cookie. Bản xuất từ profile `test` dùng `busbooking-refresh` và `busbooking-csrf`. Khi bật cookie `Secure`, tên tương ứng là `__Host-busbooking-refresh` và `__Host-busbooking-csrf`. Header luôn là `X-XSRF-TOKEN`.

| API | Schema `200` và các trường bắt buộc | Lưu ý cho client |
|---|---|---|
| `POST /api/auth/login` và `POST /api/auth/refresh` | `LoginResponse` gồm `token`, `tokenType`, `expiresIn`, `refreshExpiresIn` và `user` | Đọc access JWT từ `token`. Refresh token chỉ nằm trong cookie `HttpOnly` do `Set-Cookie` cấp hoặc xoay. `refreshExpiresIn` là số giây còn lại của phiên. |
| `GET /api/auth/csrf` | `CsrfResponse` gồm `token` | Gọi không cần tham số. Dùng giá trị trả về cho header `X-XSRF-TOKEN`. |
| `POST /api/auth/2fa/setup` | `TotpSetupResponse` gồm `secret` và `otpauthUri` | Yêu cầu phải có `currentPassword`. Lần thiết lập đầu gửi thêm `setupCode`; khi đổi thiết bị, gửi thêm `code` của thiết bị cũ. Mã thiết lập sai, thiếu hoặc hết hạn trả `400 INVALID_VERIFICATION_CODE`. |

| Môi trường phát triển | Swagger UI | OpenAPI JSON |
|---|---|---|
| Docker Compose mặc định | `http://localhost:8086/swagger-ui/index.html` | `http://localhost:8086/v3/api-docs` |
| IDE với cổng mặc định | `http://localhost:8085/swagger-ui/index.html` | `http://localhost:8085/v3/api-docs` |

### Đồng bộ OpenAPI

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) lấy đặc tả từ `/v3/api-docs` qua MockMvc với profile `test`, ghi `target/openapi.actual.json` và so sánh với [bản trong repo](openapi.json). CI chạy kiểm tra này trong `mvn verify`. Phép so sánh bỏ qua `servers` ở cấp gốc và thứ tự khóa trong object JSON, giữ nguyên thứ tự phần tử trong mảng.

Để kiểm tra riêng, chuẩn bị [DB kiểm thử](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động) rồi chạy từ thư mục gốc.

```powershell
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

Nếu test báo `OpenAPI drift`, đối chiếu thay đổi với hợp đồng API. Khi thay đổi là chủ đích, dùng Python 3 để định dạng lại bản vừa sinh, kiểm tra diff rồi chạy lại test. Đưa bản JSON vào cùng commit với mã nguồn.

```powershell
@"
import json
from pathlib import Path

spec = json.loads(Path("target/openapi.actual.json").read_text(encoding="utf-8"))
Path("docs-improvement/openapi.json").write_text(
    json.dumps(spec, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
"@ | python -
git diff -- docs-improvement/openapi.json
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

## 5.6. Cập nhật client

Các thay đổi dưới đây dành cho client chuyển từ phiên bản cũ. [Danh sách API hiện hành](#52-danh-sách-các-api-đã-triển-khai) là nguồn đối chiếu method và path.

| Luồng | Điều chỉnh cần thiết |
|---|---|
| Đăng ký | Đọc `202 Accepted` và `MessageResponse` cho cả email mới lẫn email đã tồn tại. Bỏ nhánh chờ `201 UserResponse` hoặc `409` do trùng email. |
| Đăng nhập | Xử lý `403 EMAIL_NOT_VERIFIED` và `403 TOTP_REQUIRED`. Với `ADMIN` đã bật 2FA, gửi `totpCode`. Đọc `refreshExpiresIn` và để trình duyệt nhận cookie. |
| Refresh và logout | Xóa refresh token cũ khỏi bộ nhớ phía client. Dùng [cookie và CSRF](adr/ADR-011-secure-browser-sessions.md) theo [client dùng chung](../frontend/shared/api.js). |
| Giữ ghế | Khi `POST /api/bookings` trả `HELD`, hiển thị hạn `holdExpiresAt` dựa trên header `Date`. Gọi `POST /api/bookings/{bookingId}/confirm` trước hạn. |
| Hoàn tiền | Sau khi xử lý hoàn tiền bên ngoài, `ADMIN` gọi `POST /api/admin/bookings/{id}/refund` cho vé `REFUND_PENDING`. |
| Phân trang | Đọc [bốn header phân trang](#532-user-profile-booking-history) cho tìm chuyến, lịch sử vé, chuyến quản trị (`GET /api/admin/trips`), booking quản trị và nhật ký kiểm toán. Mặc định `page=0`, `size=20`, tối đa 100 bản ghi mỗi trang. |
| Quyền và 2FA | Bỏ hai lời gọi đã bị gỡ là `PUT /api/admin/users/{userId}/role` và `POST /api/auth/2fa/disable`. Dùng [quy trình cấp quyền, thay hoặc khôi phục thiết bị](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). |

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 06 · Tổ chức mã nguồn](06-code-organization.md)
