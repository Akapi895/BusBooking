# ADR-006 — Nhật ký kiểm toán trong schema audit

## Quyết định

Dùng `audit.audit_log` làm nguồn đối soát cho các thao tác nhạy cảm trong [BR-15](../../01-overview-and-requirements.md). Dữ liệu nghiệp vụ ở `public` và nhật ký ở `audit` dùng chung một PostgreSQL, một lịch sử Flyway và một pool kết nối ứng dụng. [V5](../../../src/main/resources/db/migration/V5__audit.sql) tạo schema, bảng, chỉ mục, trigger và cấp quyền.

## Khi nào sự kiện được lưu?

[JdbcAuditRecorder](../../../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java) chọn cách ghi theo lời gọi của nghiệp vụ. Chỉ nhìn `outcome` sẽ không xác định được giao dịch nào đã ghi sự kiện.

| Cách ghi | Thời điểm và xử lý lỗi | Ví dụ |
|---|---|---|
| `record` | Bắt buộc có giao dịch đang mở. Thay đổi nghiệp vụ và sự kiện cùng commit hoặc cùng rollback. Lỗi ghi chặn thao tác. | Cấp phiên đăng nhập, hủy chuyến, xác nhận hoàn tiền. |
| `recordOutcome` | Dùng giao dịch riêng. Ghi ngay khi không có đồng bộ giao dịch, hoặc ghi trong `afterCompletion` sau cả commit lẫn rollback. Lỗi khi ghi ngay được trả về cho mã gọi. Lỗi trong callback tạo log `audit_write_failed` và không được tự động thử lại. | Đăng nhập bị từ chối, refresh token không hợp lệ (`invalid`). |
| [Script quản trị](../../../deploy/admin-account.sql) | Ghi trực tiếp bằng SQL trong cùng giao dịch với thay đổi tài khoản và thu hồi phiên. | Cấp hoặc thu quyền `ADMIN`, khôi phục TOTP. |

Hai trường hợp `DENIED` vẫn dùng `record`. Khi phát hiện [dùng lại refresh token](../../../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java), hệ thống giữ kết quả thu hồi phiên. Khi [mã đặt lại mật khẩu sai](../../../src/main/java/com/example/busbooking/identity/internal/application/PasswordResetService.java), hệ thống giữ số lần thử sai nếu có cập nhật. Cả hai khai báo `noRollbackFor` cho ngoại lệ tương ứng.

## Sự kiện được ghi

| Nguồn | Hành động | Kết quả và phạm vi |
|---|---|---|
| identity | `auth.login` | `SUCCEEDED` hoặc `DENIED`. Lý do từ chối gồm `invalid_credentials`, `email_unverified`, `totp_required`, `security_state_changed` và `throttled`. `throttled` áp dụng cho giới hạn theo tài khoản. Bộ lọc theo IP chưa ghi sự kiện này. |
| identity | `auth.token_refreshed`, `auth.password_reset` | `SUCCEEDED` hoặc `DENIED`. Refresh phân biệt `invalid` và `reuse_detected`. Đặt lại mật khẩu ghi `invalid_code` khi mã sai. |
| identity | `auth.logout`, `auth.password_changed`, `auth.totp_setup`, `auth.totp_enabled` | `SUCCEEDED` |
| core | `booking.cancelled_by_admin`, `booking.refunded` | `SUCCEEDED` |
| workflows | `trip.created`, `trip.updated`, `trip.cancelled` | `SUCCEEDED` |
| workflows | `trip.cancellation_notice` | `FAILED` khi [thiếu tuyến hoặc email](../../../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) lúc chuẩn bị thông báo. Vé vẫn chờ hoàn tiền. Tra theo `subject_id` của booking và `metadata.trip_id`. Lỗi gửi SMTP được xử lý qua `notification_jobs`. |
| catalogue | `route.updated`, `vehicle.updated`, `operator.updated` | `SUCCEEDED` |
| Vận hành | `admin.role_granted`, `admin.role_revoked`, `admin.totp_recovered` | `SUCCEEDED`. Đối chiếu `metadata.change_ref` với yêu cầu vận hành và `metadata.db_role` với tài khoản PostgreSQL. |

## Truy vết và quyền riêng tư

- [Cấu trúc bảng](../../02-database-design.md#234-hàng-đợi-email-và-nhật-ký-kiểm-toán) phân biệt tác nhân (`actor_id`) và đối tượng (`subject_type`, `subject_id`). `event_id` là UUID duy nhất. Nhiều sự kiện có thể chung `request_id` từ `X-Request-Id`.
- Với đăng nhập bị từ chối và đặt lại mật khẩu, [AccountRef](../../../src/main/java/com/example/busbooking/identity/internal/application/AccountRef.java) dùng 12 ký tự hex đầu của SHA-256 trên email đã chuẩn hóa hoặc `invalid`. Chỉ dùng tham chiếu này để đối chiếu, vì có thể trùng.
- Không đưa email thô, mật khẩu, mã xác minh hay token vào nhật ký. [AuditEvent](../../../src/main/java/com/example/busbooking/audit/api/AuditEvent.java) giới hạn độ dài và chặn giá trị metadata giống email. Người viết mã vẫn phải chọn trường an toàn.

## Quyền và thời hạn lưu

[MigrationPreflight](../../../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) yêu cầu tách tài khoản ứng dụng và Flyway ngoài profile `dev`, `test`. Khi tách, tài khoản ứng dụng không được là thành viên của role Flyway. Sau migration, backend kiểm tra `USAGE` trên schema và `SELECT`, `INSERT` trên bảng. Với hai tài khoản riêng, backend từ chối khởi động nếu ứng dụng có `CREATE` trên schema `audit` hoặc `UPDATE`, `DELETE`, `TRUNCATE`, `TRIGGER` trên bảng.

Trigger chặn `UPDATE` và `TRUNCATE` ở mọi thời điểm. Chỉ tài khoản có quyền `DELETE` mới có thể xóa dòng thỏa `occurred_at < now() - interval '90 days'`. Ứng dụng không có quyền này khi tách role. Hệ thống chưa có tác vụ tự xóa.

## Đánh đổi và vận hành

Có thể [tra cứu bằng SQL](../../06-running-guide.md#tra-cứu-nhật-ký-kiểm-toán) ngay sau commit. Ghi trực tiếp loại bỏ hàng đợi chuyển nhật ký, nhưng nghiệp vụ và nhật ký cùng chịu ảnh hưởng khi PostgreSQL gặp sự cố hoặc được phục hồi. Chủ sở hữu vẫn có thể thay đổi bảng và trigger.

Logger `security.audit` phục vụ chẩn đoán. Java phát log sau `INSERT`, trước commit, nên giao dịch rollback vẫn có thể để lại dòng log. Script SQL không đi qua logger này. [Chính sách xoay file](../../../deploy/observability/README.md) độc lập với thời hạn bảo vệ dữ liệu trong PostgreSQL.
