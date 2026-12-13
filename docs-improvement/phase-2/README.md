# Hồ sơ Phase 2

Phase 2 tổ chức backend thành tám module, kiểm soát đặt vé đồng thời và bổ sung hàng đợi email cùng nhật ký kiểm toán. Bảng dưới so sánh [mã nguồn gốc](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) với nhánh `dev`. [Baseline API](verification-report.md#4-baseline-hiệu-năng-api) được đo riêng tại `919bcef`.

## So sánh với bản gốc

| Hạng mục | Bản gốc `fd6b5f3` | Hiện tại |
|---|---|---|
| Backend | Phân lớp theo kỹ thuật | [Modular monolith](adr/ADR-001-modular-monolith.md) với Spring Modulith và ArchUnit kiểm tra ranh giới |
| PostgreSQL | 9 bảng, Flyway V1–V16 | [14 bảng, Flyway V1–V5](adr/ADR-010-module-schema.md) trong cùng DB, gồm 13 bảng `public` và `audit.audit_log` |
| Đặt vé | Xác nhận hoặc hủy | [Giữ ghế, xác nhận, hết hạn và hoàn tiền](adr/ADR-012-booking-lifecycle.md) |
| Tài khoản | JWT mặc định 24 giờ | [JWT 15 phút và refresh cookie](adr/ADR-011-browser-sessions.md), [2FA cho ADMIN](adr/ADR-007-super-admin-demotion.md) |
| Kiểm thử | 37 lớp `*Test` | [Kiểm thử tích hợp, trình duyệt, kiến trúc và kiểm tải](verification-report.md) |
| Vận hành | Docker Compose cơ bản | [Compose với Nginx, Redis và giám sát tùy chọn](../06-running-guide.md), CI và Render |

Xem [tài liệu gốc](../../docs-upstream/), [tài liệu hiện hành 01–06](../), [thay đổi cần xử lý ở client](../04-api-design.md#46-cập-nhật-client) và [khởi tạo DB](../06-running-guide.md#khởi-tạo-và-phân-quyền-postgresql).

## Tài liệu

| File | Nội dung |
|---|---|
| [`ASR.md`](ASR.md) | Ràng buộc kiến trúc và các yêu cầu có ý nghĩa kiến trúc (ASR) cùng ngưỡng mục tiêu |
| [`adr/`](#quyết-định-kiến-trúc) | Các quyết định kiến trúc (bối cảnh, quyết định, hệ quả) |
| [`verification-report.md`](verification-report.md) | Kiểm chứng nghiệp vụ, [ánh xạ Java và schema](verification-report.md#đối-chiếu-java-với-schema), [truy vết FR/BR](verification-report.md#truy-vết-yêu-cầu-đến-dữ-liệu) và kết quả đo |
| [`standards-compliance.md`](standards-compliance.md) | Đối chiếu tiêu chuẩn (ISO/IEC 25010, OWASP API Top 10 và ASVS, NIST SP 800-63B, RFC, ISTQB) |
| [`diagrams/`](diagrams/) | Sơ đồ use case, kiến trúc, ERD, sequence API và triển khai |

### Quyết định kiến trúc

| ADR | Quyết định |
|---|---|
| [ADR-001](adr/ADR-001-modular-monolith.md) | Modular monolith 8 module, ranh giới kiểm tra bằng Spring Modulith trong CI |
| [ADR-002](adr/ADR-002-discovery-read-composition.md) | Tìm chuyến ghép dữ liệu qua hợp đồng, không JOIN chéo module |
| [ADR-003](adr/ADR-003-catalogue-usage-guard.md) | Catalogue kiểm tra dữ liệu đang được sử dụng qua SPI, Workflows điều phối quản trị chuyến |
| [ADR-004](adr/ADR-004-trip-seat-capacity.md) | Chuyến tự lưu sức chứa |
| [ADR-005](adr/ADR-005-notification-jobs.md) | Một hàng đợi email `notification_jobs` |
| [ADR-006](adr/ADR-006-audit-schema.md) | Nhật ký trong schema `audit`, giao dịch, quyền và thời hạn lưu |
| [ADR-007](adr/ADR-007-super-admin-demotion.md) | Cấp quyền `ADMIN` ngoài ứng dụng |
| [ADR-008](adr/ADR-008-catalogue-snapshot.md) | Bản sao danh mục trong bộ nhớ cho tìm chuyến |
| [ADR-009](adr/ADR-009-two-phase-login.md) | Đăng nhập và đổi mật khẩu hai giai đoạn |
| [ADR-010](adr/ADR-010-module-schema.md) | Một lịch sử Flyway cho năm module sở hữu dữ liệu |
| [ADR-011](adr/ADR-011-browser-sessions.md) | Phiên trình duyệt với refresh cookie và CSRF |
| [ADR-012](adr/ADR-012-booking-lifecycle.md) | Giữ ghế, xác nhận và hoàn tiền |

## Việc còn mở

| Nhóm | Việc | Ghi chú |
|---|---|---|
| Bảo mật | Đề xuất giới hạn số phiên (`USER` 5, `ADMIN` 2) và cho phép chọn đăng xuất một phiên hoặc mọi nơi | [BR-19 hiện yêu cầu thu hồi mọi phiên](adr/ADR-011-browser-sessions.md) khi đăng xuất |
| Bảo mật | Ghi audit cho request bị giới hạn tần suất theo IP (`429`) | Hiện chỉ giới hạn theo tài khoản mới được ghi |
| Dữ liệu | Backup, PITR, archive, chính sách lưu trữ booking và đối soát định kỳ | Thời hạn lưu booking chưa được chốt |
| Hiệu năng | Giới hạn số phép BCrypt chạy đồng thời | BCrypt dùng chung CPU với các tác vụ đọc |
| Hiệu năng | Giới hạn đặt vé toàn cụm cho chuyến nóng | `BookingAdmission` hiện tính theo từng instance |
| Hiệu năng | Chạy lại acceptance suite và soak trên bản module | Cần đối chiếu với SLO hiện tại |
| Vận hành | Bầu leader cho các job lặp | Hiện mọi instance đều chạy job, an toàn nhờ khóa dòng, `SKIP LOCKED` và lease |
| Kiến trúc | Cân nhắc event publication registry của Spring Modulith so với hàng đợi hiện có | Không chạy song song hai cơ chế cho cùng một việc |

## Tham khảo

- [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md): profile tải và ngưỡng SLO
- [Kịch bản kiểm tra chỉ mục trên schema V5](../../load-tests/sql/README.md)
- [Baseline `919bcef`](../../load-tests/results/phase2-before-after.json)
- [`docs-improvement/openapi.json`](../openapi.json): đặc tả OpenAPI 3 (`/v3/api-docs`)
