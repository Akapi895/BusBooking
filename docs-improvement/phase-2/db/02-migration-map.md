# 2. Khởi tạo và phân quyền PostgreSQL

[Một chuỗi Flyway](../../02-database-design.md#26-migration-theo-module) tạo 13 bảng nghiệp vụ trong `public` và bảng `audit.audit_log`. Lịch sử nằm ở `public.flyway_schema_history`. Ba module `discovery`, `workflows` và `platform` không sở hữu bảng.

| Migration | Nội dung |
|---|---|
| V1 · Identity | Tài khoản, hai vai trò, xác thực, 2FA và phiên |
| V2 · Catalogue | Địa điểm, tuyến, nhà xe và phương tiện |
| V3 · Core | Chuyến, vé, tồn ghế, kiểm tra tiền vé, hạn giữ ghế, hoàn tiền, idempotency và `btree_gist` |
| V4 · Notification | Hàng đợi email có mã hóa |
| V5 · Audit | Nhật ký, trigger chống sửa, hàm dọn sự kiện quá 90 ngày và phân quyền cho ứng dụng |

## Trước lần chạy đầu tiên

Khởi tạo trên DB trống. Bộ migration gồm năm file theo module. Nếu lịch sử hoặc checksum khác, cần dùng DB mới hoặc tạo lại DB phát triển sau khi xác nhận dữ liệu có thể xóa. Backend không tự reset DB. Không dùng `repair` để bỏ qua checksum.

1. Docker Compose khởi tạo `busbooking_user` làm chủ database và [tạo `busbooking_app`](../../../deploy/postgres/01-runtime.sh) trên volume trống. Cấu hình `DB_MIGRATION_PASSWORD` và `DB_PASSWORD` khác nhau trong `.env`.
2. Với PostgreSQL quản lý riêng, tạo tài khoản LOGIN thường cho runtime, không cấp quyền sở hữu hoặc thành viên của role chạy Flyway. Đặt `DB_USERNAME` và `DB_PASSWORD` cho runtime. Đặt `DB_MIGRATION_USERNAME` và `DB_MIGRATION_PASSWORD` cho chủ DB. Cả hai dùng cùng `DB_URL`. Role ứng dụng dùng tên chữ, số và dấu gạch dưới.
3. Tài khoản Flyway cần quyền tạo schema, bảng, hàm, trigger và extension `btree_gist`. [Preflight](../../../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra kết nối và quyền trước migration. V5 cấp quyền cho placeholder `app_role` lấy từ `spring.datasource.username`. Sau migration, backend kiểm tra quyền đọc và ghi audit. Khi thêm bảng nghiệp vụ ở phiên bản tiếp theo, cấp quyền phù hợp trong chính migration đó.
4. Với `prod`, chỉ chạy `classpath:db/migration` và dùng hai tài khoản riêng. Cập nhật biến môi trường và DB đích trước khi bật triển khai tự động trên Render. DB trống chỉ có hai vai trò `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập. Xem [cấp quyền ADMIN](../../06-running-guide.md#69-quản-trị-tài-khoản-admin).
5. Trong môi trường `dev` và `test` cô lập có thể dùng chung một tài khoản sở hữu DB. Chế độ này chỉ kiểm tra được trigger, không kiểm chứng ranh giới quyền như khi chạy Compose.

## Dữ liệu mẫu

Profile `dev` dùng hai repeatable script, lần lượt nạp `db/catalogue` và `db/seed`. Chỉ chạy lại khi checksum thay đổi. Mã chuyến mẫu gồm ngày Việt Nam, số hướng tuyến và khung giờ. Giữ nguyên ID hành lang khi sửa danh mục. Vé mẫu chỉ trừ ghế với các bản ghi `CONFIRMED` vừa tạo.

[FlywaySchemaIntegrationTest](../../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) kiểm tra cài mới, chạy lại, cửa sổ lịch sau 1, 7 và 30 ngày, thay đổi sức chứa xe, giữ dữ liệu đã sửa, từ chối checksum sai và thu hồi phiên khi thay đổi TOTP.
