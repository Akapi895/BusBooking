# ADR-010 — Sở hữu dữ liệu và Flyway

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)

Dùng chung PostgreSQL và lịch sử Flyway. Mỗi bảng có một module sở hữu.

## Bối cảnh (Context)

[Bản gốc `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) có 9 bảng, tạo qua các migration V1–V16. Phase 2 tách backend thành [9 module](ADR-001-adopt-modular-monolith.md#quyết-định-decision), nên mỗi bảng cần một module chủ sở hữu.

Một số nghiệp vụ ghi vào bảng của nhiều module và phải thành công hoặc thất bại cùng nhau:

- **Đặt vé:** trừ ghế và lưu vé.
- **Hủy chuyến:** cập nhật vé, xếp email vào hàng đợi và ghi nhật ký.

## Quyết định (Decision)

### Tổ chức dữ liệu (Data Topology)

Dùng **một cơ sở dữ liệu PostgreSQL**, chia quyền sở hữu bảng theo module:

- hai schema: `public` cho nghiệp vụ, `audit` cho nhật ký;
- một pool kết nối cho ứng dụng;
- một lịch sử Flyway (`public.flyway_schema_history`);
- các module dùng chung giao dịch cục bộ.

| Phương án | Được | Mất |
|---|---|---|
| **Một DB, chia bảng theo module (chọn)** | Giao dịch ACID và khóa ngoại giữa vé, ghế, nhật ký, hàng đợi email. Một lịch migration | Phải kiểm soát truy cập bảng bằng quy ước module, DB không tự chặn |
| Mỗi module một schema | Ranh giới tên rõ ràng, phân quyền chi tiết hơn | Thêm cấu hình schema. Migration phụ thuộc chéo vì có khóa ngoại |
| Mỗi module một DB | Dữ liệu từng module độc lập | Phải thiết kế lại giao dịch xuyên DB và các ràng buộc liên quan |

Phương án đầu phù hợp với kiến trúc Modular Monolith, yêu cầu toàn vẹn giao dịch và quy mô vận hành hiện tại. Schema `audit` có ranh giới quyền riêng theo [ADR-006](ADR-006-isolate-audit-schema.md).

### Quản lý schema (Schema Management)

| Quy tắc | Chi tiết |
|---|---|
| Mỗi module sở hữu tạo bảng bằng migration của mình | V1 `identity`, V2 `catalogue`, V3 `reservation`, V4 `notification`, V5 `audit` ([04 §4.1](../04-database-design.md#41-tổng-quan-overview)) |
| Module không sở hữu bảng | `discovery`, `reporting`, `workflows`, `platform` chỉ dùng hợp đồng của module khác hoặc cung cấp tiện ích |
| Truy cập dữ liệu | Mã Java chỉ đọc và ghi bảng qua module sở hữu. Khóa ngoại bảo vệ tham chiếu giữa bảng của các module |
| Quyền | Migration của module cấp quyền cho tài khoản ứng dụng trên bảng và sequence của module đó. Khi chạy production, tài khoản Flyway và tài khoản ứng dụng là hai tài khoản riêng |
| Thứ tự | V5 tạo trigger ghi nhật ký đổi vai trò trên `users`, vì trigger cần schema `audit` đã tồn tại |

Quyền riêng của `ADMIN` và nhật ký kiểm toán xem [ADR-007](ADR-007-manage-admin-privileges-externally.md) và [ADR-006](ADR-006-isolate-audit-schema.md).

### Thay đổi so với bản gốc

<details>
<summary>Số liệu schema và danh sách bảng thay đổi</summary>

Hai DB được khởi tạo độc lập trên PostgreSQL 16, sau đó đếm đối tượng. Số liệu không tính bảng lịch sử Flyway và các đối tượng phụ thuộc của nó.

| Đối tượng | Bản gốc (V1–V16) | Phase 2 (V1–V5) |
|---|---:|---:|
| Bảng | 9 | 15 |
| Cột | 60 | 115 |
| Ràng buộc PK, UNIQUE, FK, CHECK, EXCLUDE | 63 | 96 |
| Index, kể cả index do ràng buộc tạo | 18 | 48 |
| Trigger do ứng dụng định nghĩa | 1 | 11 |

**Sáu bảng mới**

| Bảng | Mục đích |
|---|---|
| `catalogue_revision` | Đồng bộ cache danh mục giữa các instance ([ADR-008](ADR-008-cache-catalogue-snapshots.md)) |
| `password_resets` | Mã đặt lại mật khẩu |
| `refresh_tokens` | Phiên đăng nhập ([ADR-011](ADR-011-secure-browser-sessions.md)) |
| `booking_idempotency` | Chống tạo vé trùng khi gửi lại ([ADR-004](ADR-004-manage-seat-inventory-and-booking-lifecycle.md)) |
| `notification_jobs` | Hàng đợi email ([ADR-005](ADR-005-use-transactional-email-outbox.md)) |
| `audit.audit_log` | Nhật ký kiểm toán ([ADR-006](ADR-006-isolate-audit-schema.md)) |

**Bảng cũ có thay đổi**

| Bảng | Thay đổi |
|---|---|
| `roles` | Chỉ còn `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập, không lưu trong DB |
| `users` | Thêm phiên bản token và các cột TOTP (secret đang dùng, secret chờ xác nhận) |
| `trips` | Lưu [sức chứa tại lúc gán xe](ADR-004-manage-seat-inventory-and-booking-lifecycle.md). Ràng buộc GiST chặn hai chuyến chồng giờ trên cùng xe. Giờ đi và giờ đến lưu theo giờ Việt Nam |
| `bookings` | Thêm hạn giữ chỗ và thời điểm hoàn tiền. `total_amount` mở rộng từ `NUMERIC(12,2)` lên `NUMERIC(22,2)` |

</details>

Xem [quyền sở hữu từng bảng](../04-database-design.md#41-tổng-quan-overview).

## Hệ quả (Consequences)

- Các module dùng chung giao dịch và cùng lịch triển khai DB. Nếu sau này cần tách một module thành dịch vụ riêng, phải thiết kế lại các giao dịch liên quan.
- V1–V5 là một lịch sử Flyway mới, không nối tiếp V1–V16 của bản gốc hay các bản trung gian. Lần cài đầu cần [DB trống và hai tài khoản](../07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql) (Flyway và ứng dụng).
- Khi thêm bảng, migration của module phải cấp quyền tương ứng cho tài khoản ứng dụng.

**Tương thích khi phát hành.** Hai bộ migration có thể tạo ra cùng một schema nhưng có lịch sử Flyway khác nhau. Ví dụ, bản dùng V1–V14 đã không khởi động được trên DB đã chạy V1–V5, vì Flyway báo sai checksum. Do đó:

- Mỗi lần thay lịch sử migration, phải chuẩn bị sẵn một cặp phiên bản ứng dụng và DB có thể khôi phục, theo [quy trình quay lui](../07-deployment-and-operations.md#quay-lui-phiên-bản-rollback).
- Sau khi phát hành, mọi thay đổi schema tiếp theo phải là migration mới. Không sửa migration đã chạy, để checksum được giữ nguyên.

## Kiểm chứng (Compliance)

- **So sánh hai schema.** Truy vấn `information_schema.tables`, `information_schema.columns`, `pg_constraint` (loại `p`, `u`, `f`, `c`, `x`), `pg_indexes` và `pg_trigger` (lọc `NOT tgisinternal`).
- **Đối chiếu kiểu và ràng buộc** với [DDL](../../src/main/resources/db/migration/), không dựa vào tài liệu. Ví dụ, [tài liệu gốc](https://github.com/BuiHuy16/Bus-booking-system/blob/fd6b5f3026412d2359d70bfad681fc0773c8bcae/docs/02-database-design.md) ghi `trips.status` dài 20 ký tự, nhưng SQL của cả hai bản đều dùng `VARCHAR(30)`.
- **Flyway.** [`FlywaySchemaIntegrationTest`](../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) kiểm tra khởi tạo trên DB trống, chạy lại không đổi gì, và từ chối checksum khác. Xem thêm [kiểm tra Flyway và quyền](../../src/test/README.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) và [đối chiếu Java với schema](../../src/test/README.md#đối-chiếu-java-với-schema).
- **Phục hồi.** Đã [diễn tập local](../../src/test/README.md#chuyển-phiên-bản-và-phục-hồi-cục-bộ) chuyển và quay lui theo cặp phiên bản ứng dụng và DB, rồi kiểm tra API, email và hoàn tiền. Chưa đo RPO, RTO hoặc quyền truy cập bản sao lưu trên máy chủ triển khai.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
