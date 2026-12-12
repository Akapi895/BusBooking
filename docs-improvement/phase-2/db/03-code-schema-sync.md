# 3. Đồng bộ code ↔ schema

Kiểm tra code Java hiện tại có khớp schema V1–V20 không, vượt quá những gì `spring.jpa.hibernate.ddl-auto=validate` tự kiểm. `validate` chỉ kiểm tra bảng và cột của entity tồn tại với kiểu tương thích; nó **không** kiểm tra độ dài, `NOT NULL`, CHECK, các bảng chỉ dùng JDBC, hay cách code xử lý khi DB từ chối một lệnh ghi.

Mã nguồn: `src/main/java/com/example/busbooking/data/` (gọi tắt `data/`).

## 3.1. Bảng ↔ code

| Bảng | Truy cập qua | Ghi chú |
|---|---|---|
| `roles`, `users`, `bus_operators`, `locations`, `vehicles`, `routes`, `trips`, `bookings` | Entity JPA trong `data/entity/` | `validate` kiểm tra lúc khởi động |
| `users.token_version` | `UserEntity` (chỉ đọc) và JPQL `incrementTokenVersion`/`changePassword` | Không có `@Version`; đồng thời dựa vào khóa dòng và `UPDATE` có điều kiện |
| `users.totp_*` | JDBC, `TotpRepositoryAdapter` | Không map vào entity |
| `bookings.hold_expires_at` | `BookingEntity` và native query | |
| `bookings.notice_due_at`, `notice_attempts` | JDBC, `TripCancellationNotices`; native query `markTripRefundPending` | |
| `bookings.refunded_at` | Native query `markRefunded` | Chỉ ghi, chưa có API nào đọc |
| `email_verifications`, `password_resets` | JDBC, `EmailVerificationRepositoryAdapter`, `PasswordResetRepositoryAdapter` | |
| `verification_outbox` | JDBC, `VerificationOutbox` | |
| `booking_idempotency` | JDBC, `BookingIdempotencyRepositoryAdapter` (`INSERT … ON CONFLICT`) | |
| `refresh_tokens` | JDBC, `RefreshTokenRepositoryAdapter` | `created_at` chỉ ghi |

Không có câu SQL hay JPQL nào tham chiếu cột không tồn tại.

## 3.2. Kiểu, độ dài và giá trị hợp lệ

| Hạng mục | Kết quả |
|---|---|
| `NOT NULL` | Mọi cột `NOT NULL` có `nullable = false` trên entity. |
| Tiền | `unit_price`, `price` là `NUMERIC(12,2)`, `total_amount` là `NUMERIC(22,2)`; Java dùng `BigDecimal` với `precision`/`scale` tương ứng. Giá tối đa `9.999.999.999,99` (`TripService.validate`) nhân số ghế (`int`) luôn vừa `NUMERIC(22,2)`. |
| Độ dài chuỗi | Entity khai báo `length` khớp SQL; service kiểm tra cùng giới hạn trước khi ghi (`LocationService`, `OperatorService`, `VehicleService`, `AuthInputPolicy`). |
| Enum ↔ CHECK | Khớp từng giá trị: `BookingStatus` (6) ↔ `ck_bookings_status`; `TripStatus` (4) ↔ `ck_trips_status`; `RoleName` ↔ `ck_roles_name`; `UserStatus`, `OperatorStatus`, `RouteStatus` ↔ CHECK `ACTIVE`/`INACTIVE`; `VehicleStatus` ↔ CHECK `ACTIVE`/`INACTIVE`/`MAINTENANCE`. Cột `status` của `routes` và `vehicles` map kiểu `String`, nên CHECK của DB là lớp chặn cuối. |
| Giờ | Cột `TIMESTAMP` lưu giờ Việt Nam: mỗi connection Hikari chạy `SET TIME ZONE 'Asia/Ho_Chi_Minh'`, không đặt `hibernate.jdbc.time_zone`, và mọi giá trị nghiệp vụ đi qua `TravelTime` (đổi `Clock` UTC sang giờ Việt Nam). Cột `TIMESTAMPTZ` nhận `Instant`. |

## 3.3. Ràng buộc DB ↔ code xử lý vi phạm

| Ràng buộc | Code chặn trước | Khi DB vẫn từ chối |
|---|---|---|
| `chk_trips_available_seats >= 0` | `reserveSeats` chỉ trừ khi `available_seats >= ?` (một câu `UPDATE … RETURNING`) | Không thể xảy ra |
| `trips_vehicle_schedule_no_overlap` | `TripService` khóa dòng xe rồi gọi `hasOverlappingTrip` | `TripConflictException` → `409` (đã sửa, xem M1) |
| `ck_bookings_hold_expiry` | `BookingService` luôn đặt `hold_expires_at` cho booking `HELD` | Không bắt; không thể xảy ra |
| PK `booking_idempotency` | `INSERT … ON CONFLICT DO NOTHING` | Không có exception |
| `uk_users_email`, `uk_users_single_super_admin` | Kiểm tra trước trong service | Bắt theo tên constraint và SQLSTATE (`UserRepositoryAdapter`) |
| `uk_routes_origin_destination`, `uk_vehicles_license_plate` | Kiểm tra trước trong service | Bắt theo tên constraint → `409` |
| `uk_bus_operators_normalized_*`, `uk_locations_normalized_identity` | Kiểm tra trước trong service | Bắt theo tên constraint → `409` (đã sửa, xem M2) |
| Ghế ≤ sức chứa xe; giới hạn 10 ghế mỗi user mỗi chuyến | Chỉ ở tầng nghiệp vụ, trong transaction đã khóa dòng chuyến | Không có ràng buộc DB tương ứng |
| PK `refresh_tokens`, `uk_bookings_code` | Giá trị ngẫu nhiên (token 256 bit, mã booking 80 bit) | Không bắt; xác suất trùng không đáng kể |

## 3.4. Lỗi tìm thấy và đã sửa

Mỗi lỗi có test tái hiện. Test được chạy trên code cũ và **đỏ** đúng như dự đoán, rồi xanh sau khi sửa.

| # | Lỗi | Hậu quả | Sửa | Test |
|---|---|---|---|---|
| M1 | Vi phạm exclusion constraint có SQLSTATE `23P01`. Bộ lấy tên constraint của Hibernate không biết mã này nên trả `null` ("`constraint [null]`"), và điều kiện so tên trong `TripRepositoryAdapter` không bao giờ khớp. | Hai admin lưu chuyến trùng giờ cùng lúc: request thua nhận `500` thay vì `409`. | Helper `data/adapter/ConstraintViolations` đọc tên constraint từ thông điệp của `SQLException` (PostgreSQL ghi tên cho mọi loại vi phạm). Dùng chung cho trip, route, vehicle, operator, location. | `AdminManagementIntegrationTest.databaseOverlapGuardIsReportedAsATripConflict` |
| M2 | `BusOperatorRepositoryAdapter` và `LocationRepositoryAdapter` đổi **mọi** `DataIntegrityViolationException` thành "đã tồn tại". | Lỗi CHECK hoặc FK bị báo sai là trùng (`409 …_ALREADY_EXISTS`), che mất lỗi thật. | Chỉ trả `Duplicate…Exception` khi tên constraint là unique index tương ứng; lỗi khác ném tiếp. | `OperatorManagementIntegrationTest` và `LocationManagementIntegrationTest`, `checkViolationsAreNotReportedAsDuplicates` |
| M3 | Hủy booking `HELD` dùng JPQL `updateStatus` chỉ đổi `status`. | Booking `CANCELLED` vẫn giữ `hold_expires_at`; dữ liệu không nhất quán với các luồng confirm/expire. | `updateStatus` đặt thêm `holdExpiresAt = NULL`. | `TripBookingIntegrationTest.cancellingAHoldClearsItsExpiry` |
| M4 | `created_at` của `bus_operators` và `vehicles` dùng `@CreationTimestamp`, lấy giờ theo múi giờ JVM. | JVM chạy UTC (CI, test với `-Duser.timezone=UTC`) ghi giờ UTC, trái với V20 và BR-20. Container sản phẩm đặt `TZ` nên không lộ ra. | Bỏ `@CreationTimestamp`; cột `insertable = false` và `@Generated(event = INSERT)` để Hibernate đọc lại default `CURRENT_TIMESTAMP` của DB, vốn theo session time zone Việt Nam. Giống cách `trips.created_at` đang làm. | `AdminManagementIntegrationTest.createdVehicleTimestampIsVietnamTime`, `OperatorManagementIntegrationTest.createdOperatorTimestampIsVietnamTime` |
| M5 | `BookingEntity` (`booking_code`, `passenger_name`, `passenger_phone`, `status`) và `TripEntity.status` không khai báo `length`. | Không gây lỗi (giá trị thực đều vừa); entity mô tả sai schema. | Thêm `length` khớp SQL. | Không cần |
| M7 | `TripCancellationNotices` đọc giờ khởi hành bằng `getTimestamp().toLocalDateTime()`, đi vòng qua múi giờ JVM. | Có thể lệch giờ trong email ở múi giờ có giờ mùa hè. | `getObject(7, LocalDateTime.class)`, như `TripRepositoryAdapter`. | Không cần |

## 3.5. Ghi nhận, chưa sửa

| Điểm | Vì sao chưa sửa |
|---|---|
| Thông báo hủy chuyến thử đủ 8 lần vẫn giữ `notice_due_at`, nên nằm mãi trong `idx_bookings_notice_due` và bị đọc lại ở mỗi lần poll (1 giây). | Cần quyết định nghiệp vụ: bỏ hẳn, hay để admin gửi lại. Số dòng như vậy rất nhỏ. |
| `bookings.refunded_at` chỉ ghi, không API nào trả ra. | Là dữ liệu kiểm toán; thêm vào response là thay đổi hợp đồng API. |
| `BookingIdempotencyRepositoryAdapter` đọc `booking_id` bằng `getLong`, nên `NULL` thành `0`. | Không thể xảy ra hiện nay: `reserve` và `complete` chạy trong cùng transaction. |
