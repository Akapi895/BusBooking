# 3. Đối chiếu Java và schema

## Ranh giới module

| Module | Trách nhiệm |
|---|---|
| `catalogue` | Lưu nhà xe, phương tiện, địa điểm và tuyến. Ánh xạ lỗi trùng khóa nghiệp vụ sang lỗi của từng loại danh mục. |
| `core` | Quản lý lịch chuyến, sức chứa, booking và idempotency. Khóa chuyến trước khi xác nhận, hủy hoặc hết hạn giữ chỗ. |
| `discovery` và `workflows` | Ghép kết quả tra cứu và điều phối quản trị qua hợp đồng giữa các module. |
| `identity` | Tài khoản, phiên, OTP và TOTP. |
| `notification` và `audit` | Lần lượt giao email và chuyển sự kiện kiểm toán đã ghi trong giao dịch. |
| `platform` | Cung cấp tiện ích kỹ thuật dùng chung. Quyết định nghiệp vụ vẫn nằm trong module chủ quản. |

## Các điểm đã kiểm tra

| Mã | Tình huống | Cách xử lý và bằng chứng |
|---|---|---|
| M1 | Hai giao dịch cùng lưu lịch chồng lấn có thể vượt qua bước kiểm tra trước khi lưu. | `TripRepositoryAdapter` nhận diện `trips_vehicle_schedule_no_overlap` và ném `TripConflictException`. `AdminManagementIntegrationTest.databaseOverlapGuardIsReportedAsATripConflict` gọi trực tiếp repository để kiểm tra ràng buộc GiST. |
| M2 | Lỗi CHECK hoặc FK từng bị báo nhầm là trùng dữ liệu. | Chỉ chuyển lỗi của đúng khóa duy nhất thành lỗi trùng. `OperatorManagementIntegrationTest` và `LocationManagementIntegrationTest` kiểm tra các vi phạm CHECK. |
| M3 | Hủy một vé `HELD` có thể để lại thời hạn giữ chỗ. | `SpringDataBookingRepository.updateStatus` xóa `hold_expires_at` khi hủy. `TripBookingIntegrationTest.cancellingAHoldClearsItsExpiry` đọc lại cả hai cột từ DB. |
| M4 | Giờ tạo nhà xe và phương tiện phụ thuộc múi giờ JVM. | PostgreSQL đặt `created_at` bằng giá trị mặc định trong phiên `Asia/Ho_Chi_Minh`. Hibernate đọc lại bằng `@Generated`. Hai bài kiểm thử tạo nhà xe và xe so sánh với `LOCALTIMESTAMP`. |
| M5 | Độ dài mặc định của JPA khác DDL. | `BookingEntity` khai báo độ dài mã vé 30, họ tên 100, điện thoại 20 và trạng thái 30. `TripEntity.status` dài 30. |
| M6 | Đọc tổng tiền từ giá và số lượng. | `unit_price` dùng `NUMERIC(12,2)`, `total_amount` dùng `NUMERIC(22,2)` từ V21. Java dùng `BigDecimal`. |
| M7 | Adapter gửi email hủy chuyến cũ từng đọc thời gian qua `Timestamp`. | Từ V33, luồng hủy chuyến dùng `NotificationRequest` và `notification_jobs`. Không khôi phục `TripCancellationNotices` hoặc package `data.adapter`. |

## Cách phân loại lỗi PostgreSQL

[ConstraintViolations](../../../src/main/java/com/example/busbooking/platform/api/ConstraintViolations.java) đọc trường `constraint` trong lỗi PostgreSQL qua chuỗi nguyên nhân. Cách này xử lý cả SQLSTATE `23P01` khi Hibernate không trích được tên ràng buộc. Nếu không có tên phù hợp, adapter ném lại lỗi gốc.

| Adapter | Tên ràng buộc hoặc chỉ mục được nhận diện |
|---|---|
| `BusOperatorRepositoryAdapter` | `uk_bus_operators_normalized_name`, `uk_bus_operators_normalized_email` |
| `LocationRepositoryAdapter` | `uk_locations_normalized_identity` |
| `RouteRepositoryAdapter` | `uk_routes_origin_destination` |
| `VehicleRepositoryAdapter` | `uk_vehicles_license_plate` |
| `TripRepositoryAdapter` | `trips_vehicle_schedule_no_overlap` |

Xem [các bài kiểm thử tích hợp](../../../src/test/java/com/example/busbooking/integration/) và [thiết kế mã nguồn](../../05-source-code-design.md).
