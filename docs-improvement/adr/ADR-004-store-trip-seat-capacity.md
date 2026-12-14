# ADR-004 — Chuyến tự lưu sức chứa (`trips.seat_capacity`)

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Khi hủy booking, Reservation phải chặn việc trả ghế vượt sức chứa. Sức chứa từng được đọc qua quan hệ JPA tới bảng `vehicles` của Catalogue. Ngoài ra, nếu sau này xe đổi sức chứa thì tồn ghế của các chuyến đã lên lịch cũng bị ảnh hưởng ngầm.

## Quyết định (Decision)

- Reservation tạo `trips.seat_capacity` với `NOT NULL` và `CHECK (seat_capacity > 0 AND available_seats <= seat_capacity)` trong V3.
- Sức chứa được chốt khi gán xe (tạo chuyến hoặc đổi xe). Giá trị lấy từ `AssignedVehicle` mà Workflows truyền vào sau khi đã khóa dòng xe.
- Đổi xe chỉ được phép khi sức chứa mới không nhỏ hơn số ghế đang giữ và đã xác nhận. Khi đó số ghế trống được tính lại.

## Hệ quả (Consequences)

- Reservation không còn đọc dữ liệu của Catalogue khi đặt, hủy hay đổi xe.
- [Giữ và hoàn ghế](ADR-012-implement-booking-lifecycle.md) phải tuân thủ ràng buộc `available_seats <= seat_capacity`.
- Sửa sức chứa xe trong Catalogue không làm thay đổi tồn ghế của chuyến đã tạo. Catalogue vẫn cấm sửa sức chứa khi xe còn chuyến đang vận hành.
- Mọi chỗ INSERT trực tiếp vào `trips` (dữ liệu demo, test, fixture load test) phải có `seat_capacity`.

## Kiểm chứng (Compliance)

Kiểm tra sức chứa và số ghế còn lại khi quản trị viên cập nhật chuyến. Xem [`AdminTripServiceTest`](../../src/test/java/com/example/busbooking/business/AdminTripServiceTest.java).

**Yêu cầu liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-đúng-đắn-của-giao-dịch), [ASR-09](../02-architecture-drivers.md#asr-09--khả-năng-thay-đổi-và-tích-hợp)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
