# 1. So sánh DB gốc và DB theo module

Cột gốc ghi lại kết quả đo trên PostgreSQL 16 tại V16 của bản gốc. Cột hiện tại đo trên DB mới tạo từ [năm migration theo module](../../../src/main/resources/db/migration/). Hai bên có lịch sử Flyway độc lập. Bản hiện tại đếm cả `public` và `audit`, loại trừ bảng lịch sử Flyway và đối tượng phụ thuộc.

| Đối tượng | Bản gốc | Theo module |
|---|---:|---:|
| Bảng | 9 | 14 |
| Cột | 60 | 106 |
| Ràng buộc PK, UNIQUE, FK, CHECK và EXCLUDE | 63 | 87 |
| Chỉ mục, kể cả chỉ mục do ràng buộc tạo | 18 | 40 |
| Trigger do ứng dụng định nghĩa | 1 | 4 |

## Năm bảng bổ sung

| Bảng | Module | Mục đích |
|---|---|---|
| `booking_idempotency` | `core` | Trả lại booking đã tạo khi `USER` gửi lại cùng yêu cầu. |
| `password_resets` | `identity` | Mã đặt lại mật khẩu và thời hạn dùng. |
| `refresh_tokens` | `identity` | Lưu hash và phiên bản token, phục vụ xoay và thu hồi phiên. |
| `notification_jobs` | `notification` | Hàng đợi chung cho OTP, cảnh báo đăng ký và thông báo hủy chuyến. |
| `audit.audit_log` | `audit` | Nhật ký trong giao dịch, chỉ cho runtime thêm và đọc. |

## Thay đổi trên bảng cũ

- `bookings` hỗ trợ giữ ghế, hết hạn và hoàn tiền. `total_amount` tăng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)`.
- `trips.seat_capacity` lưu sức chứa riêng của chuyến. GiST ngăn lịch xe chồng lấn. Giờ khởi hành và đến dùng giờ Việt Nam.
- `users` bổ sung phiên bản token, khóa TOTP hiện hành và khóa chờ xác nhận. `roles` chỉ còn `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập.

## Cách đối chiếu

Đếm bảng và cột qua `information_schema.tables` và `information_schema.columns`. Đếm ràng buộc theo `pg_constraint.contype IN ('p','u','f','c','x')`, chỉ mục qua `pg_indexes` và trigger qua `pg_trigger` với `NOT tgisinternal`. Khi so sánh trên DB đã chạy Flyway, loại các bảng lịch sử và đối tượng phụ thuộc của chúng.

Bản [thiết kế gốc](../../../docs-upstream/02-database-design.md) ghi `trips.status` là `VARCHAR(20)`. Cột thực tế trong `V3__core.sql` là `VARCHAR(30)`. Các CHECK về thời lượng, giờ đến, trạng thái và chuỗi rỗng cần đối chiếu trực tiếp với migration.
