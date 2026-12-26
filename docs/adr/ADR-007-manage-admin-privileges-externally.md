# ADR-007 — Cấp quyền ADMIN

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập)

Cấp, thu quyền và khôi phục thiết lập 2FA bằng quy trình vận hành có quyền DB riêng.

## Bối cảnh (Context)

`GUEST` là trạng thái chưa đăng nhập. Hai vai trò tài khoản phục vụ đặt vé và quản trị là `USER` và `ADMIN`. API nghiệp vụ không cấp hoặc thu hồi quyền quản trị.

## Quyết định (Decision)

- Identity tạo `roles` với ràng buộc `ck_roles_name` trong [V1](../../src/main/resources/db/migration/V1__identity.sql).
- Người vận hành dùng [script SQL](../../deploy/admin-account.sql) để cấp hoặc thu quyền. Script thu hồi phiên và ghi audit theo mã yêu cầu trong cùng giao dịch.
- `ADMIN` phải hoàn tất thiết lập 2FA và đăng nhập lại trước khi dùng API quản trị.
- Lần thiết lập đầu tiên cần mã dùng một lần do script sinh khi `grant` hoặc `recover`, hạn 24 giờ. [V1](../../src/main/resources/db/migration/V1__identity.sql) chỉ lưu SHA-256, không cấp cho tài khoản ứng dụng quyền ghi hai cột này và xóa mã bằng trigger khi 2FA được bật.
- [V1](../../src/main/resources/db/migration/V1__identity.sql) bảo đảm quyết định này ngay tại PostgreSQL, không chỉ ở mã Java:
  - Tài khoản ứng dụng chỉ có `UPDATE` theo cột trên `users`, không gồm `role_id`. JPA cũng ánh xạ `role_id` với `updatable = false`.
  - Trigger `trg_users_guard_role` từ chối việc tạo tài khoản khác `USER` hoặc đổi vai trò khi người thực hiện không thuộc role chủ sở hữu bảng.
  - [V5](../../src/main/resources/db/migration/V5__audit.sql) tạo trigger `trg_users_audit_role_change` ghi `admin.role_changed` kèm `session_user` cho thay đổi vai trò không đi qua script, nên đổi vai trò bằng SQL trực tiếp vẫn để lại dấu vết. Trigger nhận biết script qua biến phiên `busbooking.change_ref`, nên phiên chủ sở hữu tự đặt biến này thì không sinh sự kiện.
  - `MigrationPreflight` từ chối triển khai khi tài khoản ứng dụng còn quyền `UPDATE` trên `users.role_id`.

## Hệ quả (Consequences)

Thay đổi vai trò cần quyền vận hành DB, cụ thể là role chủ sở hữu bảng `users`. Chiếm được tiến trình backend cũng không tự cấp được ADMIN, vì backend chỉ giữ credential của tài khoản ứng dụng (credential Flyway chỉ cấp cho bước migrate, xem [07 §7.2](../07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql)). Khi DB dev hoặc test dùng chung một role cho Flyway và ứng dụng, các ràng buộc này không có tác dụng. Kiểm thử tích hợp kiểm tra ràng buộc vai trò, bề mặt API và điều kiện 2FA. Xem [quy trình cấp quyền và khôi phục](../07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration).

## Kiểm chứng (Compliance)

Đối chiếu luồng thiết lập 2FA và điều kiện sử dụng API quản trị sau khi cấp quyền. Xem [`AdminEnrollmentIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java). [`MigrationPreflightIntegrationTest`](../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) dùng hai role tách biệt để kiểm tra tài khoản ứng dụng không tạo hay nâng được ADMIN, thay đổi vai trò trực tiếp được ghi audit và preflight từ chối khi có quyền `UPDATE (role_id)`.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
