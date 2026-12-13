# ADR-007 — Bỏ vai trò SUPER_ADMIN, tài khoản cũ chuyển thành ADMIN

## Bối cảnh

Phạm vi nghiệp vụ chỉ có hai vai trò: `USER` và `ADMIN`. Tài khoản `ADMIN` được cấp ngoài hệ thống. Vai trò `SUPER_ADMIN` và API nâng/hạ vai trò vì vậy bị loại bỏ. DB đang chạy có thể còn tài khoản `SUPER_ADMIN`, vì migration V11 cho phép tạo một tài khoản như vậy. Có ba lựa chọn cho các tài khoản này:

| Lựa chọn | Hệ quả |
|---|---|
| Chuyển thành ADMIN | Người vận hành giữ nguyên quyền quản trị nghiệp vụ. ADMIN có cùng quyền với SUPER_ADMIN, trừ API đổi vai trò đã bị bỏ |
| Vô hiệu hóa tài khoản | Hệ thống có thể không còn tài khoản `ADMIN` nào cho tới khi được cấp lại bằng SQL |
| Cho migration thất bại | Buộc vận hành xử lý tay trước khi nâng cấp, và chặn việc triển khai |

## Quyết định

Chọn **chuyển thành ADMIN**. Migration V31:

1. đổi `role_id` của các tài khoản `SUPER_ADMIN` thành `ADMIN`;
2. tăng `token_version` để mọi access token cấp dưới vai trò cũ bị từ chối ngay;
3. xóa các refresh token được cấp trước lần tăng `token_version` đó;
4. bỏ index `uk_users_single_super_admin` và dòng vai trò `SUPER_ADMIN`;
5. siết ràng buộc `ck_roles_name` chỉ còn `('USER', 'ADMIN')`.

Nếu DB không có tài khoản `SUPER_ADMIN`, V31 chỉ bỏ vai trò. Route `PUT /api/admin/users/{userId}/role` bị xóa khỏi API.

## Hệ quả

- Không tài khoản nào được tăng quyền thực tế. Tài khoản cũ chỉ mất quyền đổi vai trò, vốn đã nằm ngoài phạm vi.
- Phiên cũ bị thu hồi, nên tài khoản vừa chuyển sang `ADMIN` phải đăng nhập lại.
- Người vận hành cấp hoặc thu quyền `ADMIN` qua [script SQL](../../../deploy/admin-account.sql). Script thu hồi phiên cũ và ghi audit theo mã yêu cầu trong cùng transaction.
- Hai test kiểm chứng quyết định này:
  - test tích hợp: không thể chèn vai trò `SUPER_ADMIN` và không còn route đổi vai trò;
  - test bề mặt API: danh sách route không còn route đổi vai trò.

  Chưa có test nâng cấp riêng cho trường hợp DB cũ còn tài khoản `SUPER_ADMIN`.
