# Hồ sơ Phase 2

- **Mốc gốc:** [`BuiHuy16/Bus-booking-system@fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system)
- **Nhánh:** `dev`
- **Schema:** Flyway `V1`–`V34` cho DB chính (15 bảng), kèm DB audit riêng (`audit_log`)

Phase 2 tập trung vào cải tiến thiết kế hệ thống và hiệu năng:

- tổ chức lại backend thành modular monolith 8 module;
- tăng tính đúng đắn khi tranh chấp ghế;
- thêm nhật ký kiểm toán và hàng đợi email bền vững;
- đo kiểm theo SLO.

Tài liệu gốc tại `fd6b5f3` giữ nguyên ở [`docs-upstream/`](../../docs-upstream/). Tài liệu hệ thống hiện hành (`01`–`06`) và [`openapi.json`](../openapi.json) nằm ở [`docs-improvement/`](../).

## Tài liệu

| File | Nội dung |
|---|---|
| [`ASR.md`](ASR.md) | Ràng buộc kiến trúc và các yêu cầu có ý nghĩa kiến trúc (ASR) cùng ngưỡng mục tiêu |
| [`adr/`](adr/) | Các quyết định kiến trúc (bối cảnh, quyết định, hệ quả) |
| [`what-changed.md`](what-changed.md) | Thay đổi so với upstream `fd6b5f3` và ghi chú nâng cấp `V16` → `V34` |
| [`verification-report.md`](verification-report.md) | Kiểm chứng chức năng và bảo mật, benchmark trước/sau, query plan, soak, số đo sau tái cấu trúc module |
| [`standards-compliance.md`](standards-compliance.md) | Đối chiếu tiêu chuẩn (ISO/IEC 25010, OWASP API Top 10 và ASVS, NIST SP 800-63B, RFC, ISTQB) |
| [`diagrams/`](diagrams/) | Sơ đồ use case, kiến trúc, ERD, sequence API và triển khai |

### Quyết định kiến trúc

| ADR | Quyết định |
|---|---|
| [ADR-001](adr/ADR-001-modular-monolith.md) | Modular monolith 8 module, ranh giới kiểm tra bằng Spring Modulith trong CI |
| [ADR-002](adr/ADR-002-discovery-read-composition.md) | Tìm chuyến ghép dữ liệu qua hợp đồng, không JOIN chéo module |
| [ADR-003](adr/ADR-003-catalogue-usage-guard.md) | Catalogue hỏi Core qua SPI; use case quản trị chuyến nằm ở Workflows |
| [ADR-004](adr/ADR-004-trip-seat-capacity.md) | Chuyến tự lưu sức chứa |
| [ADR-005](adr/ADR-005-notification-jobs.md) | Một hàng đợi email `notification_jobs` |
| [ADR-006](adr/ADR-006-audit-separate-database.md) | Audit staging trong transaction, lưu ở DB riêng chỉ ghi thêm |
| [ADR-007](adr/ADR-007-super-admin-demotion.md) | Bỏ vai trò `SUPER_ADMIN`, tài khoản cũ thành `ADMIN` |
| [ADR-008](adr/ADR-008-catalogue-snapshot.md) | Bản sao danh mục trong bộ nhớ cho tìm chuyến |
| [ADR-009](adr/ADR-009-two-phase-login.md) | Đăng nhập và đổi mật khẩu hai giai đoạn |

## Việc còn mở

| Nhóm | Việc | Ghi chú |
|---|---|---|
| Bảo mật | Bắt buộc 2FA trước khi gọi API quản trị; không cho `ADMIN` tự tắt 2FA, chỉ cho thiết lập, thay thiết bị, khôi phục | Hiện `ADMIN` chưa bật TOTP vẫn gọi được API quản trị |
| Bảo mật | Giới hạn số phiên (USER 5, ADMIN 2); đăng xuất chỉ phiên hiện tại, thêm "đăng xuất mọi nơi" | Hiện đăng xuất thu hồi mọi phiên, đúng yêu cầu gốc |
| Bảo mật | Ghi audit cho request bị giới hạn tần suất theo IP (`429`) | Hiện chỉ giới hạn theo tài khoản mới được ghi |
| Audit | API tra cứu cho người kiểm toán; job dọn bản ghi quá 90 ngày; metric độ trễ từ staging sang DB audit; audit cho thao tác tạo mới danh mục | |
| Dữ liệu | Migration xóa `verification_outbox` và cột `bookings.notice_due_at`, `notice_attempts` | Chỉ làm khi không còn cần rollback về bản trước `V33` |
| Dữ liệu | Backup, PITR, archive, chính sách lưu trữ booking và đối soát định kỳ | Thời hạn lưu booking chưa được chốt |
| Hiệu năng | Giới hạn số phép BCrypt chạy đồng thời | Đọc trong lúc bão đăng nhập vẫn chậm hơn bản trước tái cấu trúc |
| Hiệu năng | Giới hạn đặt vé toàn cụm cho chuyến nóng | `BookingAdmission` hiện tính theo từng instance; thêm instance làm p95 chuyến nóng tăng |
| Hiệu năng | Chạy lại acceptance suite và soak trên bản module | Số đo sau tái cấu trúc mới có tìm chuyến và bão đăng nhập |
| Vận hành | Bầu leader cho các job lặp | Hiện mọi instance đều chạy job, an toàn nhờ khóa dòng, `SKIP LOCKED` và lease |
| Vận hành | Ghi nhận thao tác cấp/thu quyền `ADMIN` bằng SQL | Không đi qua ứng dụng nên không có trong audit |
| Kiến trúc | Cân nhắc event publication registry của Spring Modulith so với hàng đợi hiện có | Không chạy song song hai cơ chế cho cùng một việc |

## Tham khảo

- [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md): profile tải và ngưỡng SLO
- [`load-tests/results/phase2-before-after.json`](../../load-tests/results/phase2-before-after.json): dữ liệu benchmark trước/sau (`919bcef` → `e43c7c5`)
- [`load-tests/results/soak/`](../../load-tests/results/soak/): kết quả soak 30 phút (1 và 3 backend)
- [`docs-improvement/openapi.json`](../openapi.json): đặc tả OpenAPI 3 (`/v3/api-docs`)
