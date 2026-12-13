# PostgreSQL và mã nguồn Phase 2

Hồ sơ đối chiếu cấu trúc PostgreSQL của năm module sở hữu dữ liệu với thiết kế gốc.

| Câu hỏi | Tài liệu |
|---|---|
| Schema thay đổi ra sao từ bản gốc? | [01 · So sánh hai schema](01-upstream-vs-current.md) |
| Cần chuẩn bị gì khi cài mới? | [02 · Khởi tạo và phân quyền](02-migration-map.md) |
| Lỗi PostgreSQL được xử lý ở đâu? | [03 · Đối chiếu Java và schema](03-code-schema-sync.md) |
| Yêu cầu nào được kiểm chứng ở từng module? | [04 · Truy vết yêu cầu](04-requirements-traceability.md) |
| Làm sao kiểm tra các chỉ mục? | [05 · Kế hoạch truy vấn](05-index-performance.md) |

## Cách kiểm tra

- Chạy `mvn -B verify` với PostgreSQL kiểm thử và Redis theo [hướng dẫn chạy](../../06-running-guide.md). Các bài kiểm thử dùng DB `busbooking_test`.
- Dùng **DB tạm riêng** cho các script SQL. Bộ dữ liệu và lệnh đo nằm trong [hướng dẫn EXPLAIN](05-index-performance.md).
- Đối chiếu [thiết kế DB](../../02-database-design.md) và [ERD](../diagrams/erd/README.md) khi thay đổi entity hoặc thêm migration.
