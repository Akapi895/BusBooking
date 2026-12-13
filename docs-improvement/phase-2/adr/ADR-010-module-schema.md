# ADR-010 — Một lịch sử Flyway cho năm module sở hữu dữ liệu

## Bối cảnh

[Bản gốc `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) tạo chín bảng qua V1–V16. Khi tách [tám module](ADR-001-modular-monolith.md), mỗi bảng cần có một chủ sở hữu rõ ràng. Khi hủy chuyến, hệ thống cần cập nhật vé, xếp hàng email và ghi nhật ký trong cùng một giao dịch. Khi đặt vé, việc trừ ghế và lưu vé cũng phải cùng thành công hoặc cùng rollback.

## Quyết định

Dùng một PostgreSQL, một pool kết nối ứng dụng và một bảng lịch sử `public.flyway_schema_history`. [Năm migration](../../02-database-design.md#26-migration-theo-module) lần lượt tạo dữ liệu của `identity`, `catalogue`, `core`, `notification` và `audit`. Ba module `discovery`, `workflows` và `platform` chỉ dùng hợp đồng hoặc cung cấp tiện ích, không sở hữu bảng.

Các khóa ngoại vẫn bảo vệ tham chiếu giữa bảng của các module. Mã Java truy cập dữ liệu qua module sở hữu. [Schema `audit`](ADR-006-audit-schema.md) tách quyền ghi nhật ký khỏi quyền sửa dữ liệu nghiệp vụ trong `public`.

## Thay đổi so với bản gốc

Số liệu đối chiếu trên PostgreSQL 16 cho hai DB khởi tạo độc lập, loại trừ bảng lịch sử Flyway cùng các đối tượng phụ thuộc.

| Đối tượng | Bản gốc V16 | Hiện tại V5 |
|---|---:|---:|
| Bảng | 9 | 14 |
| Cột | 60 | 106 |
| Ràng buộc PK, UNIQUE, FK, CHECK và EXCLUDE | 63 | 90 |
| Chỉ mục, kể cả chỉ mục do ràng buộc tạo | 18 | 40 |
| Trigger do ứng dụng định nghĩa | 1 | 4 |

Năm bảng mới gồm `password_resets` và `refresh_tokens` cho [tài khoản và phiên](ADR-011-browser-sessions.md), `booking_idempotency` cho [yêu cầu đặt vé lặp](ADR-012-booking-lifecycle.md), `notification_jobs` cho [email](ADR-005-notification-jobs.md) và `audit.audit_log` cho nhật ký. [Thiết kế DB](../../02-database-design.md#21-tổng-quan) liệt kê module sở hữu từng bảng.

- `users` lưu phiên bản token và hai khóa TOTP hiện hành, chờ xác nhận. Bảng `roles` chỉ chứa `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập.
- `trips` lưu [sức chứa tại thời điểm gán xe](ADR-004-trip-seat-capacity.md). Ràng buộc GiST chặn lịch chồng lấn trên cùng xe. Giờ đi và đến dùng giờ Việt Nam.
- `bookings` lưu hạn giữ ghế và thời điểm hoàn tiền. Kiểu của `total_amount` tăng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)`.

## Hệ quả

Các module dùng chung giao dịch và lịch triển khai DB. V1–V5 là lịch sử mới, độc lập với V1–V16 và các bản trung gian. Lần cài đầu cần [DB trống và hai tài khoản khi chạy production](../../06-running-guide.md#khởi-tạo-và-phân-quyền-postgresql). Khi thêm bảng, migration của module phải cấp quyền tương ứng cho tài khoản ứng dụng.

## Kiểm chứng

Đối chiếu hai schema qua `information_schema.tables`, `information_schema.columns`, `pg_constraint` (loại `p`, `u`, `f`, `c`, `x`), `pg_indexes` và `pg_trigger` với `NOT tgisinternal`. Dùng [DDL](../../../src/main/resources/db/migration/) để đối chiếu kiểu và ràng buộc. Ví dụ, [tài liệu gốc](../../../docs-upstream/02-database-design.md) ghi `trips.status` dài 20 ký tự nhưng SQL của cả hai bản dùng `VARCHAR(30)`.

Xem [kiểm tra Flyway và quyền](../verification-report.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) và [đối chiếu Java với schema](../verification-report.md#đối-chiếu-java-với-schema).
