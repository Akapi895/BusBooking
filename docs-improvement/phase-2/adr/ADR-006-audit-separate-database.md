# ADR-006 — Audit: staging trong transaction, lưu chính thức ở PostgreSQL riêng chỉ ghi thêm

## Bối cảnh

Hệ thống cần một nhật ký kiểm toán đáng tin cậy cho các thao tác nhạy cảm như đăng nhập, đổi mật khẩu, quản trị chuyến và hoàn tiền. Có ba ràng buộc:

- Sự kiện phải commit cùng thay đổi mà nó mô tả. Không được có thay đổi mất sự kiện, cũng không được có sự kiện cho thay đổi đã rollback.
- Người có quyền ghi vào DB ứng dụng không được sửa hay xóa lịch sử kiểm toán.
- Nhật ký không được chứa dữ liệu cá nhân thô.

Một logger ghi file rời rạc không đáp ứng được cả ba.

## Quyết định

- **Hai cách ghi** qua `audit.api.AuditRecorder`:
  - `record(event)`: `MANDATORY`, ghi vào `audit_events` trong transaction của thay đổi. Ghi lỗi thì thay đổi rollback.
  - `recordOutcome(event)`: cho sự kiện bị từ chối hoặc thất bại (đăng nhập sai, mã sai, refresh không hợp lệ). Ghi trong transaction riêng sau khi transaction của request kết thúc, hoặc ghi ngay nếu không có transaction.
    `StagingAuditRecorder` dùng `REQUIRES_NEW` cho riêng đường ghi này vì Spring có thể vẫn giữ kết nối cũ trong `afterCompletion`. Khi nhiều request cùng rollback, pool chính cần đủ kết nối trống cho bước ghi này. Nếu ghi trong callback thất bại, kiểm tra log `audit_staging_failed`.
- **Nội dung sự kiện** (`AuditEvent`):
  - gồm action, outcome (`SUCCEEDED`, `DENIED`, `FAILED`), actor, đối tượng và metadata ngắn;
  - giá trị có dạng email bị từ chối; email đăng nhập chỉ lưu dưới dạng tham chiếu băm;
  - recorder tự điền actor, request ID, event ID và thời điểm.
- **Chuyển sang DB audit:** `AuditDeliveryWorker` claim tối đa 200 sự kiện bằng `SKIP LOCKED` và lease, rồi ghi sang DB audit khi không có transaction ứng dụng nào mở. Gửi thành công thì xóa khỏi staging. Gửi lỗi thì thử lại với backoff tối đa 5 phút và không bao giờ bỏ sự kiện.
- **DB audit riêng** (bảng `audit_log`, migration `db/audit`):
  - kết nối qua pool riêng, cố ý không phải `DataSource` bean, nên không thể tham gia transaction ứng dụng;
  - `event_id` duy nhất, nên gửi lại không tạo bản trùng;
  - tài khoản ghi chỉ có INSERT và SELECT;
  - trigger chặn UPDATE, TRUNCATE và DELETE, trừ bản ghi quá 90 ngày.
- **Giám sát:**
  - Lần lỗi đầu và lần phục hồi của một đợt sink hỏng được ghi thành sự kiện vận hành (`audit.delivery_failed`, `audit.delivery_recovered`).
  - Có counter `audit.delivery.failures` và gauge `audit.staging.backlog`, cùng hai cảnh báo Prometheus.

## Sự kiện được ghi

| Module | Sự kiện |
|---|---|
| identity | `auth.login` (thành công hoặc bị từ chối kèm lý do), `auth.token_refreshed` (gồm cả phát hiện dùng lại), `auth.logout`, `auth.password_changed`, `auth.password_reset`, `auth.totp_setup`, `auth.totp_enabled`, `auth.totp_disabled` |
| core | `booking.cancelled_by_admin`, `booking.refunded` |
| workflows | `trip.created`, `trip.updated`, `trip.cancelled`, `trip.cancellation_notice` (FAILED nếu thiếu tuyến hoặc email, đối soát theo booking ID và trip ID. Khoản hoàn tiền vẫn ở trạng thái chờ) |
| catalogue | `route.updated`, `vehicle.updated`, `operator.updated` |
| audit | `audit.delivery_failed`, `audit.delivery_recovered` |

## Hệ quả

- Thao tác được audit không thể thành công nếu không lưu được sự kiện của nó. Sự kiện từ chối vẫn được lưu khi request rollback.
- Lịch sử kiểm toán tách khỏi DB ứng dụng và chỉ ghi thêm. Thao tác vận hành ngoài ứng dụng (cấp hoặc thu quyền ADMIN bằng SQL) không có trong nhật ký này.
- Chưa có: API tra cứu cho người kiểm toán, job dọn bản ghi quá 90 ngày, audit cho thao tác tạo mới danh mục.
- Profile `dev` và `test` dùng chính DB ứng dụng làm DB audit, với bảng và lịch sử Flyway riêng. Môi trường khác bắt buộc cấu hình DB audit riêng.
