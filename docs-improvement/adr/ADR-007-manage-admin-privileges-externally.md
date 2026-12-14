# ADR-007 — Cấp quyền ADMIN ngoài ứng dụng

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

`GUEST` là trạng thái chưa đăng nhập. Hai vai trò tài khoản phục vụ đặt vé và quản trị là `USER` và `ADMIN`. API nghiệp vụ không cấp hoặc thu hồi quyền quản trị.

## Quyết định (Decision)

- Identity tạo `roles` với ràng buộc `ck_roles_name` trong [V1](../../src/main/resources/db/migration/V1__identity.sql).
- Người vận hành dùng [script SQL](../../deploy/admin-account.sql) để cấp hoặc thu quyền. Script thu hồi phiên và ghi audit theo mã yêu cầu trong cùng giao dịch.
- `ADMIN` phải hoàn tất thiết lập 2FA và đăng nhập lại trước khi dùng API quản trị.

## Hệ quả (Consequences)

Thay đổi vai trò cần quyền vận hành DB. Kiểm thử tích hợp kiểm tra ràng buộc vai trò, bề mặt API và điều kiện 2FA. Xem [quy trình cấp quyền và khôi phục](../07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration).

## Kiểm chứng (Compliance)

Đối chiếu luồng thiết lập 2FA và điều kiện sử dụng API quản trị sau khi cấp quyền. Xem [`AdminEnrollmentIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-06](../02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
