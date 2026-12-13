# ADR-007 — Cấp quyền ADMIN ngoài ứng dụng

## Bối cảnh

`GUEST` là trạng thái chưa đăng nhập. Hai vai trò tài khoản phục vụ đặt vé và quản trị là `USER` và `ADMIN`. API nghiệp vụ không cấp hoặc thu hồi quyền quản trị.

## Quyết định

- Identity tạo `roles` với ràng buộc `ck_roles_name` trong [V1](../../../src/main/resources/db/migration/V1__identity.sql).
- Người vận hành dùng [script SQL](../../../deploy/admin-account.sql) để cấp hoặc thu quyền. Script thu hồi phiên và ghi audit theo mã yêu cầu trong cùng giao dịch.
- `ADMIN` phải hoàn tất thiết lập 2FA và đăng nhập lại trước khi dùng API quản trị.

## Hệ quả

Thay đổi vai trò cần quyền vận hành DB. Kiểm thử tích hợp kiểm tra ràng buộc vai trò, bề mặt API và điều kiện 2FA. Xem [quy trình cấp quyền và khôi phục](../../06-running-guide.md#69-quản-trị-tài-khoản-admin).
