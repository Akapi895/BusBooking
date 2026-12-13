# 1. So sánh DB chính từ V16 đến V35

Hai DB PostgreSQL 16 độc lập được dựng từ cùng [thư mục migration](../../../src/main/resources/db/migration/). DB đầu chỉ áp dụng V1–V16, DB sau áp dụng V1–V35. Phép đếm trên schema `public` loại trừ lịch sử Flyway, dữ liệu mẫu và DB audit riêng.

| Đối tượng | V16 | V35 |
|---|---:|---:|
| Bảng | 9 | 15 |
| Cột | 60 | 120 |
| Ràng buộc PK, UNIQUE, FK, CHECK và EXCLUDE | 63 | 89 |
| Chỉ mục, kể cả chỉ mục do ràng buộc tạo | 18 | 42 |
| Trigger do ứng dụng định nghĩa | 1 | 2 |

## Sáu bảng bổ sung

| Bảng | Module | Mục đích |
|---|---|---|
| `booking_idempotency` | `core` | Trả lại booking đã tạo khi `USER` gửi lại cùng yêu cầu. |
| `verification_outbox` | `identity` trước V33 | Hàng đợi xác minh cũ, giữ lại trong schema. |
| `password_resets` | `identity` | Mã đặt lại mật khẩu và thời hạn dùng. |
| `refresh_tokens` | `identity` | Lưu hash và phiên bản token, phục vụ xoay và thu hồi phiên. |
| `notification_jobs` | `notification` | Hàng đợi chung cho OTP, cảnh báo đăng ký và thông báo hủy chuyến. |
| `audit_events` | `audit` | Lưu tạm sự kiện cùng giao dịch nghiệp vụ trước khi chuyển đến `audit_log` ở DB audit. |

## Thay đổi trên bảng cũ

- `bookings` hỗ trợ giữ ghế, hết hạn và hoàn tiền. `total_amount` tăng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)`.
- `trips.seat_capacity` lưu sức chứa riêng của chuyến. V18 ngăn lịch xe chồng lấn bằng GiST. V27 chuẩn hóa giờ địa phương.
- `users` bổ sung phiên bản token, khóa TOTP hiện hành và khóa chờ xác nhận. `roles` chỉ còn `USER` và `ADMIN` từ V31. `GUEST` là trạng thái chưa đăng nhập.

## Cách đối chiếu

Đếm bảng và cột qua `information_schema.tables` và `information_schema.columns`. Đếm ràng buộc theo `pg_constraint.contype IN ('p','u','f','c','x')`, chỉ mục qua `pg_indexes` và trigger qua `pg_trigger` với `NOT tgisinternal`. Khi so sánh trên DB đã chạy Flyway, loại các bảng lịch sử và đối tượng phụ thuộc của chúng.

Bản [thiết kế gốc](../../../docs-upstream/02-database-design.md) ghi `trips.status` là `VARCHAR(20)`. Cột thực tế trong V7 là `VARCHAR(30)`. Các CHECK về thời lượng, giờ đến, trạng thái và chuỗi rỗng cần đối chiếu trực tiếp với migration.
