# ADR-005 — Một hàng đợi email `notification_jobs` thuộc Notification

## Bối cảnh

Trước đây có ba đường gửi email khác nhau:
- Outbox OTP ghi và JOIN bảng tài khoản của Identity.
- Thông báo hủy chuyến claim trên các cột `bookings.notice_*` và JOIN sáu bảng của Core, Identity và Catalogue.
- Email đặt lại mật khẩu gửi đồng bộ, không qua hàng đợi.

Kết quả là Identity và Notification phụ thuộc vòng, còn Notification đọc bảng của ba module khác.

## Quyết định

- **Hợp đồng enqueue:**
  - `notification.api.NotificationCommands.enqueue(NotificationRequest)` dùng `MANDATORY`: yêu cầu gửi được ghi trong transaction của bên gọi, nên rollback thì không có email nào được gửi.
  - Mỗi loại có factory riêng: `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED`.
  - `supersedeKey` (ví dụ `verify-email:<userId>`) kết thúc các job cùng key còn chờ.
- **Lưu trữ:** bảng `notification_jobs` (V33) chỉ lưu `kind` ở dạng rõ. Người nhận và dữ liệu được mã hóa AES-GCM bằng `OTP_OUTBOX_SECRET`, với dữ liệu liên kết là `kind`.
- **Gửi:**
  - Một worker duy nhất: `SKIP LOCKED`, lease 60 s, tối đa 8 lần, backoff 5 s → 120 s.
  - Job hết hạn (ví dụ OTP đã quá hạn) thì không gửi.
  - Job đã kết thúc được xóa sau một ngày.
- **Dữ liệu do bên gọi chuẩn bị:**
  - Identity tự ghi challenge OTP và đặt lại mật khẩu trong transaction của mình, cùng lúc enqueue. Email đặt lại mật khẩu chuyển sang bất đồng bộ.
  - Email hủy chuyến do Workflows enqueue. Email người nhận lấy qua `IdentityQueries`, tên tuyến lấy qua `CatalogueQueries`.

## Hệ quả

- Notification chỉ đọc và ghi bảng của chính nó, và không còn phụ thuộc vòng.
- Mã OTP có hiệu lực ngay khi phát hành, không đợi gửi xong. Gửi lại mã thì mã cũ hết hiệu lực ngay, kể cả khi email mới chưa tới.
- Kết quả cuối của một job (đã gửi, bị thay thế, hết hạn, thất bại) chưa được lưu riêng, và chưa có cảnh báo cho job thất bại hẳn.
- Bảng `verification_outbox` và các cột `bookings.notice_due_at`, `notice_attempts` không còn được đọc hay ghi.
  - Trước khi nâng cấp phải xả hết hàng đợi cũ.
  - Một migration sau sẽ xóa chúng, khi không còn cần rollback về bản trước.
