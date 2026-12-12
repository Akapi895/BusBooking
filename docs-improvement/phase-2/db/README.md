# Phase 2 — Database

Hồ sơ kiểm chứng database của Phase 2: schema đã đổi gì so với upstream và để làm gì, code có khớp schema không, và schema có đáp ứng yêu cầu nghiệp vụ lẫn mục tiêu hiệu năng không. Thiết kế schema hiện hành (bảng, cột, ràng buộc) vẫn nằm ở [`02-database-design.md`](../../02-database-design.md); các file ở đây là bằng chứng đối chiếu.

| File | Nội dung |
|---|---|
| [01 — Upstream và hiện tại](01-upstream-vs-current.md) | Diff catalog V1–V16 ↔ V1–V20; mục đích từng thay đổi, gắn FR/BR; độ chính xác của `docs-upstream/02` |
| [02 — Bản đồ migration](02-migration-map.md) | 13 file V17–V29 cũ → 4 file V17–V20; bằng chứng schema không đổi; cách nâng cấp DB đang ở V29 cũ |
| [03 — Đồng bộ code ↔ schema](03-code-schema-sync.md) | Bảng ↔ entity/JDBC, enum ↔ CHECK, ràng buộc ↔ code xử lý vi phạm; lỗi M1–M7 đã sửa kèm test |
| [04 — Truy vết yêu cầu](04-requirements-traceability.md) | FR-01..24, BR-01..20 và SLO hiệu năng ↔ ràng buộc DB, index, code, test, số đo |
| [05 — Index và hiệu năng](05-index-performance.md) | 13 index V19 và truy vấn dùng chúng; `EXPLAIN ANALYZE` có/không index; chi phí ghi; truy vấn quản trị và quyết định không thêm V21 |

## Kết luận nhanh

- **Schema:** hiện tại 13 bảng, upstream 9. Phase 2 chỉ *thêm* (4 bảng với 26 cột, 8 cột trên bảng cũ, 18 ràng buộc, 18 index, extension `btree_gist`) và nới rộng hai định nghĩa (`total_amount`, `ck_bookings_status`); không xóa gì.
- **Migration:** 4 file V17–V20 tạo schema giống hệt 13 file cũ (test so `pg_catalog`). DB đang ở V29 cũ cần chạy script nắn lịch sử một lần.
- **Code ↔ schema:** khớp ở kiểu, độ dài, `NOT NULL`, enum ↔ CHECK, giờ Việt Nam. Tìm và sửa 6 lỗi (M1–M5, M7); lỗi nặng nhất là vi phạm ràng buộc chống trùng lịch xe trả `500` thay vì `409`.
- **Hiệu năng:** mọi truy vấn trong luồng khách và job nền dùng index V19, nhanh hơn 15–230× so với bộ index upstream ở 50.000 chuyến/200.000 vé. Truy vấn quản trị và kiểm tra khóa ngoại đều dưới 50 ms nên không thêm index.

## Chạy lại

Tất cả trên PostgreSQL 16 dùng riêng cho kiểm thử, ví dụ container `busbooking-test-db` ở [`06-running-guide.md` mục 6.7](../../06-running-guide.md). Không chạy trên DB có dữ liệu cần giữ.

```powershell
# 1. Test (gồm FlywayUpgradeIntegrationTest và các test M1–M4)
.\mvnw.cmd -B verify

# 2. DB scratch V1–V20 + dữ liệu demo + dữ liệu lớn, rồi đo index
psql "<scratch-db>" -1 -v ON_ERROR_STOP=1 -f src/main/resources/db/catalogue/R__demo_catalogue.sql
psql "<scratch-db>" -1 -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/R__dev_seed_data.sql
psql "<scratch-db>" -1 -v ON_ERROR_STOP=1 -f load-tests/sql/scale-explain-data.sql
psql "<scratch-db>" -X -v ON_ERROR_STOP=1 -f load-tests/sql/explain-phase2-indexes.sql
psql "<scratch-db>" -X -v ON_ERROR_STOP=1 -f load-tests/sql/explain-admin-and-fk-queries.sql
```

Diff catalog upstream ↔ hiện tại (mục 01): dựng hai DB trống, chạy `V1`–`V16` vào DB thứ nhất và `V1`–`V20` vào DB thứ hai bằng `psql -1 -f`, rồi so kết quả của truy vấn sau trên hai DB:

```sql
SELECT 'col ' || c.relname || '.' || a.attname || ' ' || format_type(a.atttypid, a.atttypmod)
       || CASE WHEN a.attnotnull THEN ' NOT NULL' ELSE '' END
       || coalesce(' DEFAULT ' || pg_get_expr(d.adbin, d.adrelid), '')
  FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid JOIN pg_namespace n ON n.oid = c.relnamespace
  LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
 WHERE n.nspname = 'public' AND c.relkind = 'r' AND a.attnum > 0 AND NOT a.attisdropped
UNION ALL
SELECT 'con ' || c.relname || '.' || con.conname || ' ' || pg_get_constraintdef(con.oid)
  FROM pg_constraint con JOIN pg_class c ON c.oid = con.conrelid JOIN pg_namespace n ON n.oid = c.relnamespace
 WHERE n.nspname = 'public'
UNION ALL SELECT 'idx ' || indexname || ' ' || indexdef FROM pg_indexes WHERE schemaname = 'public'
UNION ALL SELECT 'ext ' || extname FROM pg_extension
ORDER BY 1;
```
