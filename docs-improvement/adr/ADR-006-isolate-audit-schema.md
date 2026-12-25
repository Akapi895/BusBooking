# ADR-006 — Schema nhật ký kiểm toán

**Trạng thái** · Accepted · **ASR liên quan** · [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)

Lưu nhật ký trong schema `audit` của PostgreSQL dùng chung và giới hạn quyền sửa, xóa.

## Bối cảnh (Context)

[BR-15](../01-overview-and-requirements.md) yêu cầu truy vết các thao tác nhạy cảm. Từ yêu cầu này có hai đòi hỏi:

1. Với một số thay đổi, nếu không ghi được nhật ký thì thay đổi đó phải bị hủy.
2. Một lần truy cập bị từ chối vẫn phải để lại dấu vết, kể cả khi giao dịch nghiệp vụ bị rollback.

## Quyết định (Decision)

Lưu nhật ký trong bảng `audit.audit_log`, đặt cùng cơ sở dữ liệu PostgreSQL với dữ liệu nghiệp vụ (`public`). Hai schema dùng chung một lịch sử Flyway và một pool kết nối. [V5](../../src/main/resources/db/migration/V5__audit.sql) tạo schema, bảng, index, trigger và cấp quyền. Cấu trúc bảng xem ở [04 §4.3.4](../04-database-design.md#434-hàng-đợi-email-và-nhật-ký-kiểm-toán).

### Khi nào sự kiện được lưu?

[JdbcAuditRecorder](../../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java) có hai cách ghi. Mã nghiệp vụ chọn cách ghi khi gọi. Vì vậy chỉ nhìn `outcome` thì không biết sự kiện được ghi trong giao dịch nào.

| Cách ghi | Giao dịch | Khi ghi lỗi | Dùng cho |
|---|---|---|---|
| `record` | Bắt buộc ghi chung giao dịch nghiệp vụ đang mở. Thay đổi và sự kiện cùng commit hoặc cùng rollback | Thao tác nghiệp vụ thất bại theo | Cấp phiên đăng nhập, hủy chuyến, ghi nhận hoàn tiền |
| `recordOutcome` | Giao dịch riêng. Ghi ngay nếu không có giao dịch nào đang mở. Nếu có, ghi sau khi giao dịch đó kết thúc, dù commit hay rollback | Ghi ngay: lỗi trả về cho mã gọi. Ghi sau: chỉ ghi log `audit_write_failed`, không thử lại | Đăng nhập bị từ chối, refresh token không hợp lệ |
| [`deploy/admin-account.sql`](../../deploy/admin-account.sql) | Ghi bằng SQL, chung giao dịch với thay đổi tài khoản | Script dừng, không có gì thay đổi | Cấp hoặc thu quyền `ADMIN`, khôi phục TOTP |

Có hai trường hợp `DENIED` vẫn dùng `record`, vì thay đổi đi kèm phải được giữ lại. Cả hai khai báo `noRollbackFor` cho ngoại lệ tương ứng.

- [Dùng lại refresh token](../../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java): giữ việc thu hồi mọi phiên.
- [Nhập sai mã đặt lại mật khẩu](../../src/main/java/com/example/busbooking/identity/internal/application/PasswordResetService.java): giữ số lần nhập sai.

### Sự kiện được ghi

<details>
<summary>Danh mục sự kiện theo module</summary>

| Module | `action` | `outcome` và ghi chú |
|---|---|---|
| identity | `auth.login` | `SUCCEEDED` hoặc `DENIED`. Lý do từ chối: `invalid_credentials`, `email_unverified`, `totp_required`, `security_state_changed`, `throttled`. `throttled` chỉ áp dụng cho giới hạn theo tài khoản. Giới hạn theo IP không ghi sự kiện |
| identity | `auth.token_refreshed` | `SUCCEEDED` hoặc `DENIED`, lý do `invalid`, `reuse_detected` hoặc `idle_timeout` |
| identity | `auth.password_reset` | `SUCCEEDED`, hoặc `DENIED` với lý do `invalid_code` |
| identity | `auth.logout`, `auth.password_changed`, `auth.totp_setup`, `auth.totp_enabled` | `SUCCEEDED` |
| reservation | `booking.cancelled_by_admin`, `booking.refunded` | `SUCCEEDED` |
| workflows | `trip.created`, `trip.updated`, `trip.cancelled` | `SUCCEEDED` |
| workflows | `trip.cancellation_notice` | `FAILED` khi [thiếu tuyến hoặc email](../../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) lúc chuẩn bị thư báo. Vé vẫn ở trạng thái chờ hoàn tiền. Tra cứu bằng `subject_id` (mã vé) và `metadata.trip_id`. Lỗi gửi SMTP được xử lý riêng trong `notification_jobs` |
| catalogue | `route.updated`, `vehicle.updated`, `operator.updated` | `SUCCEEDED` |
| Vận hành (SQL) | `admin.role_granted`, `admin.role_revoked`, `admin.totp_recovered` | `SUCCEEDED`. Đối chiếu `metadata.change_ref` với yêu cầu vận hành, `metadata.db_role` với tài khoản PostgreSQL đã chạy script |

</details>

### Truy vết và quyền riêng tư

- Mỗi sự kiện có `event_id` (UUID) riêng. Các sự kiện của cùng một request HTTP có chung `request_id`, lấy từ header `X-Request-Id`.
- `actor_id` là người thực hiện, còn `subject_type` và `subject_id` là đối tượng bị tác động.
- Với đăng nhập bị từ chối và đặt lại mật khẩu, [AccountRef](../../src/main/java/com/example/busbooking/identity/internal/application/AccountRef.java) ghi 12 ký tự hex đầu của SHA-256 trên email đã chuẩn hóa, hoặc ghi `invalid`. Giá trị này chỉ dùng để đối chiếu, vì hai email có thể cho cùng một giá trị.
- Không ghi email gốc, mật khẩu, mã xác minh hay token. [AuditEvent](../../src/main/java/com/example/busbooking/audit/api/AuditEvent.java) giới hạn độ dài và chặn giá trị metadata có dạng email. Ngoài hai giới hạn này, người viết mã vẫn phải tự chọn trường an toàn để ghi.

### Quyền và thời hạn lưu

**Quyền của tài khoản ứng dụng**

| Đối tượng | Được phép | Không được phép |
|---|---|---|
| Schema `audit` | `USAGE` | `CREATE` |
| Bảng `audit.audit_log` | `SELECT`, `INSERT` | `UPDATE`, `DELETE`, `TRUNCATE`, `TRIGGER` |
| Hàm `audit.prune_expired()` | `EXECUTE` | |

[MigrationPreflight](../../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) kiểm tra các quyền này khi khởi động:

- Ngoài profile `dev` và `test`, tài khoản ứng dụng phải khác tài khoản chạy Flyway và không được là thành viên của role Flyway.
- Sau khi migrate, backend kiểm tra tài khoản ứng dụng có đủ quyền ở cột "Được phép".
- Nếu tài khoản ứng dụng có bất kỳ quyền nào ở cột "Không được phép", backend không khởi động.

**Chặn sửa và xóa.** Trigger chặn `UPDATE` và `TRUNCATE` trong mọi trường hợp. `DELETE` chỉ được phép với dòng có `occurred_at` quá 90 ngày, và chỉ với tài khoản có quyền `DELETE`. Tài khoản ứng dụng không có quyền này.

**Dọn dữ liệu quá 90 ngày.** Tài khoản ứng dụng gọi `audit.prune_expired()`. Hàm có các đặc điểm sau:

- chạy bằng quyền chủ sở hữu (`SECURITY DEFINER`);
- `search_path` cố định;
- tính mốc 90 ngày theo UTC;
- không nhận tham số, nên bên gọi không tự chọn được mốc xóa;
- quyền gọi hàm đã bị thu hồi khỏi `PUBLIC`.

Trigger vẫn kiểm tra từng dòng bị xóa.

[AuditRetentionJob](../../src/main/java/com/example/busbooking/audit/internal/AuditRetentionJob.java) chạy lượt đầu sau 1 phút, sau đó cứ 5 phút chạy một lần. Mỗi lượt xóa tối đa 1.000 dòng cũ nhất, bỏ qua dòng đang bị khóa (`SKIP LOCKED`). Dữ liệu có thể nằm lâu hơn 90 ngày nếu backend ngủ hoặc số dòng chờ xóa lớn.

**Đọc qua API.** `GET /api/admin/audit-logs` yêu cầu `ADMIN` đã xác thực 2FA. API chỉ đọc, có phân trang và bộ lọc. Từ `metadata`, API chỉ trả `reason` và `changeRef`. Không có endpoint xóa.

## Hệ quả (Consequences)

**Được**

- Sự kiện [tra cứu được trên Admin Dashboard hoặc bằng SQL](../07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) ngay sau commit.
- Không cần hàng đợi trung gian để chuyển nhật ký đi nơi khác.

**Mất**

- Nhật ký và dữ liệu nghiệp vụ cùng chịu ảnh hưởng khi PostgreSQL gặp sự cố hoặc được khôi phục từ bản sao lưu.
- Chủ sở hữu DB vẫn sửa được bảng và trigger. Trong Compose, chỉ service `migrate` nhận credential chủ sở hữu, service này chạy một lần rồi thoát. Backend phục vụ API không giữ quyền này ([07 §7.2](../07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql)).
- Render gói miễn phí vẫn chạy Flyway bên trong backend. Đây là rủi ro chấp nhận cho môi trường demo.

**Lưu ý về log file.** Logger `security.audit` chỉ dùng để chẩn đoán, không thay thế bảng `audit_log`. Java ghi log ngay sau `INSERT` và trước commit, nên giao dịch bị rollback vẫn có thể để lại dòng log. Script SQL không đi qua logger này. [Chính sách xoay log file](../07-deployment-and-operations.md#nhật-ký-và-chỉ-số-vận-hành) độc lập với thời hạn 90 ngày trong PostgreSQL.

## Kiểm chứng (Compliance)

- [`AuditTrailIntegrationTest`](../../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java): sự kiện được ghi đúng.
- [`AuditFailureRollsBackChangeIntegrationTest`](../../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java): ghi nhật ký thất bại thì thay đổi nghiệp vụ bị hủy.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
