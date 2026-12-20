# ADR-010 — Sở hữu dữ liệu và quản lý schema (Data Ownership & Schema Management)

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

[Bản gốc `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) tạo chín bảng qua V1–V16. Khi tách [chín module](ADR-001-adopt-modular-monolith.md#quyết-định-decision), mỗi bảng cần có một chủ sở hữu rõ ràng. Khi hủy chuyến, hệ thống cần cập nhật vé, xếp hàng email và ghi nhật ký trong cùng một giao dịch. Khi đặt vé, việc trừ ghế và lưu vé cũng phải cùng thành công hoặc cùng rollback.

## Quyết định (Decision)

### Data topology

Dùng một PostgreSQL với hai schema `public` và `audit`, một pool kết nối ứng dụng và một bảng lịch sử `public.flyway_schema_history`. Các module sở hữu dữ liệu dùng chung giao dịch cục bộ.

| Phương án | Đánh đổi |
|---|---|
| Shared database với quyền sở hữu bảng theo module (được chọn) | Giữ giao dịch ACID và khóa ngoại khi cập nhật vé, ghế, audit và outbox, duy trì một lịch migration. Cần kiểm soát truy cập bảng bằng hợp đồng module. |
| Schema per Module | Làm rõ namespace và hỗ trợ phân quyền chi tiết. Tăng cấu hình schema và phụ thuộc migration giữa các bảng có khóa ngoại. |
| Database per Module | Cho phép quản lý dữ liệu độc lập theo module. Phải thiết kế lại giao dịch xuyên database và các ràng buộc liên quan. |

Chọn phương án đầu tiên phù hợp với Modular Monolith, yêu cầu toàn vẹn giao dịch và phạm vi vận hành hiện tại. Schema `audit` có ranh giới quyền riêng theo [ADR-006](ADR-006-isolate-audit-schema.md).

### Schema management

[Năm migration](../04-database-design.md#46-migration-theo-module) lần lượt tạo dữ liệu của `identity`, `catalogue`, `reservation`, `notification` và `audit`. Bốn module `discovery`, `reporting`, `workflows` và `platform` chỉ dùng hợp đồng hoặc cung cấp tiện ích, không sở hữu bảng.

Các khóa ngoại bảo vệ tham chiếu giữa bảng của các module. Mã Java truy cập dữ liệu qua module sở hữu.

### Thay đổi so với bản gốc

Số liệu đối chiếu trên PostgreSQL 16 cho hai DB khởi tạo độc lập, loại trừ bảng lịch sử Flyway cùng các đối tượng phụ thuộc.

| Đối tượng | Bản gốc V16 | Phase 2 V5 |
|---|---:|---:|
| Bảng | 9 | 15 |
| Cột | 60 | 115 |
| Ràng buộc PK, UNIQUE, FK, CHECK và EXCLUDE | 63 | 96 |
| Chỉ mục, kể cả chỉ mục do ràng buộc tạo | 18 | 48 |
| Trigger do ứng dụng định nghĩa | 1 | 11 |

Sáu bảng bổ sung gồm `catalogue_revision` để đồng bộ cache, `password_resets` và `refresh_tokens` cho [tài khoản và phiên](ADR-011-secure-browser-sessions.md), `booking_idempotency` cho [yêu cầu đặt vé lặp](ADR-004-manage-seat-inventory-and-booking-lifecycle.md), `notification_jobs` cho [email](ADR-005-use-transactional-email-outbox.md) và `audit.audit_log` cho nhật ký. [Thiết kế DB](../04-database-design.md#41-tổng-quan) liệt kê module sở hữu từng bảng.

- `users` lưu phiên bản token và hai khóa TOTP hiện hành, chờ xác nhận. Bảng `roles` chỉ chứa `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập.
- `trips` lưu [sức chứa tại thời điểm gán xe](ADR-004-manage-seat-inventory-and-booking-lifecycle.md). Ràng buộc GiST chặn lịch chồng lấn trên cùng xe. Giờ đi và đến dùng giờ Việt Nam.
- `bookings` lưu hạn giữ ghế và thời điểm hoàn tiền. Kiểu của `total_amount` tăng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)`.

### Lịch sử migration

V1–V5 là lịch sử Phase 2, hiện tạo 15 bảng nghiệp vụ và kiểm toán. Danh mục từng migration, thay đổi schema và file SQL được quản lý tại [chương 04](../04-database-design.md#46-migration-theo-module). Mỗi module cấp quyền trên các bảng và sequence của mình. V5 tạo trigger ghi nhật ký đổi vai trò trên `users` sau khi tạo schema `audit`. Quyền Flyway và quyền thực thi ứng dụng được tách khi chạy production. Các chính sách quyền dành riêng cho ADMIN và audit theo [ADR-007](ADR-007-manage-admin-privileges-externally.md) và [ADR-006](ADR-006-isolate-audit-schema.md).

## Hệ quả (Consequences)

Các module dùng chung giao dịch và lịch triển khai DB. V1–V5 là lịch sử mới, độc lập với V1–V16 và các bản trung gian. Lần cài đầu cần [DB trống và hai tài khoản khi chạy production](../07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql). Khi thêm bảng, migration của module phải cấp quyền tương ứng cho tài khoản ứng dụng.

## Kiểm chứng (Compliance)

Đối chiếu hai schema qua `information_schema.tables`, `information_schema.columns`, `pg_constraint` (loại `p`, `u`, `f`, `c`, `x`), `pg_indexes` và `pg_trigger` với `NOT tgisinternal`. Dùng [DDL](../../src/main/resources/db/migration/) để đối chiếu kiểu và ràng buộc. Ví dụ, [tài liệu gốc](../../docs-upstream/02-database-design.md) ghi `trips.status` dài 20 ký tự nhưng SQL của cả hai bản dùng `VARCHAR(30)`.

Xem [kiểm tra Flyway và quyền](../08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) và [đối chiếu Java với schema](../08-verification-and-validation.md#đối-chiếu-java-với-schema).

**Tương thích khi phát hành.** Hai bộ migration có thể tạo schema giống nhau nhưng khác lịch sử Flyway. Bản V1–V14 đã bị từ chối khi khởi động trên DB V1–V5. Mỗi lần thay lịch sử phải xác định cặp ứng dụng và DB có thể phục hồi theo [quy trình quay lui](../07-deployment-and-operations.md#quay-lui-phiên-bản-rollback). Sau khi phát hành, thêm migration mới cho thay đổi tiếp theo để giữ nguyên checksum đã áp dụng.

[`FlywaySchemaIntegrationTest`](../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) kiểm tra khởi tạo, chạy lại và từ chối checksum khác. Diễn tập phục hồi ứng dụng, dữ liệu và worker cần được đánh giá riêng.

**Yêu cầu liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)

---

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
