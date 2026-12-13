# 2. Khởi tạo và phân quyền PostgreSQL

[Một chuỗi Flyway](../../02-database-design.md#26-migration-theo-module) tạo 13 bảng nghiệp vụ trong `public` và bảng `audit.audit_log`. Lịch sử nằm ở `public.flyway_schema_history`. Ba module `discovery`, `workflows` và `platform` không sở hữu bảng.

| Migration | Nội dung |
|---|---|
| V1 · Identity | Tài khoản, hai vai trò, xác thực, 2FA và phiên |
| V2 · Catalogue | Địa điểm, tuyến, nhà xe và phương tiện |
| V3 · Core | Chuyến, vé, tồn ghế, idempotency và `btree_gist` |
| V4 · Notification | Hàng đợi email có mã hóa |
| V5 · Audit | Nhật ký, trigger chống sửa và phân quyền cho ứng dụng |
| V6 · Booking | Sửa thời gian dữ liệu mẫu và ràng buộc tiền, thời hạn giữ ghế, thời điểm hoàn tiền |
| V7 · Audit | Hàm dọn sự kiện quá 90 ngày, chỉ cho ứng dụng gọi theo lô giới hạn |

## Trước lần chạy đầu tiên

DB đã chạy V1–V5 theo module có thể nâng cấp trực tiếp lên V7. Giữ nguyên lịch sử và tài khoản. V6 chỉ sửa dữ liệu mẫu nhận diện qua mã chuyến, email và mã vé. Nếu dữ liệu nghiệp vụ vi phạm ràng buộc, V6 rollback để đối soát trước khi chạy lại. Khi cài mới, dùng DB trống. Nếu lịch sử Flyway đã khác, kể cả bản V5 dùng hai database trước đây, cần tạo lại DB phát triển hoặc chọn DB mới. Việc tạo lại DB sẽ mất dữ liệu. Không dùng `repair` để bỏ qua checksum. Không reset tự động khi khởi động.

1. Docker Compose khởi tạo `busbooking_user` làm chủ database và [tạo `busbooking_app`](../../../deploy/postgres/01-runtime.sh) trên volume trống. Cấu hình `DB_MIGRATION_PASSWORD` và `DB_PASSWORD` khác nhau trong `.env`.
2. Với PostgreSQL quản lý riêng, tạo tài khoản LOGIN thường cho runtime, không cấp quyền sở hữu hoặc thành viên của role chạy Flyway. Đặt `DB_USERNAME` và `DB_PASSWORD` cho runtime. Đặt `DB_MIGRATION_USERNAME` và `DB_MIGRATION_PASSWORD` cho chủ DB. Cả hai dùng cùng `DB_URL`. Role ứng dụng dùng tên chữ, số và dấu gạch dưới.
3. Tài khoản Flyway cần quyền tạo schema, bảng, hàm, trigger và extension `btree_gist`. [Preflight](../../../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra kết nối và quyền trước migration. V5 cấp quyền cho placeholder `app_role` lấy từ `spring.datasource.username`. Sau migration, backend kiểm tra quyền đọc và ghi audit. Khi thêm bảng nghiệp vụ ở phiên bản tiếp theo, cấp quyền phù hợp trong chính migration đó.
4. Với `prod`, chỉ chạy `classpath:db/migration` và dùng hai tài khoản riêng. Cập nhật biến môi trường và DB đích trước khi bật triển khai tự động trên Render. DB trống chỉ có hai vai trò `USER` và `ADMIN`. `GUEST` là trạng thái chưa đăng nhập. Xem [cấp quyền ADMIN](../../06-running-guide.md#69-quản-trị-tài-khoản-admin).
5. Trong môi trường `dev` và `test` cô lập có thể dùng chung một tài khoản sở hữu DB. Chế độ này chỉ kiểm tra được trigger, không kiểm chứng ranh giới quyền như khi chạy Compose.

## Dữ liệu mẫu

Profile `dev` dùng hai repeatable script, lần lượt nạp `db/catalogue` và `db/seed`. Chỉ chạy lại khi checksum thay đổi. Mã chuyến mẫu gồm ngày Việt Nam, số hướng tuyến và khung giờ. Giữ nguyên ID hành lang khi sửa danh mục. Vé mẫu chỉ trừ ghế với các bản ghi `CONFIRMED` vừa tạo.

[FlywaySchemaIntegrationTest](../../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) kiểm tra cài mới, chạy lại, cửa sổ lịch sau 1, 7 và 30 ngày, thay đổi sức chứa xe, giữ dữ liệu đã sửa, từ chối checksum sai và thu hồi phiên khi thay đổi TOTP.
