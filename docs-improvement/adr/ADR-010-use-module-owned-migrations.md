# ADR-010 — Một lịch sử Flyway cho năm module sở hữu dữ liệu

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

[Bản gốc `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) tạo chín bảng qua V1–V16. Khi tách [chín module](ADR-001-adopt-modular-monolith.md#quyết-định-decision), mỗi bảng cần có một chủ sở hữu rõ ràng. Khi hủy chuyến, hệ thống cần cập nhật vé, xếp hàng email và ghi nhật ký trong cùng một giao dịch. Khi đặt vé, việc trừ ghế và lưu vé cũng phải cùng thành công hoặc cùng rollback.

## Quyết định (Decision)

Dùng một PostgreSQL, một pool kết nối ứng dụng và một bảng lịch sử `public.flyway_schema_history`. [Năm migration đầu tiên](../04-database-design.md#46-migration-theo-module) lần lượt tạo dữ liệu của `identity`, `catalogue`, `reservation`, `notification` và `audit`. Bốn module `discovery`, `reporting`, `workflows` và `platform` chỉ dùng hợp đồng hoặc cung cấp tiện ích, không sở hữu bảng.

Các khóa ngoại vẫn bảo vệ tham chiếu giữa bảng của các module. Mã Java truy cập dữ liệu qua module sở hữu. [Schema `audit`](ADR-006-isolate-audit-schema.md) tách quyền ghi nhật ký khỏi quyền sửa dữ liệu nghiệp vụ trong `public`.

### Thay đổi so với bản gốc

Số liệu đối chiếu trên PostgreSQL 16 cho hai DB khởi tạo độc lập, loại trừ bảng lịch sử Flyway cùng các đối tượng phụ thuộc.

| Đối tượng | Bản gốc V16 | Mốc đối chiếu V5 |
|---|---:|---:|
| Bảng | 9 | 14 |
| Cột | 60 | 106 |
| Ràng buộc PK, UNIQUE, FK, CHECK và EXCLUDE | 63 | 90 |
| Chỉ mục, kể cả chỉ mục do ràng buộc tạo | 18 | 40 |
| Trigger do ứng dụng định nghĩa | 1 | 4 |

Ở mốc V5, năm bảng mới gồm `password_resets` và `refresh_tokens` cho [tài khoản và phiên](ADR-011-secure-browser-sessions.md), `booking_idempotency` cho [yêu cầu đặt vé lặp](ADR-012-implement-booking-lifecycle.md), `notification_jobs` cho [email](ADR-005-use-transactional-email-outbox.md) và `audit.audit_log` cho nhật ký. [Thiết kế DB](../04-database-design.md#41-tổng-quan) liệt kê module sở hữu từng bảng.

- `users` lưu phiên bản token và hai khóa TOTP hiện hành, chờ xác nhận. Bảng `roles` chỉ chứa `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập.
- `trips` lưu [sức chứa tại thời điểm gán xe](ADR-004-store-trip-seat-capacity.md). Ràng buộc GiST chặn lịch chồng lấn trên cùng xe. Giờ đi và đến dùng giờ Việt Nam.
- `bookings` lưu hạn giữ ghế và thời điểm hoàn tiền. Kiểu của `total_amount` tăng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)`.

### Thay đổi sau mốc V5

Từ V5 lên V14, Flyway chạy thêm 9 migration theo thứ tự. [Chương 04](../04-database-design.md#46-migration-theo-module) liệt kê từng tệp SQL.

| Phiên bản | Module | Thay đổi |
|---|---|---|
| V6 | Reservation | Chốt thời hạn báo trước khi hủy trên từng vé qua `bookings.cancellation_notice_minutes`. |
| V7 | Notification | Thêm `notification_jobs.failed_at` và hàm `public.retry_trip_notice(bigint)` để [xếp lại thư sau khi đối soát](../07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). |
| V8 | Catalogue | Thêm `catalogue_revision` và bốn trigger để [đồng bộ cache](ADR-008-cache-catalogue-snapshots.md). |
| V9 | Reservation | Thêm năm chỉ mục cho truy vấn quản trị trên `trips` và `bookings`. |
| V10 | Notification | Tách chỉ mục nhận công việc đến hạn theo hai nhóm ưu tiên. |
| V11 | Identity | Thêm hai cột khóa TOTP, cấp quyền cập nhật theo cột và tạo hai trigger bảo vệ vai trò, ghi nhật ký vào schema `audit`. |
| V12 | Notification | Bổ sung loại thư `SECURITY_ALERT`. |
| V13 | Notification | Thêm chỉ mục `(supersede_key, created_at)` để kiểm tra giới hạn thư báo đăng ký theo địa chỉ trong 24 giờ. |
| [V14](../../src/main/resources/db/migration/V14__admin_enrollment_code.sql) | Identity | Thêm `users.totp_setup_code_hash`, `users.totp_setup_code_expires_at` và ràng buộc hai cột cùng có giá trị hoặc cùng rỗng. Trigger xóa cả hai khi ADMIN bật 2FA. |

V14 giữ nguyên quyền cập nhật theo cột của V11. Tài khoản ứng dụng có thể kiểm tra mã nhưng không tự cấp mã. Xem [ADR-007](ADR-007-manage-admin-privileges-externally.md).

## Hệ quả (Consequences)

Các module dùng chung giao dịch và lịch triển khai DB. V1–V14 là lịch sử mới, độc lập với V1–V16 và các bản trung gian. Lần cài đầu cần [DB trống và hai tài khoản khi chạy production](../07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql). Khi thêm bảng, migration của module phải cấp quyền tương ứng cho tài khoản ứng dụng.

## Kiểm chứng (Compliance)

Đối chiếu hai schema qua `information_schema.tables`, `information_schema.columns`, `pg_constraint` (loại `p`, `u`, `f`, `c`, `x`), `pg_indexes` và `pg_trigger` với `NOT tgisinternal`. Dùng [DDL](../../src/main/resources/db/migration/) để đối chiếu kiểu và ràng buộc. Ví dụ, [tài liệu gốc](../../docs-upstream/02-database-design.md) ghi `trips.status` dài 20 ký tự nhưng SQL của cả hai bản dùng `VARCHAR(30)`.

Xem [kiểm tra Flyway và quyền](../08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) và [đối chiếu Java với schema](../08-verification-and-validation.md#đối-chiếu-java-với-schema).

Kiểm tra schema sau khi chạy Flyway. Đo khả năng khôi phục dữ liệu bằng diễn tập riêng. Xem [`FlywaySchemaIntegrationTest`](../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
