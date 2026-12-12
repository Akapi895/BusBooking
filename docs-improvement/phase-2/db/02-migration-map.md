# 2. Bản đồ migration Phase 2

Phase 2 ban đầu gồm 13 file nhỏ V17–V29; có file chỉ thêm một cột, và V25/V26 sửa cùng một CHECK hai lần liên tiếp. Chúng được gom theo chủ đề thành 4 file. Schema cuối **giống hệt**: không đổi cột, ràng buộc, index, trigger hay hàm nào.

## 2.1. Ánh xạ số cũ → số mới

| Số cũ | Nội dung | Nay ở |
|---|---|---|
| V17 | Bảng `booking_idempotency` | V17 (bảng), V19 (index) |
| V18 | `btree_gist` và exclusion constraint chống trùng lịch xe | V17 |
| V19 | Bảng `verification_outbox` | V18 (bảng), V19 (index) |
| V20 | Index tìm chuyến còn ghế | V19 |
| V21 | `bookings.total_amount` → `NUMERIC(22,2)` | V17 |
| V22 | Index vòng đời chuyến và booking | V19 |
| V23 | `users.token_version` | V18 |
| V24 | Bảng `password_resets` | V18 |
| V25 | Hoàn tiền khi hủy chuyến: trạng thái và cột `refunded_at`, `notice_*` | V17 (cột), V19 (index) |
| V26 | Giữ ghế: trạng thái `HELD`/`EXPIRED`, `hold_expires_at`, CHECK | V17 (cột), V19 (index) |
| V27 | Lưu giờ Việt Nam | V20 |
| V28 | Bảng `refresh_tokens` | V18 (bảng), V19 (index) |
| V29 | Cột TOTP 2FA | V18 |

| File mới | Chủ đề |
|---|---|
| `V17__booking_integrity_and_lifecycle.sql` | Đặt vé: idempotency, chống trùng lịch, tổng tiền, 6 trạng thái booking, giữ ghế, hoàn tiền |
| `V18__account_security.sql` | Tài khoản: outbox OTP, `token_version`, đặt lại mật khẩu, refresh token, TOTP |
| `V19__query_indexes.sql` | 13 index; mỗi index có comment ghi truy vấn dùng nó |
| `V20__store_times_in_vietnam_time.sql` | Giữ nguyên nội dung V27 cũ; phải chạy cuối vì dịch cả `hold_expires_at` của V17 |

13 file cũ được giữ nguyên văn trong [`src/test/resources/db/legacy-phase2/`](../../../src/test/resources/db/legacy-phase2/) làm mốc kiểm thử.

## 2.2. Bằng chứng schema không đổi

[`FlywayUpgradeIntegrationTest`](../../../src/test/java/com/example/busbooking/integration/FlywayUpgradeIntegrationTest.java):

| Test | Kiểm tra |
|---|---|
| `consolidatedPhase2MigrationsBuildTheSameSchemaAsTheOldOnes` | DB A chạy V1–V16 rồi 13 file cũ; DB B chạy 4 file mới. Bản chụp `pg_catalog` (cột, ràng buộc, index, trigger, hàm, extension) của hai DB bằng nhau tuyệt đối. |
| `realignScriptLetsADatabaseAtOldV29RunTheConsolidatedMigrations` | Trên DB đang ở V29 cũ, chạy script nắn lịch sử: Flyway `validate()` qua, `migrate()` chạy 0 migration, version hiện tại là 20, schema không đổi, bảng backup có 13 dòng; chạy script lần hai bị từ chối. |
| `realignScriptChecksumsMatchTheConsolidatedFiles` | Checksum ghi cứng trong script bằng checksum Flyway tính cho 4 file mới. |

Ngoài test, `pg_dump --schema-only` của hai DB chỉ khác ở token ngẫu nhiên `\restrict` mà `pg_dump` tự sinh.

## 2.3. Nâng cấp DB đang chạy

| DB đang ở | Làm gì |
|---|---|
| V16 hoặc trống | Không cần gì: Flyway chạy V17–V20 mới như bình thường. |
| Đã chạy **đủ** 13 file V17–V29 cũ (Neon, DB đồng đội) | Dừng backend, backup (hoặc tạo nhánh Neon), chạy **một lần** [`deploy/flyway/realign-phase2-history.sql`](../../../deploy/flyway/realign-phase2-history.sql), rồi khởi động bản mới. Flyway phải báo `0 migrations executed`. |
| Chạy dở V17–V29 cũ | Script từ chối (kiểm tra trước, không sửa gì). Chạy tiếp bằng code cũ tới V29, rồi dùng script. |

Script chạy trong một transaction: khóa `flyway_schema_history`, kiểm tra đúng 13 dòng cũ và không có dòng lỗi, sao lưu vào `flyway_schema_history_backup_phase2`, xóa các dòng version ≥ 17, chèn 4 dòng mới với checksum đúng. Script chỉ sửa bảng lịch sử, không đụng schema hay dữ liệu. Quy trình từng bước ở [`06-running-guide.md` — Gom migration Phase 2](../../06-running-guide.md#gom-migration-phase-2).
