# 5. Thiết kế API (API Design)

- [5.1. Quy ước chung](#51-quy-ước-chung-api-conventions)
- [5.2. Danh sách API](#52-danh-sách-api-endpoint-catalogue)
- [5.3. Hợp đồng và quy tắc nghiệp vụ](#53-hợp-đồng-và-quy-tắc-nghiệp-vụ-api-contracts-and-business-rules)
- [5.4. Phân quyền, bảo mật và xử lý lỗi](#54-phân-quyền-bảo-mật-và-xử-lý-lỗi-authorization-security-and-error-handling)
- [5.5. OpenAPI và Swagger UI](#55-openapi-và-swagger-ui)

## 5.1. Quy ước chung (API Conventions)

| Thuộc tính | Giá trị |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Kiểu API | REST trên HTTP. Yêu cầu và phản hồi có nội dung đều dùng JSON |
| Tiền tố đường dẫn | `/api` |
| URL phát triển | Docker Compose: `http://localhost:8086`. Chạy từ IDE: `http://localhost:8085`. |
| Mã truy cập (Access Token) | JWT trong header `Authorization: Bearer <token>`, hạn 15 phút |
| Mã làm mới (Refresh Token) | Cookie `HttpOnly`. Phiên `USER` 7 ngày. Phiên `ADMIN` tối đa 12 giờ và hết sau 30 phút không làm mới |
| Tác nhân | `GUEST` (chưa đăng nhập), `USER`, `ADMIN`. Chỉ `USER` và `ADMIN` được lưu trong DB |
| Mô tả API | Springdoc OpenAPI và Swagger UI ([5.5](#55-openapi-và-swagger-ui)) |

**Trường tiêu đề HTTP (HTTP Headers)**

| Trường tiêu đề | Hướng | Dùng cho | Ý nghĩa |
| --- | --- | --- | --- |
| `Cache-Control: no-store` | Phản hồi | `/api/auth/**`, hồ sơ và đổi mật khẩu, nhật ký kiểm toán, mọi phản hồi lỗi | Không cho trình duyệt hay proxy lưu lại dữ liệu nhạy cảm |
| `Idempotency-Key` | Yêu cầu | `POST /api/bookings`, tùy chọn ([5.3.4](#534-đặt-vé-booking)) | Gửi lại yêu cầu khi mạng lỗi mà không tạo hai vé |
| `X-XSRF-TOKEN` | Yêu cầu | `refresh`, và `logout` khi có refresh cookie ([5.3.1](#531-xác-thực-authentication)) | Xác nhận yêu cầu đến từ đúng trang web, vì trình duyệt tự gửi cookie |
| `X-Request-Id` | Hai chiều | Mọi API. Máy chủ tự tạo nếu phía gọi API bỏ qua | Mã riêng của một yêu cầu, dùng để tra dòng nhật ký khi có sự cố |
| `Retry-After` | Phản hồi | Kèm `429` và `503` | Cho client biết chờ bao nhiêu giây rồi mới thử lại |
| `Date` | Phản hồi | Đồng hồ đếm ngược hạn giữ chỗ | Đếm theo giờ máy chủ, không phụ thuộc đồng hồ trên máy người dùng |
| `ETag`, `If-None-Match` | Phản hồi, yêu cầu | `GET /api/locations` ([5.3.3](#533-tra-cứu-địa-điểm-và-chuyến-xe-public-locations-and-trips)) | Không phải tải lại danh sách địa điểm khi nội dung chưa đổi |
| `X-Page`, `X-Page-Size`, `X-Total-Count`, `X-Total-Pages` | Phản hồi | Năm API danh sách có phân trang ([5.3.2](#532-hồ-sơ-và-lịch-sử-đặt-vé-user-profile-and-booking-history)) | Trang hiện tại (tính từ 0), số dòng mỗi trang, tổng số kết quả, tổng số trang. Client dùng để vẽ thanh phân trang |

Khi gọi từ origin khác, CORS cho phép client gửi `Authorization`, `Content-Type`, `Idempotency-Key`, `X-Request-Id`, và đọc `Retry-After`, `Date`, `X-Request-Id` cùng bốn header phân trang. Các API dùng refresh cookie phải gọi cùng origin.

## 5.2. Danh sách API (Endpoint Catalogue)

Hệ thống có **44 điểm cuối API**. Danh sách phương thức HTTP và đường dẫn được cố định trong `src/test/resources/api-surface.txt`, kiểm tra bằng `ApiSurfaceTest`.

Cột LC xác định thành phần logic xử lý chính của yêu cầu. Các API quản trị chuyến dùng chung `TripViews` của `discovery` để trình bày kết quả.

| STT | Phương thức HTTP | Đường dẫn | Quyền | Mô tả | LC |
| -: | ------ | ------------------------------------- | --------------------------------------------- | ------------------------------------------------------------- | ------------------- |
| 1 | POST | `/api/auth/register` | `GUEST`, `USER`, `ADMIN` | Đăng ký `USER`, gửi OTP xác minh email | LC-01 |
| 2 | POST | `/api/auth/login` | `GUEST`, `USER`, `ADMIN` | Đăng nhập, nhận JWT và refresh cookie | LC-04, LC-07 |
| 3 | GET | `/api/auth/csrf` | `GUEST`, `USER`, `ADMIN` | Lấy mã CSRF | LC-07 |
| 4 | POST | `/api/auth/refresh` | `USER`, `ADMIN` (refresh cookie và CSRF) | Cấp JWT mới, xoay refresh token | LC-07 |
| 5 | POST | `/api/auth/verify-email` | `GUEST`, `USER`, `ADMIN` | Xác minh email bằng OTP và mật khẩu đã đăng ký | LC-02 |
| 6 | POST | `/api/auth/resend-verification` | `GUEST`, `USER`, `ADMIN` | Gửi lại OTP | LC-02 |
| 7 | POST | `/api/auth/forgot-password` | `GUEST`, `USER`, `ADMIN` | Gửi mã đặt lại mật khẩu | LC-08 |
| 8 | POST | `/api/auth/reset-password` | `GUEST`, `USER`, `ADMIN` | Đặt lại mật khẩu bằng mã | LC-08 |
| 9 | POST | `/api/auth/logout` | `USER`, `ADMIN` | Thu hồi mọi phiên của tài khoản | LC-07 |
| 10 | GET | `/api/auth/me` | `USER`, `ADMIN` | Thông tin tài khoản hiện tại | LC-06, LC-07 |
| 11 | POST | `/api/auth/2fa/setup` | `ADMIN` | Bắt đầu thiết lập hoặc thay thiết bị TOTP | LC-05 |
| 12 | POST | `/api/auth/2fa/enable` | `ADMIN` | Xác nhận mã và bật TOTP | LC-05 |
| 13 | GET | `/api/auth/2fa` | `ADMIN` | Trạng thái TOTP | LC-05 |
| 14 | GET | `/api/users/me` | `USER`, `ADMIN` | Xem hồ sơ | LC-03 |
| 15 | PUT | `/api/users/me` | `USER`, `ADMIN` | Sửa họ tên, điện thoại | LC-03 |
| 16 | PUT | `/api/users/me/password` | `USER`, `ADMIN` | Đổi mật khẩu | LC-04 |
| 17 | GET | `/api/users/me/bookings` | `USER` | Lịch sử vé của mình, có phân trang | LC-19 |
| 18 | GET | `/api/locations` | `GUEST`, `USER`, `ADMIN` | Danh sách địa điểm | LC-09 |
| 19 | GET | `/api/trips` | `GUEST`, `USER`, `ADMIN` | Tìm chuyến còn ghế | LC-10 |
| 20 | GET | `/api/trips/{tripId}` | `GUEST`, `USER`, `ADMIN` | Chi tiết chuyến | LC-10 |
| 21 | POST | `/api/bookings` | `USER` | Giữ ghế, tạo vé `HELD` | LC-16, LC-17, LC-18 |
| 22 | GET | `/api/bookings/{bookingId}` | Chủ vé, `ADMIN` | Xem vé | LC-19, LC-20 |
| 23 | POST | `/api/bookings/{bookingId}/confirm` | Chủ vé, `ADMIN` | Xác nhận vé `HELD` trước hạn | LC-18 |
| 24 | DELETE | `/api/bookings/{bookingId}` | Chủ vé, `ADMIN` | Hủy vé, trả ghế | LC-21 |
| 25 | GET | `/api/admin/trips` | `ADMIN` | Danh sách chuyến mọi trạng thái, có phân trang | LC-13 |
| 26 | POST | `/api/admin/trips` | `ADMIN` | Tạo chuyến | LC-13 |
| 27 | PUT | `/api/admin/trips/{tripId}` | `ADMIN` | Sửa chuyến | LC-13 |
| 28 | DELETE | `/api/admin/trips/{tripId}` | `ADMIN` | Hủy mềm chuyến | LC-14 |
| 29 | GET | `/api/admin/bookings` | `ADMIN` | Danh sách vé toàn hệ thống | LC-20 |
| 30 | POST | `/api/admin/bookings/{id}/refund` | `ADMIN` | Ghi nhận đã hoàn tiền | LC-22 |
| 31 | GET | `/api/admin/locations` | `ADMIN` | Danh sách địa điểm | LC-12 |
| 32 | POST | `/api/admin/locations` | `ADMIN` | Tạo địa điểm | LC-12 |
| 33 | PUT | `/api/admin/locations/{locationId}` | `ADMIN` | Sửa địa điểm | LC-12 |
| 34 | GET | `/api/admin/operators` | `ADMIN` | Danh sách nhà xe | LC-11 |
| 35 | POST | `/api/admin/operators` | `ADMIN` | Tạo nhà xe | LC-11 |
| 36 | PUT | `/api/admin/operators/{operatorId}` | `ADMIN` | Sửa nhà xe | LC-11 |
| 37 | GET | `/api/admin/routes` | `ADMIN` | Danh sách tuyến | LC-12 |
| 38 | POST | `/api/admin/routes` | `ADMIN` | Tạo tuyến | LC-12 |
| 39 | PUT | `/api/admin/routes/{routeId}` | `ADMIN` | Sửa tuyến | LC-12 |
| 40 | GET | `/api/admin/vehicles` | `ADMIN` | Danh sách xe | LC-11 |
| 41 | POST | `/api/admin/vehicles` | `ADMIN` | Tạo xe | LC-11 |
| 42 | PUT | `/api/admin/vehicles/{vehicleId}` | `ADMIN` | Sửa xe | LC-11 |
| 43 | GET | `/api/admin/audit-logs` | `ADMIN` | Tra cứu nhật ký kiểm toán | LC-26 |
| 44 | GET | `/api/admin/dashboard/summary` | `ADMIN` | Số bản ghi danh mục, số chuyến và vé theo trạng thái | LC-27 |

`ADMIN` phải đăng nhập bằng TOTP để gọi mọi API `/api/admin/**` và các API vé 22–24.

## 5.3. Hợp đồng và quy tắc nghiệp vụ (API Contracts and Business Rules)

### 5.3.1. Xác thực (Authentication)

| Luồng | Hành vi client cần xử lý |
| --- | --- |
| Đăng ký và xác minh | `register` và `resend-verification` trả `202` với thông báo chung. Trong 60 giây chờ, gửi lại mã vẫn trả `202` và giữ mã hiện tại. `verify-email` cần OTP 8 chữ số và mật khẩu đã đăng ký. Thành công trả `204`. |
| Đăng nhập | `login` trả JWT trong trường `token` và refresh token trong cookie `HttpOnly`. `403 EMAIL_NOT_VERIFIED` yêu cầu xác minh email. `403 TOTP_REQUIRED` yêu cầu nhập mã TOTP. |
| Làm mới phiên | Gọi `GET /api/auth/csrf` cùng origin. Gửi `POST /api/auth/refresh` với cả refresh cookie, CSRF cookie và header `X-XSRF-TOKEN` lấy giá trị từ trường `token` của phản hồi CSRF. API xoay cookie, giữ hạn phiên ban đầu và trả JWT mới. |
| Đăng xuất | Khi có refresh cookie, gửi cả hai cookie và `X-XSRF-TOKEN`, kể cả khi đã gửi Bearer JWT. Khi không có refresh cookie, dùng Bearer JWT. `204` xác nhận thu hồi mọi phiên và xóa cookie. |
| Đặt lại mật khẩu | `forgot-password` trả `202`. `reset-password` cần email, mã và mật khẩu mới. Thành công trả `204`, xác minh email và thu hồi phiên cũ. |
| Thiết lập 2FA | `2fa/setup` cần mật khẩu hiện tại và `setupCode` ở lần đầu, hoặc mã TOTP hiện tại khi thay thiết bị. `2fa/enable` xác nhận mã mới, trả `204` và thu hồi phiên cũ. |

Xem [chính sách phiên và OTP](09-security-architecture.md#xác-thực-và-phiên).

Gặp `429`, client chờ theo `Retry-After`. Xem [giới hạn tần suất](09-security-architecture.md#giới-hạn-tần-suất).

### 5.3.2. Hồ sơ và lịch sử đặt vé (User Profile and Booking History)

- `/api/users/me` dùng tài khoản hiện tại. `PUT` cập nhật họ tên và điện thoại. Đổi mật khẩu qua `/api/users/me/password` rồi đăng nhập lại.
- `/api/users/me/bookings` dùng cho `USER`, có thể lọc theo `status`. Object `trip` phản ánh thông tin chuyến lúc đọc. Giao diện dùng `tripId` khi thiếu object này.

**Thứ tự trên các API phân trang**

| API | Thứ tự |
| ------------------------------ | --------------------------------------------------------- |
| `GET /api/trips` | Giờ đi tăng dần, rồi ID |
| `GET /api/admin/trips` | Giờ đi tăng dần, rồi ID |
| `GET /api/users/me/bookings` | Thời điểm đặt mới nhất trước, rồi ID giảm dần |
| `GET /api/admin/bookings` | Thời điểm đặt mới nhất trước, rồi ID giảm dần |
| `GET /api/admin/audit-logs` | `occurred_at` mới nhất trước, rồi ID giảm dần |

Tham số chung: `page` (mặc định 0), `size` (mặc định 20, từ 1 đến 100).

### 5.3.3. Tra cứu địa điểm và chuyến xe (Public Locations and Trips)

- `GET /api/locations` hỗ trợ tìm theo `q`. Gửi `If-None-Match` để nhận `304` nếu danh sách chưa đổi.
- `GET /api/trips` trả chuyến `SCHEDULED`, còn ghế và chưa khởi hành. Lọc theo `originId`, `destinationId`, `departureDate`. `departureDate` dùng `YYYY-MM-DD` theo giờ Việt Nam, từ hôm qua đến một năm sau, gồm cả hai mốc. Ngày ngoài khoảng trả `400 VALIDATION_ERROR`.
- `compact=true` trả `TripListItem`. Mặc định và API chi tiết chuyến trả `TripView`. Hai dạng danh sách dùng cùng bộ lọc, thứ tự và header phân trang.

### 5.3.4. Đặt vé (Booking)

| Thao tác | Hành vi API |
| --- | --- |
| Giữ ghế | `POST /api/bookings` trả `201` và vé `HELD`. Giá và hạn giữ được chốt lúc đặt. Mặc định giữ 10 phút và tối đa 10 ghế mỗi tài khoản trên một chuyến. |
| Xác nhận | Vé còn hạn chuyển từ `HELD` sang `CONFIRMED`. Ghế đã trừ ở bước giữ. Xác nhận lại vé đã xác nhận trả nguyên trạng. |
| Hủy vé | Ghế được trả một lần. Chủ vé phải hủy trước mốc đã chốt khi giữ ghế, mặc định 30 phút trước giờ đi. `ADMIN` được hủy đến trước giờ đi. Hủy lại vé đã `CANCELLED` trả `200` với trạng thái hiện tại. |
| Hết hạn | Xác nhận vé quá hạn trả `409 HOLD_EXPIRED`. Job chuyển vé sang `EXPIRED` và trả ghế. |

```http
POST /api/bookings
Content-Type: application/json
Authorization: Bearer <token>
Idempotency-Key: 90cc8547268d49aa8e40df82d39157a3

{ "tripId": 5, "passengerName": "Nguyen Van A", "passengerPhone": "0901234567", "quantity": 2 }
```

`Idempotency-Key` dài 1–128 ký tự ASCII in được, hiệu lực 24 giờ theo tài khoản. Gửi lại cùng key và nội dung đã chuẩn hóa trả `201` với vé đã tạo và trạng thái hiện tại của vé. Cùng key khác nội dung trả `409 IDEMPOTENCY_CONFLICT`. Nếu mất phản hồi hoặc nhận `503`, khi thử lại hãy dùng cùng key và nội dung, chờ theo `Retry-After` nếu có.

### 5.3.5. Quản trị chuyến xe và vé (Trip and Booking Administration)

- **Tạo và sửa chuyến.** Tuyến và xe phải hoạt động. Xe không được chạy hai chuyến chồng giờ. Khi đã có vé `HELD` hoặc `CONFIRMED`, tuyến và giờ chạy được giữ cố định. Đổi giá chỉ áp dụng cho lượt đặt sau.
- **Hủy chuyến.** Chỉ hủy lần đầu khi chuyến còn `SCHEDULED` và chưa khởi hành. Chuyến không đủ điều kiện trả `409 TRIP_CONFLICT`. Vé `HELD` bị hủy, vé `CONFIRMED` chuyển sang `REFUND_PENDING`, ghế được trả và tác vụ email đủ điều kiện gửi được lưu cùng giao dịch. Hủy lại trả trạng thái hiện tại.
- **Hoàn tiền.** `POST /api/admin/bookings/{id}/refund` chuyển vé sang `REFUNDED` sau khi `ADMIN` đã hoàn tiền thủ công.

#### Nhật ký kiểm toán

`GET /api/admin/audit-logs` lọc theo tác nhân, đối tượng, hành động, kết quả và `requestId`. `from` và `to` dùng ISO 8601 có múi giờ với `from` bao gồm và `to` loại trừ. Xem [hướng dẫn tra cứu](07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán).

### 5.3.6. Quản trị danh mục (Catalogue Administration)

Tạo mới trả `201`. `PUT` cập nhật toàn bộ bản ghi. Tắt hoạt động nhà xe, tuyến hoặc xe qua trạng thái. Với danh mục đang được sử dụng, các thay đổi ảnh hưởng đến chuyến có thể trả `409`. Xem quy tắc và mã lỗi của từng operation trong [OpenAPI](openapi.json).

## 5.4. Phân quyền, bảo mật và xử lý lỗi (Authorization, Security and Error Handling)

### Ma trận quyền tổng quát

| Nhóm thao tác | GUEST | USER | ADMIN |
| --- | :---: | :---: | :---: |
| Đăng ký, đăng nhập, xác minh email, gửi lại OTP, quên và đặt lại mật khẩu | ✓ | ✓ | ✓ |
| Xem địa điểm, tìm và xem chuyến, lấy mã CSRF | ✓ | ✓ | ✓ |
| Xem và sửa hồ sơ, đổi mật khẩu, làm mới phiên, đăng xuất | – | ✓ | ✓ |
| Đặt vé, xem lịch sử vé của mình | – | ✓ | – |
| Xem, xác nhận, hủy vé | – | Vé của mình | Mọi vé (2FA) |
| Xem trạng thái, thiết lập, thay thiết bị và bật TOTP | – | – | ✓ |
| Quản trị danh mục, chuyến và vé, xem Dashboard, tra cứu nhật ký kiểm toán | – | – | ✓ (2FA) |

- **(2FA)**: `ADMIN` phải bật TOTP rồi đăng nhập lại bằng mã TOTP. Chưa làm bước này thì API trả `403`. Lần thiết lập đầu tiên cần `setupCode` do người vận hành cấp ([5.3.1](#531-xác-thực-authentication)).
- Quy tắc theo method và path nằm trong `SecurityConfig`. Method hoặc path không được khai báo sẽ bị từ chối: `401` nếu chưa đăng nhập, `403` nếu đã đăng nhập.
- Quyền sở hữu vé được kiểm tra trong service. `USER` đổi `bookingId` sang vé của người khác sẽ nhận `404`, giống vé không tồn tại.

### Phản hồi lỗi (Error Response)

Phản hồi lỗi có `timestamp`, `status`, `error`, `message`, `path` và `details` khi có thông tin theo trường. Client dùng `error` để quyết định cách xử lý.

```json
{
  "timestamp": "2026-10-28T07:00:00+07:00",
  "status": 409,
  "error": "INSUFFICIENT_SEATS",
  "message": "Not enough available seats",
  "path": "/api/bookings"
}
```

| HTTP | Hành vi client |
| --- | --- |
| `400` | Sửa đầu vào dựa trên `error` và `details` nếu có. |
| `401`, `403` | Xử lý phiên hết hiệu lực, quyền truy cập hoặc yêu cầu CSRF theo mã lỗi. |
| `404` | Báo tài nguyên không tìm thấy hoặc không thuộc quyền truy cập. |
| `409` | Xử lý xung đột nghiệp vụ, ví dụ hết ghế, hết hạn giữ hoặc trùng lịch xe. |
| `429`, `503` | Chờ theo `Retry-After` trước khi thử lại. |
| `500` | Hiển thị lỗi chung và giữ `X-Request-Id` để tra cứu. |

## 5.5. OpenAPI và Swagger UI

[OpenAPI](openapi.json) mô tả schema và mã phản hồi của 44 operation. Docker Compose local phục vụ Swagger UI ở `/swagger-ui/index.html` và JSON ở `/v3/api-docs` trên cổng `8086`. Hai profile `dev` và `test` bật mặc định. Các profile còn lại dùng `API_DOCS_ENABLED=true`.

Xem [cách kiểm tra và cập nhật OpenAPI](../src/test/README.md#kiểm-tra-và-cập-nhật-openapi) khi sửa hợp đồng API.

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 06 · Tổ chức mã nguồn](06-code-organization.md)
