# 2. Lịch sử migration

Giữ nguyên các file đã phát hành từ V1 đến V35. Flyway đối chiếu cả phiên bản và checksum. Việc gộp lại V17–V29 thành bốn file sẽ khiến DB đã chạy các phiên bản cũ không xác thực được lịch sử, kể cả khi kết quả tạo bảng trên DB trống giống nhau.

| Phạm vi | Mục đích | Điểm cần kiểm tra |
|---|---|---|
| V1–V16 | Schema gốc, chuẩn hóa dữ liệu và chỉ mục | Cơ sở để kiểm thử nâng cấp có dữ liệu. |
| V17–V22 | Idempotency, lịch xe, outbox, tìm chuyến, tiền và vòng đời | Trước V18 kiểm tra lịch xe trùng và quyền tạo `btree_gist`. |
| V23–V26 | Thu hồi phiên, đặt lại mật khẩu, hoàn tiền và giữ ghế | Phân biệt thời hạn giữ chỗ với thời điểm đặt vé. |
| V27–V30 | Giờ Việt Nam, refresh token và TOTP | V27 chuyển dữ liệu cũ đúng một lần. V30 tách khóa chờ xác nhận. |
| V31–V32 | Bỏ `SUPER_ADMIN` và lưu sức chứa theo chuyến | Mọi script tạo chuyến phải điền `seat_capacity`. |
| V33–V34 | Hàng đợi email và sự kiện audit | Xả hàng đợi cũ trước V33. Chuẩn bị quyền ghi và quyền migration của DB audit. |
| V35 | Thu hồi phiên quản trị cũ | Giữ yếu tố TOTP đã xác nhận và đăng nhập lại. |

## Kiểm chứng nâng cấp

- [MigrationPreflightIntegrationTest](../../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) kiểm tra quyền và kết nối hai DB trước khi Flyway thay đổi schema.
- [FlywayUpgradeIntegrationTest](../../../src/test/java/com/example/busbooking/integration/FlywayUpgradeIntegrationTest.java) kiểm tra cài mới, nâng cấp dữ liệu từ V16, tính sức chứa ở V32 và thu hồi phiên ở V35.
- [Danh sách từng migration](../../02-database-design.md#26-migration-phase-2-v17v35) và [hướng dẫn nâng cấp](../what-changed.md#6-nâng-cấp-từ-v16-lên-v35) mô tả điều kiện vận hành.

Các thay đổi schema tiếp theo dùng phiên bản mới. DB audit có lịch sử riêng trong [db/audit](../../../src/main/resources/db/audit/).
