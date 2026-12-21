# 5. Thiết kế API

- [5.1. Quy ước chung](#51-quy-ước-chung)
- [5.2. Danh sách các API đã triển khai](#52-danh-sách-các-api-đã-triển-khai)
- [5.3. Hợp đồng và quy tắc nghiệp vụ chính](#53-hợp-đồng-và-quy-tắc-nghiệp-vụ-chính)
- [5.4. Phân quyền, bảo mật và xử lý lỗi](#54-phân-quyền-bảo-mật-và-xử-lý-lỗi)
- [5.5. OpenAPI, Swagger](#55-openapi-swagger)
- [5.6. Cập nhật client](#56-cập-nhật-client)

## 5.1. Quy ước chung

| Thuộc tính     | Giá trị                                                                                                                                                                 |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Kiểu API        | REST trên HTTP. Request và response có body đều dùng JSON                                                                                                           |
| Prefix           | `/api`                                                                                                                                                                  |
| URL phát triển | `http://localhost:8085` (tùy cấu hình)                                                                                                                               |
| Access token     | JWT trong header `Authorization: Bearer <token>`, hạn 15 phút                                                                                                         |
| Refresh token    | Cookie `HttpOnly`. Phiên `USER` 7 ngày. Phiên `ADMIN` tối đa 12 giờ và hết sau 30 phút không làm mới ([ADR-011](adr/ADR-011-secure-browser-sessions.md)) |
| Tác nhân       | `GUEST` (chưa đăng nhập), `USER`, `ADMIN`. Chỉ `USER` và `ADMIN` được lưu trong DB                                                                    |
| Mô tả API      | Springdoc OpenAPI và Swagger UI ([5.5](#55-openapi-swagger))                                                                                                              |

**Quyền truy cập**

- API công khai dùng được cho mọi tác nhân.
- API cần đăng nhập yêu cầu JWT hợp lệ và tài khoản còn đủ điều kiện. Quy tắc riêng của refresh và logout xem ở [5.3.1](#531-authentication).
- `ADMIN` phải bật 2FA và đăng nhập lại bằng TOTP trước khi gọi API quản trị, hoặc trước khi dùng quyền quản trị trên API booking. Quyền `ADMIN` được cấp bằng [script SQL](../deploy/admin-account.sql), không qua API.
- Quyền sở hữu vé được kiểm tra ở tầng nghiệp vụ.
- Gửi Bearer token không hợp lệ tới endpoint công khai có thể bị từ chối.

**Header**

| Header                                                            | Hướng    | Dùng cho                                                                       |
| ----------------------------------------------------------------- | ---------- | ------------------------------------------------------------------------------- |
| `Cache-Control: no-store`                                       | Phản hồi | Mọi phản hồi của `/api/auth/**` và `PUT /api/users/me/password`        |
| `Idempotency-Key`                                               | Yêu cầu  | `POST /api/bookings`, tùy chọn ([5.3.4](#534-booking))                       |
| `X-Request-Id`                                                  | Hai chiều | Liên kết request với log và nhật ký kiểm toán                           |
| `Retry-After`                                                   | Phản hồi | Kèm `429` và `503`                                                        |
| `Date`                                                          | Phản hồi | Client dùng để đếm ngược hạn giữ chỗ                                  |
| `X-Page`, `X-Page-Size`, `X-Total-Count`, `X-Total-Pages` | Phản hồi | Năm API danh sách có phân trang ([5.3.2](#532-user-profile-booking-history)) |

CORS cho phép client gửi `Authorization`, `Content-Type`, `Idempotency-Key`, `X-Request-Id`, và cho trình duyệt đọc các header phản hồi trong bảng trên.

**Mã HTTP thường gặp**

| Mã                                         | Ý nghĩa                                                                                                                                      |
| ------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| `200`                                     | Đọc, cập nhật, xác nhận hoặc hủy mềm thành công                                                                                     |
| `201`                                     | Đã tạo                                                                                                                                      |
| `202`                                     | Đã tiếp nhận, xử lý sau (ví dụ gửi email)                                                                                             |
| `204`                                     | Thành công, không có body                                                                                                                  |
| `400`, `401`, `403`, `404`, `409` | Đầu vào sai, chưa xác thực, không đủ quyền, không tìm thấy, xung đột nghiệp vụ                                                |
| `429`                                     | Vượt giới hạn tần suất                                                                                                                   |
| `503`                                     | Tạm thời không phục vụ được: quá tải đặt vé hoặc xử lý mật khẩu, DB hoặc Redis tạm lỗi, dịch vụ email không khả dụng |

## 5.2. Danh sách các API đã triển khai

Hệ thống có **44 endpoint**. Danh sách method và path được cố định trong `src/test/resources/api-surface.txt`, kiểm tra bằng `ApiSurfaceTest`.

Cột LC là thành phần logic xử lý chính của request. Các API quản trị chuyến dùng chung `TripViews` của `discovery` để trình bày kết quả.

"Công khai" nghĩa là `GUEST`, `USER` và `ADMIN` đều gọi được.

|  # | Method | Endpoint                              | Quyền                                        | Mô tả                                                       | LC                  |
| -: | ------ | ------------------------------------- | --------------------------------------------- | ------------------------------------------------------------- | ------------------- |
|  1 | POST   | `/api/auth/register`                | Công khai                                    | Đăng ký `USER`, gửi OTP xác minh email                 | LC-01               |
|  2 | POST   | `/api/auth/login`                   | Công khai                                    | Đăng nhập, nhận JWT và refresh cookie                    | LC-04, LC-07        |
|  3 | GET    | `/api/auth/csrf`                    | Công khai                                    | Lấy mã CSRF                                                 | LC-07               |
|  4 | POST   | `/api/auth/refresh`                 | `USER`, `ADMIN` (refresh cookie và CSRF) | Cấp JWT mới, xoay refresh token                             | LC-07               |
|  5 | POST   | `/api/auth/verify-email`            | Công khai                                    | Xác minh email bằng OTP và mật khẩu đã đăng ký      | LC-02               |
|  6 | POST   | `/api/auth/resend-verification`     | Công khai                                    | Gửi lại OTP                                                 | LC-02               |
|  7 | POST   | `/api/auth/forgot-password`         | Công khai                                    | Gửi mã đặt lại mật khẩu                                | LC-08               |
|  8 | POST   | `/api/auth/reset-password`          | Công khai                                    | Đặt lại mật khẩu bằng mã                               | LC-08               |
|  9 | POST   | `/api/auth/logout`                  | `USER`, `ADMIN`                           | Thu hồi mọi phiên của tài khoản                         | LC-07               |
| 10 | GET    | `/api/auth/me`                      | `USER`, `ADMIN`                           | Thông tin tài khoản hiện tại                             | LC-06, LC-07        |
| 11 | POST   | `/api/auth/2fa/setup`               | `ADMIN`                                     | Bắt đầu thiết lập hoặc thay thiết bị TOTP             | LC-05               |
| 12 | POST   | `/api/auth/2fa/enable`              | `ADMIN`                                     | Xác nhận mã và bật TOTP                                  | LC-05               |
| 13 | GET    | `/api/auth/2fa`                     | `ADMIN`                                     | Trạng thái TOTP                                             | LC-05               |
| 14 | GET    | `/api/users/me`                     | `USER`, `ADMIN`                           | Xem hồ sơ                                                   | LC-03               |
| 15 | PUT    | `/api/users/me`                     | `USER`, `ADMIN`                           | Sửa họ tên, điện thoại                                  | LC-03               |
| 16 | PUT    | `/api/users/me/password`            | `USER`, `ADMIN`                           | Đổi mật khẩu                                              | LC-04               |
| 17 | GET    | `/api/users/me/bookings`            | `USER`                                      | Lịch sử vé của mình, có phân trang                     | LC-19               |
| 18 | GET    | `/api/locations`                    | Công khai                                    | Danh sách địa điểm                                       | LC-09               |
| 19 | GET    | `/api/trips`                        | Công khai                                    | Tìm chuyến còn ghế                                        | LC-10               |
| 20 | GET    | `/api/trips/{tripId}`               | Công khai                                    | Chi tiết chuyến                                             | LC-10               |
| 21 | POST   | `/api/bookings`                     | `USER`                                      | Giữ ghế, tạo vé `HELD`                                  | LC-16, LC-17, LC-18 |
| 22 | GET    | `/api/bookings/{bookingId}`         | Chủ vé, `ADMIN`                           | Xem vé                                                       | LC-19, LC-20        |
| 23 | POST   | `/api/bookings/{bookingId}/confirm` | Chủ vé, `ADMIN`                           | Xác nhận vé `HELD` trước hạn                          | LC-18               |
| 24 | DELETE | `/api/bookings/{bookingId}`         | Chủ vé, `ADMIN`                           | Hủy vé, trả ghế                                           | LC-21               |
| 25 | GET    | `/api/admin/trips`                  | `ADMIN`                                     | Danh sách chuyến mọi trạng thái, có phân trang         | LC-13               |
| 26 | POST   | `/api/admin/trips`                  | `ADMIN`                                     | Tạo chuyến                                                  | LC-13               |
| 27 | PUT    | `/api/admin/trips/{tripId}`         | `ADMIN`                                     | Sửa chuyến                                                  | LC-13               |
| 28 | DELETE | `/api/admin/trips/{tripId}`         | `ADMIN`                                     | Hủy mềm chuyến                                             | LC-14               |
| 29 | GET    | `/api/admin/bookings`               | `ADMIN`                                     | Danh sách vé toàn hệ thống                               | LC-20               |
| 30 | POST   | `/api/admin/bookings/{id}/refund`   | `ADMIN`                                     | Ghi nhận đã hoàn tiền                                    | LC-22               |
| 31 | GET    | `/api/admin/locations`              | `ADMIN`                                     | Danh sách địa điểm                                       | LC-12               |
| 32 | POST   | `/api/admin/locations`              | `ADMIN`                                     | Tạo địa điểm                                             | LC-12               |
| 33 | PUT    | `/api/admin/locations/{locationId}` | `ADMIN`                                     | Sửa địa điểm                                             | LC-12               |
| 34 | GET    | `/api/admin/operators`              | `ADMIN`                                     | Danh sách nhà xe                                            | LC-11               |
| 35 | POST   | `/api/admin/operators`              | `ADMIN`                                     | Tạo nhà xe                                                  | LC-11               |
| 36 | PUT    | `/api/admin/operators/{operatorId}` | `ADMIN`                                     | Sửa nhà xe                                                  | LC-11               |
| 37 | GET    | `/api/admin/routes`                 | `ADMIN`                                     | Danh sách tuyến                                             | LC-12               |
| 38 | POST   | `/api/admin/routes`                 | `ADMIN`                                     | Tạo tuyến                                                   | LC-12               |
| 39 | PUT    | `/api/admin/routes/{routeId}`       | `ADMIN`                                     | Sửa tuyến                                                   | LC-12               |
| 40 | GET    | `/api/admin/vehicles`               | `ADMIN`                                     | Danh sách xe                                                 | LC-11               |
| 41 | POST   | `/api/admin/vehicles`               | `ADMIN`                                     | Tạo xe                                                       | LC-11               |
| 42 | PUT    | `/api/admin/vehicles/{vehicleId}`   | `ADMIN`                                     | Sửa xe                                                       | LC-11               |
| 43 | GET    | `/api/admin/audit-logs`             | `ADMIN`                                     | Tra cứu nhật ký kiểm toán                                | LC-26               |
| 44 | GET    | `/api/admin/dashboard/summary`      | `ADMIN`                                     | Số bản ghi danh mục, số chuyến và vé theo trạng thái | LC-27               |

Mọi API `/api/admin/**` yêu cầu `ADMIN` đã đăng nhập bằng TOTP.

## 5.3. Hợp đồng và quy tắc nghiệp vụ chính

### 5.3.1. Authentication

**Đăng ký và xác minh email**

| API                                    | Đầu vào                                                                                                                   | Kết quả                                                                                                                                                                                                                                 |
| -------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /api/auth/register`            | `fullName`, `email`, `password`, `phone`                                                                             | `202` với cùng một thông báo cho email mới và email đã có. Không trả JWT hay OTP. Email mới nhận OTP. Email đã có nhận thư `REGISTRATION_NOTICE` (gợi ý dùng quên mật khẩu), tối đa một thư mỗi 24 giờ |
| `POST /api/auth/verify-email`        | `email`, `code` (8 chữ số, có thể bắt đầu bằng `0`), `password` (mật khẩu đã đăng ký, 1–128 ký tự) | `204`. Sai mã hoặc sai mật khẩu đều trả `400 INVALID_VERIFICATION_CODE` và tính vào số lần sai của mã                                                                                                                   |
| `POST /api/auth/resend-verification` | `email`                                                                                                                    | `202` với thông báo chung. Trong 60 giây chờ giữa hai lần gửi vẫn trả `202` nhưng không gửi mã mới                                                                                                                     |

```http
POST /api/auth/register
Content-Type: application/json

{ "fullName": "Nguyen Van A", "email": "a@example.com", "password": "BusTrip2026!", "phone": "0901234567" }
```

```http
POST /api/auth/verify-email
Content-Type: application/json

{ "email": "a@example.com", "code": "01234567", "password": "BusTrip2026!" }
```

Quy tắc:

- Tài khoản mới có vai trò `USER`, trạng thái `ACTIVE`, `emailVerified = false`. Phải xác minh email mới đăng nhập được. Client không tự chọn được vai trò, trạng thái hay `emailVerified`.
- Tài khoản chưa xác minh bị xóa sau 7 ngày. Nếu ai đó đăng ký trước bằng email của người khác, chủ email lấy lại tài khoản qua `forgot-password`, và mật khẩu của người đăng ký trước mất hiệu lực.
- `verify-email` đòi cả mã lẫn mật khẩu, để chủ email không vô tình kích hoạt một tài khoản mang mật khẩu của người khác. Mật khẩu được kiểm tra bằng BCrypt bên ngoài giao dịch.
- Chuẩn hóa đầu vào:
  - email: bỏ khoảng trắng hai đầu, chuyển chữ thường, tối đa 100 ký tự (phần trước `@` tối đa 64);
  - họ tên: 1–100 ký tự sau khi bỏ khoảng trắng hai đầu, không có ký tự điều khiển;
  - điện thoại Việt Nam: đổi `+84` thành `0`.

**Đăng nhập và phiên**

| API                        | Đầu vào                                                                                                                                    | Kết quả                                                                                                                                                                                                                 |
| -------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /api/auth/login`   | `email`, `password`, và `totpCode` (6 số) nếu `ADMIN` đã bật 2FA                                                                | `200` với `token`, `tokenType`, `expiresIn` (giây), `refreshExpiresIn`, `user`. Refresh token nằm trong `Set-Cookie` (`HttpOnly`, `SameSite=Strict`, production thêm `Secure`)                    |
| `GET /api/auth/csrf`     | Không có. Gọi cùng origin                                                                                                                 | `200` với `{ "token": "…" }` để gửi trong header `X-XSRF-TOKEN`                                                                                                                                                |
| `POST /api/auth/refresh` | Refresh cookie, CSRF cookie, header `X-XSRF-TOKEN`. Body rỗng                                                                              | `200` với JWT mới, refresh cookie được xoay nhưng giữ hạn phiên ban đầu. `403` nếu thiếu hoặc sai CSRF. `401` nếu refresh token mất hiệu lực hoặc phiên `ADMIN` quá 30 phút chưa làm mới |
| `POST /api/auth/logout`  | Có refresh cookie: phải kèm CSRF cookie và `X-XSRF-TOKEN`, kể cả khi gửi Bearer JWT. Không có refresh cookie: chỉ cần Bearer JWT | `204`, xóa refresh cookie, thu hồi mọi phiên. `403` nếu thiếu CSRF ở luồng cookie                                                                                                                             |
| `GET /api/auth/me`       | JWT                                                                                                                                           | `200` với `id`, `fullName`, `email`, `phone`, `role`, `emailVerified`, `twoFactorEnabled`                                                                                                                |

Lỗi khi đăng nhập:

| Tình huống                                                                      | Phản hồi                                                                                                                                                                  |
| --------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Sai email hoặc mật khẩu                                                        | `401`                                                                                                                                                                     |
| Đúng mật khẩu, chưa xác minh email                                          | `403 EMAIL_NOT_VERIFIED`                                                                                                                                                  |
| Đúng mật khẩu, `ADMIN` đã bật 2FA nhưng thiếu mã                      | `403 TOTP_REQUIRED` (để giao diện hiện ô nhập mã)                                                                                                                  |
| Sai mã TOTP                                                                      | `401`. Mỗi lần sai được commit trước khi trả lỗi                                                                                                                 |
| Sai TOTP 5 lần liên tiếp                                                       | Khóa đăng nhập bằng TOTP 1 giờ, ghi `auth.totp_locked`. Trong thời gian khóa, mã đúng cũng trả `401`. `deploy/admin-account.sql` (`recover`) gỡ khóa |
| Trạng thái bảo mật đổi giữa lúc kiểm tra mật khẩu và lúc cấp phiên | `401`                                                                                                                                                                     |

Đăng nhập kiểm tra mật khẩu bên ngoài giao dịch, rồi khóa dòng tài khoản để kiểm tra lại trạng thái, kiểm tra TOTP và cấp phiên.

Thời hạn phiên như ở [5.1](#51-quy-ước-chung), cấu hình bằng `JWT_EXPIRATION_MS`, `JWT_REFRESH_EXPIRATION_MS`, `AUTH_ADMIN_SESSION_ABSOLUTE` và `AUTH_ADMIN_SESSION_IDLE`. `refreshExpiresIn` là số giây còn lại đến hạn tuyệt đối của phiên. Mỗi request, bộ lọc bảo mật kiểm tra JWT rồi đối chiếu vai trò, trạng thái tài khoản và `token_version` với dữ liệu hiện tại. Gửi lại một refresh token đã xoay sẽ [thu hồi mọi phiên](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences).

**Mật khẩu**

| API                                | Đầu vào                                | Kết quả                                                                                                                                                                                                                            |
| ---------------------------------- | ----------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `PUT /api/users/me/password`     | JWT, `currentPassword`, `newPassword` | `204`. Sai mật khẩu hiện tại trả `400`. Tăng `token_version`, nên mọi token cũ, kể cả token đang dùng, đều trả `401`                                                                                         |
| `POST /api/auth/forgot-password` | `email`                                 | `202` với cùng thông báo cho mọi email. Tài khoản `ACTIVE` nhận mã 8 số, kể cả khi chưa xác minh email. Trong 60 giây chờ vẫn trả `202` và giữ mã cũ                                                     |
| `POST /api/auth/reset-password`  | `email`, `code`, `newPassword`      | `204`. Mã sai, hết hạn hoặc quá 5 lần trả `400 INVALID_VERIFICATION_CODE`. Thành công thì tăng `token_version`, đánh dấu email đã xác minh (vì mã đến đúng hộp thư) và hủy OTP xác minh đang chờ |

Quy tắc mật khẩu (`AuthInputPolicy`):

- Mật khẩu mới dài 12–128 ký tự Unicode. Không bắt buộc phải có chữ hoa, số hay ký tự đặc biệt.
- Mật khẩu mới không được nằm trong danh sách khoảng 10.000 mật khẩu phổ biến (`common-passwords.txt`).
- Khi đăng nhập, mật khẩu chỉ cần không rỗng và tối đa 128 ký tự.

Mật khẩu được băm dạng `$sha256-bcrypt$`: lấy SHA-256 trước, sau đó băm bằng BCrypt. Phản hồi JSON không bao giờ chứa giá trị băm.

**OTP và mã đặt lại mật khẩu**

- Dài 8 chữ số, chỉ dùng được một lần, hạn 10 phút, mỗi mã cho nhập sai tối đa 5 lần.
- DB chỉ lưu HMAC của mã. Email chờ gửi được mã hóa trong `notification_jobs`.
- Mã và job email được ghi trong cùng giao dịch. Worker gửi sau khi commit và tự thử lại khi SMTP tạm lỗi.
- Mã mới có hiệu lực ngay và làm mã cũ mất hiệu lực. Hai lần gửi phải cách nhau ít nhất 60 giây. Phản hồi luôn giống nhau để không lộ email nào đã có tài khoản.

**2FA cho `ADMIN`**

| API                           | Đầu vào                                                                                                                                                   | Kết quả                                                                                                                                                                         |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /api/auth/2fa`         | JWT                                                                                                                                                          | `200` với `enabled` và `setupPending`. Không bao giờ trả secret                                                                                                        |
| `POST /api/auth/2fa/setup`  | `currentPassword`. Lần đầu: thêm `setupCode` (24 ký tự hex do người vận hành cấp). Thay thiết bị: thêm `code` từ thiết bị đang dùng | `200` với `secret` và `otpauthUri`. Secret mới phải được xác nhận trong 10 phút. `setupCode` sai, thiếu hoặc hết hạn trả `400 INVALID_VERIFICATION_CODE` |
| `POST /api/auth/2fa/enable` | `code` 6 số từ secret vừa thiết lập                                                                                                                   | `204`. Thu hồi phiên cũ, xóa refresh cookie. Phải đăng nhập lại bằng mật khẩu và mã mới                                                                          |

**Giới hạn tần suất**

| Phạm vi                              | Endpoint                                                                                            | Mặc định trong 60 giây |
| ------------------------------------- | --------------------------------------------------------------------------------------------------- | -------------------------- |
| Theo IP, mỗi endpoint một bộ đếm | `register`, `resend-verification`, `forgot-password`                                          | 5 lượt                   |
|                                       | `login`                                                                                           | 10 lượt                  |
|                                       | `verify-email`, `reset-password`, `refresh`                                                   | 20 lượt                  |
| Theo tài khoản                      | `login`                                                                                           | 5 lượt                   |
|                                       | `PUT /api/users/me/password`                                                                      | 5 lượt                   |
|                                       | `2fa/setup` và `2fa/enable` (chung một bộ đếm, ngưỡng `AUTH_RATE_LOGIN_ACCOUNT_LIMIT`) | 5 lượt                   |

- Vượt giới hạn trả `429 RATE_LIMITED` kèm `Retry-After`.
- Khi dùng Redis để chia sẻ bộ đếm (`AUTH_RATE_LIMIT_BACKEND=redis`) mà Redis lỗi, API trả `503 SERVICE_UNAVAILABLE`.
- Giới hạn này không áp dụng cho `logout` và các request `GET`.

Các API băm mật khẩu (đăng ký, xác minh email, đăng nhập, đổi hoặc đặt lại mật khẩu, thiết lập 2FA) dùng chung [giới hạn BCrypt](adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt). Khi hàng đợi đầy hoặc hết thời gian chờ, API trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Request đã qua bước kiểm tra tần suất vẫn bị tính vào hạn mức.

### 5.3.2. User Profile, Booking History

| API                            | Quy tắc                                                                                                                                                                                        |
| ------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /api/users/me`          | `200 UserResponse` của tài khoản trong JWT. Không nhận `userId` từ client                                                                                                             |
| `PUT /api/users/me`          | Bắt buộc `fullName` và `phone`, cùng quy tắc chuẩn hóa như khi đăng ký. Trả `200 UserResponse`. Không sửa được email, vai trò, mật khẩu hay trạng thái qua API này |
| `GET /api/users/me/bookings` | Chỉ `USER`. `ADMIN` bị từ chối. Lọc tùy chọn theo `status`                                                                                                                         |

```json
{ "fullName": "Nguyen Van B", "phone": "0912345678" }
```

Mỗi vé trong lịch sử có `tripId` và object `trip` (`origin`, `destination`, `departureTime`, `operatorName`). `trip` là thông tin chuyến ở thời điểm đọc. Khi `trip` bị thiếu, giao diện dùng `tripId`.

**Phân trang.** Năm API sau trả về một mảng JSON kèm bốn header `X-Page`, `X-Page-Size`, `X-Total-Count`, `X-Total-Pages`:

| API                            | Thứ tự                                                  |
| ------------------------------ | --------------------------------------------------------- |
| `GET /api/trips`             | Giờ đi tăng dần, rồi ID                              |
| `GET /api/admin/trips`       | Giờ đi tăng dần, rồi ID                              |
| `GET /api/users/me/bookings` | Thời điểm đặt mới nhất trước, rồi ID giảm dần |
| `GET /api/admin/bookings`    | Thời điểm đặt mới nhất trước, rồi ID giảm dần |
| `GET /api/admin/audit-logs`  | `occurred_at` mới nhất trước, rồi ID giảm dần    |

Tham số chung: `page` (mặc định 0), `size` (mặc định 20, từ 1 đến 100).

### 5.3.3. Public Location và Public Trip

| API                         | Tham số                                                                            | Kết quả                                                                               |
| --------------------------- | ----------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| `GET /api/locations`      | `q` (tùy chọn), header `If-None-Match`                                        | Không có `q`: đọc từ bản sao trong bộ nhớ. Có `q`: đọc thẳng PostgreSQL |
| `GET /api/trips`          | `originId`, `destinationId`, `departureDate`, `page`, `size`, `compact` | Chuyến `SCHEDULED`, còn ghế, chưa khởi hành                                     |
| `GET /api/trips/{tripId}` | `tripId`                                                                          | Chi tiết một chuyến, dạng `TripView`                                              |

**Địa điểm và ETag.** Phản hồi `200` có `ETag` và `Cache-Control: no-cache, private`. Client gửi lại ETag qua `If-None-Match`. Nội dung chưa đổi thì API trả `304 Not Modified` không body. Nội dung đã đổi thì trả `200` với danh sách và ETag mới.

**Tìm chuyến**

```http
GET /api/trips?originId=1&destinationId=2&departureDate=2026-11-10
```

- `departureDate` dạng `YYYY-MM-DD` theo giờ Việt Nam, từ hôm qua đến một năm sau. Ngoài khoảng này trả `400 VALIDATION_ERROR`.
- Tổng số kết quả luôn chính xác, kể cả khi trang yêu cầu vượt trang cuối ([quy tắc phân trang](adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến)).
- Nhiều lượt tìm cùng lúc, không bộ lọc, cùng `page` và `size` có thể dùng chung một kết quả. Chờ quá hạn thì trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`.

Hai dạng phản hồi dùng cùng bộ lọc, cùng thứ tự và cùng header phân trang:

| Tham số                        | Schema           | Nội dung                                                                                                           |
| ------------------------------- | ---------------- | ------------------------------------------------------------------------------------------------------------------- |
| `compact=false` (mặc định) | `TripView`     | Có thông tin chi tiết của tuyến và xe                                                                         |
| `compact=true`                | `TripListItem` | Dành cho trang tìm chuyến. Giữ các trường hiển thị, bỏ `route`, `vehicle`, `routeId`, `vehicleId` |

API chi tiết chuyến và các API quản trị luôn trả `TripView`.

### 5.3.4. Booking

| API                                        | Quyền                                  | Quy tắc                                                                                                                                                                                                                                                                                                                 |
| ------------------------------------------ | --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `POST /api/bookings`                     | `USER`                                | Chuyến phải `SCHEDULED`, chưa khởi hành và còn đủ ghế. Mỗi tài khoản giữ tối đa 10 ghế (`HELD` cộng `CONFIRMED`) trên một chuyến. Vé lưu giá hiện tại, trạng thái `HELD`, `holdExpiresAt` = lúc đặt + 10 phút (`booking.hold-minutes`). Ghế bị trừ trong cùng giao dịch |
| `GET /api/bookings/{bookingId}`          | Chủ vé, `ADMIN`                     | Vé của người khác trả `404`, giống vé không tồn tại                                                                                                                                                                                                                                                         |
| `POST /api/bookings/{bookingId}/confirm` | Chủ vé, `ADMIN` đã xác thực 2FA | Vé `HELD` còn hạn, chuyến còn `SCHEDULED` và chưa khởi hành: trả `200`, vé thành `CONFIRMED`, `holdExpiresAt = null`. Xác nhận lại vé đã `CONFIRMED` trả nguyên trạng                                                                                                                   |
| `DELETE /api/bookings/{bookingId}`       | Chủ vé, `ADMIN`                     | Chỉ hủy vé `HELD` hoặc `CONFIRMED` trên chuyến `SCHEDULED` chưa khởi hành. Chủ vé phải hủy trước giờ đi một khoảng đã chốt lúc giữ chỗ (mặc định 30 phút). `ADMIN` hủy được đến trước giờ đi                                                                              |

```http
POST /api/bookings
Content-Type: application/json
Authorization: Bearer <token>
Idempotency-Key: 90cc8547268d49aa8e40df82d39157a3

{ "tripId": 5, "passengerName": "Nguyen Van A", "passengerPhone": "0901234567", "quantity": 2 }
```

Thành công trả `201` với vé `HELD`: `id`, `bookingCode`, `tripId`, `passengerName`, `passengerPhone`, `quantity`, `unitPrice`, `totalAmount`, `status`, `bookedAt`, `holdExpiresAt`.

Kiểm tra đầu vào:

- tên hành khách dài 1–100 ký tự sau khi chuẩn hóa;
- điện thoại theo định dạng Việt Nam;
- `quantity` là số nguyên dương;
- body có trường lạ thì trả `400 INVALID_REQUEST`.

Client phải gọi `confirm` trước `holdExpiresAt`. Job hết hạn giữ chỗ chạy mỗi 15 giây (`booking.hold-expiry-interval-ms`), chuyển vé quá hạn sang `EXPIRED` và trả ghế.

Chống đặt trùng ([BR-16](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules))**.** Header `Idempotency-Key` là tùy chọn, dài 1–128 ký tự ASCII in được, có hiệu lực 24 giờ cho từng tài khoản.

- Gửi lại cùng key và cùng nội dung (sau chuẩn hóa): trả `201` với vé đã tạo trước đó, kèm trạng thái hiện tại của vé (ví dụ `CANCELLED` nếu đã bị hủy).
- Cùng key nhưng nội dung khác: trả `409 IDEMPOTENCY_CONFLICT`.

Giới hạn đồng thời trên mỗi instance 

| Giới hạn                                                                    | Mặc định                                                                                                        |
| ----------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| Giao dịch giữ ghế chạy cùng lúc                                         | 8, trong đó tối đa 2 trên cùng một chuyến. Nhóm đã phải chờ suất theo chuyến dùng tối đa 6 suất |
| Chỗ chờ chung                                                               | 168, trong đó tối đa 160 chờ suất theo chuyến                                                               |
| Tổng thời gian chờ trước khi vào giao dịch                             | 2.000 ms (`BOOKING_ADMISSION_WAIT_MS`)                                                                           |
| Thời gian chờ suất giao dịch chung, sau khi có suất theo chuyến        | Phần còn lại của thời gian chờ, tối đa 500 ms (`BOOKING_GLOBAL_WAIT_MS`)                                 |
| Yêu cầu giữ, xác nhận hoặc hủy vé đang xử lý của một tài khoản | 2 (`BOOKING_MAX_IN_FLIGHT_PER_USER`). Yêu cầu thứ ba bị từ chối ngay, không chiếm chỗ chờ chung        |

Quá tải hoặc hết thời gian chờ khóa DB thì trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Nếu client hết thời gian chờ phản hồi, giao dịch có thể đã commit. Trong cả hai trường hợp, client gửi lại với cùng `Idempotency-Key` và cùng nội dung ([kiểm tra hợp đồng và lỗi giả lập](../load-tests/ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập)).

**Số ghế và trạng thái vé**

- **Giữ chỗ.** Một câu `UPDATE … RETURNING` vừa trừ ghế vừa trả giá, chạy trong cùng giao dịch tạo vé. Không đủ ghế trả `409 INSUFFICIENT_SEATS`. Chuyến không nhận đặt trả `400 BUSINESS_ERROR`.
- **Thứ tự khóa.** Khi xác nhận hoặc hủy, hệ thống khóa chuyến trước, sau đó khóa vé.
- **Xác nhận.** `HELD` chuyển thành `CONFIRMED`, hạn giữ bị xóa, số ghế không đổi. Vé đã quá hạn trả `409 HOLD_EXPIRED`, kể cả khi job chưa kịp trả ghế. Vé ở trạng thái khác trả `400 BUSINESS_ERROR`.
- **Hủy.** Vé chuyển sang `CANCELLED` và được trả ghế đúng một lần. Hủy lại vé đã `CANCELLED` trả `200` với trạng thái hiện tại. Hủy vé `EXPIRED`, `REFUND_PENDING`, `REFUNDED`, hoặc trả ghế vượt sức chứa, đều trả `400 BUSINESS_ERROR`.

### 5.3.5. Admin Trip và Booking

| API                                      | Tham số                                                                                                                  | Quy tắc                                                                                                                                                |
| ---------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /api/admin/dashboard/summary`     | Không có                                                                                                                | `catalogue`: số địa điểm, nhà xe, tuyến, xe. `trips`, `bookings`: số lượng theo từng trạng thái, kể cả trạng thái có 0 bản ghi |
| `GET /api/admin/trips`                 | `routeId`, `status`, `departureDate`, `page`, `size` (đều tùy chọn)                                         | Header phân trang tính theo bộ lọc hiện tại                                                                                                       |
| `POST /api/admin/trips`                | `routeId`, `vehicleId`, `departureTime`, `arrivalTime`, `price`                                                 | Tạo chuyến `SCHEDULED`, chép sức chứa từ xe. Trả `201` với `Location: /api/trips/{tripId}`                                                |
| `PUT /api/admin/trips/{tripId}`        | Như khi tạo                                                                                                             | Chỉ sửa chuyến `SCHEDULED`                                                                                                                         |
| `DELETE /api/admin/trips/{tripId}`     | `tripId`                                                                                                                | Hủy mềm, không xóa dòng trong DB                                                                                                                   |
| `GET /api/admin/bookings`              | `userId`, `tripId`, `status`, `page`, `size` (đều tùy chọn)                                                 | Lọc `status=REFUND_PENDING` để xem vé chờ hoàn tiền                                                                                            |
| `POST /api/admin/bookings/{id}/refund` | `id`                                                                                                                    | Chuyển vé `REFUND_PENDING` sang `REFUNDED` sau khi đã hoàn tiền thủ công. Trạng thái khác trả `400 BUSINESS_ERROR`                    |
| `GET /api/admin/audit-logs`            | `action`, `outcome`, `actorId`, `subjectType`, `subjectId`, `requestId`, `from`, `to`, `page`, `size` | Xem [Nhật ký kiểm toán](#nhật-ký-kiểm-toán)                                                                                                      |

```json
{
  "routeId": 1,
  "vehicleId": 1,
  "departureTime": "2026-11-10T08:00:00",
  "arrivalTime": "2026-11-10T11:00:00",
  "price": 150000
}
```

**Tạo và sửa chuyến**

- Tuyến và xe phải tồn tại và đang hoạt động.
- Giờ đi phải ở tương lai, giờ đến phải sau giờ đi.
- Hai chuyến của cùng một xe được nối tiếp nhau nhưng không được chồng giờ. Chuyến đã hủy không tính.
- Chuyến đã có vé `HELD` hoặc `CONFIRMED` không đổi được tuyến và giờ. Vé quá hạn vẫn chiếm ghế cho đến khi job trả ghế xong.
- Vẫn đổi được xe (nếu xe mới đủ sức chứa) và đổi giá. Giá mới chỉ áp dụng cho lượt đặt sau, vé đã tạo giữ nguyên đơn giá.

**Hủy chuyến**

- Chỉ hủy được chuyến `SCHEDULED` chưa tới giờ đi. Trạng thái khác trả `409 TRIP_CONFLICT`. Hủy lại chuyến đã `CANCELLED` trả trạng thái hiện tại.
- Trong cùng một giao dịch:
  - vé `HELD` chuyển sang `CANCELLED`;
  - vé `CONFIRMED` chuyển sang `REFUND_PENDING`;
  - ghế được trả lại;
  - mỗi vé `REFUND_PENDING` có một job email `TRIP_CANCELLED`.
- `USER` không tự hủy được vé `REFUND_PENDING`.
- Hệ thống chưa có cổng thanh toán. Hệ thống chỉ ghi số tiền cần hoàn (`total_amount`), còn `ADMIN` chuyển tiền thủ công.

**Vòng đời chuyến.** Job chuyển chuyến từ `SCHEDULED` sang `IN_PROGRESS` khi đến giờ đi, sang `COMPLETED` khi đến giờ đến. Nếu job chạy trễ, chuyến đã qua giờ đến được chuyển thẳng sang `COMPLETED`.

**Không có API riêng** để `ADMIN` xem vé theo ID hay sửa tùy ý trạng thái vé. `ADMIN` dùng chung `GET` và `DELETE /api/bookings/{bookingId}`, để mọi thao tác đều đi qua bước trả ghế.

Tạo, sửa, hủy chuyến, `ADMIN` hủy vé và ghi nhận hoàn tiền đều được ghi nhật ký kiểm toán trong cùng giao dịch.

#### Nhật ký kiểm toán

`GET /api/admin/audit-logs` chỉ đọc, phản hồi có `Cache-Control: no-store`.

| Người gọi                                            | Phản hồi |
| ------------------------------------------------------- | ---------- |
| `GUEST`                                               | `401`    |
| `USER`, hoặc `ADMIN` chưa đăng nhập bằng TOTP | `403`    |
| `ADMIN` đã đăng nhập bằng TOTP                  | `200`    |

Bộ lọc:

- `from` và `to`: ISO 8601 có múi giờ, mỗi mốc là tùy chọn. Điều kiện là `from <= occurred_at < to`. Sai định dạng hoặc `from >= to` trả `400`. Trong URL, dấu `+` của múi giờ dương phải mã hóa thành `%2B`.
- Các tham số khác: so khớp chính xác.

Ví dụ, xem mọi sự kiện trong ngày 13/12/2026 theo giờ Việt Nam:

```http
GET /api/admin/audit-logs?from=2026-12-12T17:00:00Z&to=2026-12-13T17:00:00Z
```

Lọc theo hành động:

```http
GET /api/admin/audit-logs?action=admin.role_granted&outcome=SUCCEEDED&page=0&size=20
```

Mỗi sự kiện trả về: `eventId`, `occurredAt`, `action`, `outcome`, `actorId`, `subjectType`, `subjectId`, `requestId`. Từ metadata, API chỉ trả `reason` và `changeRef`.

- Dùng `requestId` để đối chiếu với một request HTTP.
- Dùng cặp `subjectType` và `subjectId` để xem lịch sử của một đối tượng.

### 5.3.6. Admin danh mục

Không có API xóa cho địa điểm, nhà xe, tuyến và xe. Tạo mới trả `201`. Lệnh `PUT` cập nhật toàn bộ bản ghi.

| Đối tượng | Lọc danh sách                             | Trường khi tạo                                                   | Trạng thái                             |
| ------------- | ------------------------------------------- | ------------------------------------------------------------------- | ---------------------------------------- |
| Địa điểm  | `q` (tìm trong tên, tỉnh, địa chỉ)  | `name`, `province`, `address`                                 | Không có trạng thái                  |
| Nhà xe       | `q`, `status`                           | `name`, `address`, `phone`, `email`                         | Mặc định `ACTIVE`, sửa qua `PUT` |
| Tuyến        | `originId`, `destinationId`, `status` | `originId`, `destinationId`, `estimatedDurationMinutes`       | Mặc định `ACTIVE`, sửa qua `PUT` |
| Xe            | `q`, `operatorId`, `status`           | `operatorId`, `licensePlate`, `vehicleType`, `seatCapacity` | Mặc định `ACTIVE`, sửa qua `PUT` |

| Đối tượng | Quy tắc nghiệp vụ                                                                                                                                                                                                                                          |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Địa điểm  | Khoảng trắng thừa bị gộp. Bộ ba `(name, province, address)` không được trùng (không phân biệt hoa thường). Sửa địa điểm đã có tuyến vẫn giữ nguyên ID                                                                           |
| Nhà xe       | Tên và email không được trùng sau chuẩn hóa. Email lưu chữ thường, điện thoại được chuẩn hóa. Không vô hiệu hóa được nhà xe còn xe hoặc chuyến đang khai thác (`409 OPERATOR_IN_USE`)                                     |
| Tuyến        | Cặp `(originId, destinationId)` có hướng, không được trùng. Chiều ngược lại là một tuyến khác. Tuyến đã có chuyến không đổi được điểm đầu, điểm cuối. Không vô hiệu hóa được tuyến còn chuyến đang vận hành |
| Xe            | Biển số được chuẩn hóa và không được trùng. Xe đã có chuyến không đổi được nhà xe, biển số, loại xe. Đổi sức chứa hoặc trạng thái phải kiểm tra các chuyến đang vận hành                                             |

## 5.4. Phân quyền, bảo mật và xử lý lỗi

### Ma trận quyền tổng quát

`ADMIN` có thể thiết lập 2FA ngay sau khi đăng nhập. Các quyền quản trị ở dòng cuối bảng chỉ có hiệu lực sau khi bật 2FA và đăng nhập lại bằng TOTP.

| Nhóm thao tác                                                                           | GUEST | USER | ADMIN |
| ----------------------------------------------------------------------------------------- | :---: | :--: | :---: |
| Đăng ký, đăng nhập, xác minh email, gửi lại OTP, quên và đặt lại mật khẩu |  ✓  |  ✓  |  ✓  |
| Xem địa điểm, tìm và xem chuyến, lấy mã CSRF                                     |  ✓  |  ✓  |  ✓  |
| Xem và sửa hồ sơ, đổi mật khẩu, làm mới phiên, đăng xuất                    |  –  |  ✓  |  ✓  |
| Xem trạng thái, thiết lập, thay thiết bị và bật TOTP                              |  –  |  –  |  ✓  |
| Đặt vé, xem lịch sử vé của mình                                                   |  –  |  ✓  |  –  |
| Xem, xác nhận, hủy vé của mình                                                      |  –  |  ✓  |  ✓  |
| Xem, xác nhận, hủy vé của người khác                                              |  –  |  –  |  ✓  |
| Quản trị danh mục, chuyến và vé, xem Dashboard, tra cứu nhật ký kiểm toán      |  –  |  –  |  ✓  |

- Quy tắc theo method và path nằm trong `SecurityConfig`. Quyền sở hữu vé được kiểm tra trong service, nên `USER` không xem hay hủy được vé của người khác bằng cách đổi `bookingId`.
- Vai trò không đổi được qua API.

### Error response

Mọi lỗi dùng chung định dạng `ErrorResponse`. `GlobalExceptionHandler` và các handler bảo mật tạo phản hồi lỗi. Mỗi exception tự mang mã HTTP và mã lỗi. `ErrorContractTest` cố định hợp đồng này.

| Trường      | Ý nghĩa                                                                                               |
| ------------- | ------------------------------------------------------------------------------------------------------- |
| `timestamp` | Giờ Việt Nam (`+07:00`)                                                                             |
| `status`    | Mã HTTP                                                                                                |
| `error`     | Mã lỗi, ví dụ `INSUFFICIENT_SEATS`                                                                |
| `message`   | Mô tả ngắn                                                                                           |
| `path`      | Đường dẫn request                                                                                   |
| `details`   | Map tên trường → thông báo. Chỉ xuất hiện khi có nội dung, ví dụ với `VALIDATION_ERROR` |

```json
{
  "timestamp": "2026-10-28T07:00:00+07:00",
  "status": 409,
  "error": "INSUFFICIENT_SEATS",
  "message": "Not enough available seats",
  "path": "/api/bookings"
}
```

| HTTP | Mã lỗi                                                                                                                                  | Khi nào                                                                                                                                                                                                                              |
| ---: | ----------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
|  400 | `VALIDATION_ERROR`                                                                                                                      | Dữ liệu không qua validation, có `details`                                                                                                                                                                                      |
|      | `INVALID_REQUEST`                                                                                                                       | Không đọc được body, enum hoặc thời gian; ngày vượt miền giá trị; body đặt vé có trường lạ                                                                                                                       |
|      | `INVALID_VERIFICATION_CODE`                                                                                                             | OTP, mã đặt lại mật khẩu hoặc mã thiết lập 2FA sai                                                                                                                                                                          |
|      | `BUSINESS_ERROR`                                                                                                                        | Đặt vé cho chuyến không `SCHEDULED`; xác nhận hoặc hủy vé sai trạng thái; không trả ghế được                                                                                                                      |
|  401 | `UNAUTHORIZED`                                                                                                                          | Thiếu hoặc sai JWT; sai thông tin đăng nhập. Có header `WWW-Authenticate: Bearer`                                                                                                                                            |
|  403 | `FORBIDDEN`                                                                                                                             | Không đủ quyền; thiếu hoặc sai CSRF khi dùng cookie                                                                                                                                                                            |
|      | `EMAIL_NOT_VERIFIED`                                                                                                                    | Đúng mật khẩu nhưng chưa xác minh email                                                                                                                                                                                        |
|      | `TOTP_REQUIRED`                                                                                                                         | Đúng mật khẩu nhưng thiếu mã 2FA                                                                                                                                                                                               |
|  404 | `NOT_FOUND`                                                                                                                             | Không tìm thấy tài nguyên, hoặc vé thuộc tài khoản khác                                                                                                                                                                    |
|  409 | `LOCATION_ALREADY_EXISTS`, `OPERATOR_ALREADY_EXISTS`, `ROUTE_ALREADY_EXISTS`, `VEHICLE_ALREADY_EXISTS`                            | Trùng dữ liệu danh mục                                                                                                                                                                                                            |
|      | `OPERATOR_IN_USE`, `ROUTE_IN_USE`, `VEHICLE_IN_USE`, `ROUTE_ENDPOINTS_LOCKED`, `VEHICLE_IDENTITY_LOCKED`, `OPERATOR_INACTIVE` | Thay đổi danh mục xung đột với dữ liệu đang dùng                                                                                                                                                                            |
|      | `TRIP_CONFLICT`                                                                                                                         | Sửa hoặc hủy chuyến trái điều kiện                                                                                                                                                                                            |
|      | `INSUFFICIENT_SEATS`                                                                                                                    | Không đủ ghế                                                                                                                                                                                                                      |
|      | `HOLD_EXPIRED`                                                                                                                          | Xác nhận vé đã hết hạn giữ                                                                                                                                                                                                    |
|      | `IDEMPOTENCY_CONFLICT`                                                                                                                  | Dùng lại `Idempotency-Key` với nội dung khác                                                                                                                                                                                   |
|  429 | `RATE_LIMITED`                                                                                                                          | Vượt giới hạn tần suất xác thực. Có `Retry-After`. Gửi lại OTP trong thời gian chờ không trả `429` mà trả `202`                                                                                                |
|  503 | `SERVICE_UNAVAILABLE`                                                                                                                   | Có `Retry-After: 1`. Quá tải đặt vé hoặc xử lý mật khẩu; một tài khoản đã có 2 yêu cầu vé đang xử lý; DB tạm lỗi, hết kết nối hoặc hết thời gian chờ khóa; Redis của rate limit không khả dụng |
|      | `EMAIL_DELIVERY_UNAVAILABLE`                                                                                                            | Chỉ khi tắt hàng đợi email (`auth.email-outbox.enabled=false`) và SMTP lỗi lúc gửi mã                                                                                                                                     |

Phản hồi lỗi không bao giờ chứa giá trị băm mật khẩu, OTP, JWT hay thông tin nội bộ. CORS chỉ cho phép các origin đã cấu hình trong `SecurityConfig`.

## 5.5. OpenAPI, Swagger

Swagger UI và OpenAPI JSON bật mặc định ở profile `dev` và `test`. Ở profile khác chỉ bật khi đặt `API_DOCS_ENABLED=true`.

| Môi trường  | Swagger UI                                      | OpenAPI JSON                          |
| -------------- | ----------------------------------------------- | ------------------------------------- |
| Docker Compose | `http://localhost:8086/swagger-ui/index.html` | `http://localhost:8086/v3/api-docs` |
| Chạy từ IDE  | `http://localhost:8085/swagger-ui/index.html` | `http://localhost:8085/v3/api-docs` |

Bản [`openapi.json`](openapi.json) trong repo:

- có đủ 44 operation khớp controller, không có `/error`;
- dùng đường dẫn tương đối, không chứa địa chỉ máy sinh ra nó;
- mọi lỗi dùng schema `ErrorResponse`, phản hồi dùng chung nằm trong `components.responses`.

| Phạm vi                          | Phản hồi cần phân biệt                                                                                      |
| --------------------------------- | ---------------------------------------------------------------------------------------------------------------- |
| 20 API `/api/admin/**`          | `401` khi thiếu hoặc sai access token. `403` khi không phải `ADMIN` đã xác thực 2FA                |
| `/api/auth/2fa/**`              | Cần vai trò `ADMIN`. Chưa bật 2FA vẫn được thiết lập lần đầu                                      |
| Xem, xác nhận, hủy vé         | `403` khi sai vai trò. Với `USER`, vé của người khác và vé không tồn tại cùng trả `404`      |
| Ghi danh mục, quản trị chuyến | `400` đầu vào sai, `404` thiếu tài nguyên được tham chiếu, `409` xung đột. Xem từng operation |

Cookie và CSRF trong OpenAPI. `refreshCookie`, `csrfCookie` và `csrfHeader` thuộc cùng một nhóm bắt buộc. `refresh` chỉ chấp nhận nhóm này. `logout` chấp nhận thêm `bearerAuth` đứng riêng khi không có refresh cookie.

| Cấu hình                            | Tên cookie refresh           | Tên cookie CSRF           |
| ------------------------------------- | ----------------------------- | -------------------------- |
| Profile `test` (bản xuất OpenAPI) | `busbooking-refresh`        | `busbooking-csrf`        |
| Bật cookie `Secure`                | `__Host-busbooking-refresh` | `__Host-busbooking-csrf` |

Header CSRF luôn là `X-XSRF-TOKEN`.

| API                                                  | Schema `200`                                                                             | Lưu ý cho client                                                              |
| ---------------------------------------------------- | ------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------- |
| `POST /api/auth/login`, `POST /api/auth/refresh` | `LoginResponse`: `token`, `tokenType`, `expiresIn`, `refreshExpiresIn`, `user` | Lấy access JWT từ `token`. Refresh token chỉ có trong cookie `HttpOnly` |
| `GET /api/auth/csrf`                               | `CsrfResponse`: `token`                                                                | Dùng giá trị này cho header `X-XSRF-TOKEN`                                |
| `POST /api/auth/2fa/setup`                         | `TotpSetupResponse`: `secret`, `otpauthUri`                                          | Đầu vào xem [5.3.1](#531-authentication)                                      |

### Đồng bộ OpenAPI

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) làm các việc sau:

1. Lấy đặc tả từ `/v3/api-docs` bằng MockMvc với profile `test`.
2. Ghi ra `target/openapi.actual.json`.
3. So sánh với [bản trong repo](openapi.json). Phép so sánh bỏ qua `servers` ở cấp gốc và thứ tự khóa trong object, nhưng giữ thứ tự phần tử trong mảng.

Test còn kiểm tra quyền truy cập theo phiên, phản hồi giới hạn tần suất và các trường bắt buộc của phản hồi xác thực. CI chạy test này trong `mvn verify`.

Chạy riêng (cần [DB kiểm thử](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động)):

```powershell
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

Khi test báo `OpenAPI drift`, đối chiếu thay đổi với hợp đồng API. Nếu thay đổi là có chủ đích, định dạng lại bản vừa sinh, xem diff, chạy lại test, rồi commit `openapi.json` cùng với mã nguồn:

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

Dành cho client đang dùng phiên bản cũ. Method và path hiện hành

| Luồng             | Cần sửa                                                                                                                                                                                                                                                   |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Đăng ký         | Xử lý `202` với `MessageResponse` cho cả email mới lẫn email đã có. Bỏ nhánh chờ `201 UserResponse` hoặc `409` do trùng email                                                                                                         |
| Đăng nhập       | Xử lý `403 EMAIL_NOT_VERIFIED` và `403 TOTP_REQUIRED`. `ADMIN` đã bật 2FA phải gửi `totpCode`. Đọc `refreshExpiresIn` và để trình duyệt tự nhận cookie                                                                           |
| Refresh và logout | Không lưu refresh token phía client nữa. Dùng [cookie và CSRF](adr/ADR-011-secure-browser-sessions.md) như trong [client dùng chung](../frontend/shared/api.js)                                                                                       |
| Giữ ghế          | `POST /api/bookings` trả vé `HELD`. Tính thời gian còn lại của `holdExpiresAt` theo header `Date`. Gọi `confirm` trước hạn                                                                                                             |
| Hoàn tiền        | Sau khi hoàn tiền bên ngoài, `ADMIN` gọi `POST /api/admin/bookings/{id}/refund` cho vé `REFUND_PENDING`                                                                                                                                         |
| Phân trang        | Đọc bốn [header phân trang](#532-user-profile-booking-history) ở năm API danh sách                                                                                                                                                                    |
| Quyền và 2FA     | Bỏ hai API đã gỡ: `PUT /api/admin/users/{userId}/role` và `POST /api/auth/2fa/disable`. Cấp quyền, thay hoặc khôi phục thiết bị theo [quy trình vận hành](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration) |

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 06 · Tổ chức mã nguồn](06-code-organization.md)
