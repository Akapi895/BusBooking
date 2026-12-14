# Kiểm tra kế hoạch truy vấn PostgreSQL trên schema V8

Chỉ chạy trên DB tạm có thể bỏ sau kiểm thử. Script tạo dữ liệu ghi thêm chuyến và vé. Script so sánh chỉ mục dùng `DROP INDEX` trong giao dịch và giữ khóa đến khi `ROLLBACK`. Không chạy trên DB dùng chung.

Kịch bản này đo các câu SQL của schema hiện tại. [Số liệu lịch sử V22](../../docs-improvement/08-verification-and-validation.md#kế-hoạch-truy-vấn-sql) dùng bộ dữ liệu và tập chỉ mục khác.

## Chuẩn bị

Dùng PostgreSQL 16 với DB riêng đã áp dụng [V1–V8](../../docs-improvement/04-database-design.md#46-migration-theo-module), [danh mục mẫu](../../src/main/resources/db/catalogue/R__demo_catalogue.sql) và [dữ liệu dev](../../src/main/resources/db/seed/R__dev_seed_data.sql). Dừng ứng dụng trước khi đo để các job nền không thay đổi dữ liệu.

Từ thư mục gốc repo, chạy bằng `psql` trong Linux hoặc container PostgreSQL. Thay `busbooking_explain` bằng tên DB tạm đã chuẩn bị. Giữ năm file SQL trong cùng thư mục để `\ir` tìm được hai file truy vấn con.

```sh
psql -X -v ON_ERROR_STOP=1 -1 -d busbooking_explain -f load-tests/sql/scale-explain-data.sql
psql -X -v ON_ERROR_STOP=1 -d busbooking_explain -f load-tests/sql/explain-phase2-indexes.sql
psql -X -v ON_ERROR_STOP=1 -d busbooking_explain -f load-tests/sql/explain-admin-and-fk-queries.sql
```

Chạy [script tạo dữ liệu](../../load-tests/sql/scale-explain-data.sql) một lần trên mỗi DB mới, với `-1` để giữ bảng tạm trong cùng giao dịch. Script sinh thêm 75 chuyến cho mỗi xe đã có chuyến, gắn 200.000 vé vào các chuyến mới và trừ số ghế của vé `HELD` hoặc `CONFIRMED`. Đối soát cả vé mẫu và nhóm chuyến mới.

## Đọc kết quả

[So sánh chỉ mục](../../load-tests/sql/explain-phase2-indexes.sql) chạy [Q1–Q8](../../load-tests/sql/explain-phase2-queries.sql) hai lần có ghi kết quả sau các lượt làm nóng bộ nhớ đệm. Hai lượt dùng cùng schema V8. Lượt sau tạm bỏ chín chỉ mục trong giao dịch. Các lệnh cập nhật ở Q5–Q6 dùng savepoint để trả lại dữ liệu.

| Nhóm | Nội dung | Chỉ mục liên quan |
|---|---|---|
| Q1–Q2 | Tìm chuyến có và không lọc. `reservation` nhận ID tuyến từ `discovery`. | `idx_trips_bookable_route_departure`, `idx_trips_bookable_departure` |
| Q3–Q4 | Lịch sử vé của `USER` và số ghế đang được giữ hoặc đã xác nhận. | `idx_bookings_user_booked_at`, `idx_bookings_trip_status` |
| Q5 | Đổi trạng thái chuyến đã tới giờ đi hoặc giờ đến. | `idx_trips_scheduled_departure`, `idx_trips_in_progress_arrival` |
| Q6 | Khóa chuyến theo ID, bỏ qua dòng đã khóa, hết hạn giữ chỗ và hoàn ghế. | `idx_bookings_hold_expiry` |
| Q7–Q8 | Chọn job email đến hạn và xem lịch sử audit của một đối tượng. | `idx_notification_jobs_due`, `idx_audit_log_subject` |

[Truy vấn quản trị](../../load-tests/sql/explain-admin-and-fk-queries.sql) chạy [14 tình huống](../../load-tests/sql/explain-admin-and-fk-queries-body.sql) với `force_custom_plan` và `force_generic_plan`. So sánh trang booking, bộ lọc chuyến của `ADMIN`, kiểm tra phụ thuộc danh mục và kiểm tra trùng lịch xe. F5 và F5b tách truy vấn ở hai module.

## Cách diễn giải

Đọc `Execution Time`, số dòng, `Buffers` và loại scan. Chú ý số dòng thực tế ở cả hai lượt, nhất là khi hàng đợi trống. Đo riêng chi phí lọc, cập nhật và duy trì chỉ mục. Q1–Q2 đo câu lấy trang chuyến. [Truy vấn đếm tổng số chuyến](../../docs-improvement/adr/ADR-002-compose-trip-read-models.md#quyết-định-decision), thời gian gọi HTTP và ghép dữ liệu danh mục nằm ngoài phép đo này. Để kiểm tra SLO của ứng dụng, dùng [bộ nghiệm thu](../ACCEPTANCE.md).
