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

13 file cũ không còn trong repo; xem lại trong lịch sử git (ví dụ `git show ad97526:src/main/resources/db/migration/`).

## 2.2. Bằng chứng schema không đổi

Trước khi bỏ 13 file cũ, schema của hai cách cài đã được so trực tiếp. DB A chạy V1–V16 rồi 13 file cũ; DB B chạy V1–V20 mới. Bản chụp `pg_catalog` (cột, ràng buộc, index, trigger, hàm, extension) của hai DB bằng nhau tuyệt đối, và `pg_dump --schema-only` chỉ khác ở token ngẫu nhiên `\restrict` mà `pg_dump` tự sinh. Test so sánh này (`consolidatedPhase2MigrationsBuildTheSameSchemaAsTheOldOnes`) chạy đạt ở commit `9d0b853`, rồi được bỏ cùng 13 file cũ vì đã hết vai trò.

[`FlywayUpgradeIntegrationTest`](../../../src/test/java/com/example/busbooking/integration/FlywayUpgradeIntegrationTest.java) hiện còn kiểm tra cài V1–V20 trên DB trống và nâng cấp dữ liệu từ V16 lên V20.

## 2.3. Nâng cấp DB đang chạy

| DB đang ở | Làm gì |
|---|---|
| V16 hoặc trống | Không cần gì: Flyway chạy V17–V20 mới như bình thường. |
| Đã chạy 13 file V17–V29 cũ, đủ hoặc dở (Neon, DB đồng đội) | Flyway báo lỗi validate. Dựng lại DB từ đầu: dừng backend, sao lưu nếu cần giữ dữ liệu (với Neon tạo branch), `DROP SCHEMA public CASCADE; CREATE SCHEMA public;`, rồi khởi động bản mới để Flyway chạy V1–V20 và dữ liệu seed. |

`flyway repair` không thay được bước dựng lại: `validate` qua nhưng Flyway vẫn coi DB ở version 29, nên migration V21 thêm sau này có thể bị bỏ qua. Quy trình từng bước ở [`06-running-guide.md` — Gom migration Phase 2](../../06-running-guide.md#gom-migration-phase-2).
