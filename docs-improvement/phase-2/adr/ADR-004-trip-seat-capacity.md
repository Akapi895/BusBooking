# ADR-004 — Chuyến tự lưu sức chứa (`trips.seat_capacity`)

## Bối cảnh

Khi hủy booking, Core phải chặn việc trả ghế vượt sức chứa. Sức chứa từng được đọc qua quan hệ JPA tới bảng `vehicles` của Catalogue. Ngoài ra, nếu sau này xe đổi sức chứa thì tồn ghế của các chuyến đã lên lịch cũng bị ảnh hưởng ngầm.

## Quyết định

- Migration V32:
  - thêm `trips.seat_capacity`, điền bằng giá trị lớn hơn giữa sức chứa xe hiện tại và số ghế còn trống cộng số ghế đang giữ hoặc đã xác nhận, để dữ liệu cũ lệch vẫn thỏa ràng buộc;
  - đặt `NOT NULL`;
  - thêm `CHECK (seat_capacity > 0 AND available_seats <= seat_capacity)`.
- Sức chứa được chốt khi gán xe (tạo chuyến hoặc đổi xe). Giá trị lấy từ `AssignedVehicle` mà Workflows truyền vào sau khi đã khóa dòng xe.
- Đổi xe chỉ được phép khi sức chứa mới không nhỏ hơn số ghế đang giữ và đã xác nhận. Khi đó số ghế trống được tính lại.

## Hệ quả

- Core không còn đọc dữ liệu của Catalogue khi đặt, hủy hay đổi xe.
- DB có thêm bất biến `available_seats <= seat_capacity`.
- Sửa sức chứa xe trong Catalogue không làm thay đổi tồn ghế của chuyến đã tạo. Catalogue vẫn cấm sửa sức chứa khi xe còn chuyến đang vận hành.
- Mọi chỗ INSERT trực tiếp vào `trips` (dữ liệu demo, test, fixture load test) phải có `seat_capacity`.
