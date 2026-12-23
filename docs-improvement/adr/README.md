# Quyết định kiến trúc (ADR)

Mười hai quyết định dưới đây có trạng thái **Accepted** theo thiết kế đang áp dụng cho BusBooking. Trạng thái này cho biết nhóm đã chọn phương án. [Ma trận kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) cho biết các yêu cầu liên quan đã đạt đến đâu.

Mỗi bản ghi nêu trạng thái, bối cảnh, quyết định, hệ quả và cách kiểm chứng. Bắt đầu với ADR-001 để xem các phương án kiến trúc đã cân nhắc.

| ID | Architecture Decision | Quyết định lựa chọn | ASR liên quan |
|---|---|---|---|
| [ADR-001](ADR-001-adopt-modular-monolith.md) | Architecture Style | Chọn Modular Monolith cho backend | [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-002](ADR-002-compose-trip-read-models.md) | Trip Read Model | Ghép dữ liệu chuyến qua hợp đồng công khai của các module | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |
| [ADR-003](ADR-003-enforce-catalogue-usage-rules.md) | Module Integration | Điều phối quản trị chuyến qua Workflows và kiểm tra sử dụng danh mục qua SPI | [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-004](ADR-004-manage-seat-inventory-and-booking-lifecycle.md) | Seat Inventory & Booking Lifecycle | Chốt sức chứa theo chuyến, giữ ghế, xác nhận, hủy, hết hạn và hoàn tiền | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-005](ADR-005-use-transactional-email-outbox.md) | Asynchronous Processing | Ghi email vào Transactional Outbox trong cùng giao dịch nghiệp vụ | [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-06](../02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo) |
| [ADR-006](ADR-006-isolate-audit-schema.md) | Audit Data | Tách schema `audit` trong cùng cơ sở dữ liệu PostgreSQL | [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-007](ADR-007-manage-admin-privileges-externally.md) | Admin Privileges | Cấp và thu hồi quyền ADMIN ngoài ứng dụng | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-008](ADR-008-cache-catalogue-snapshots.md) | Caching | Lưu snapshot danh mục trong bộ nhớ | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |
| [ADR-009](ADR-009-use-two-phase-authentication.md) | Authentication | Tách xử lý BCrypt khỏi giao dịch ghi khi đăng nhập và đổi mật khẩu | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng), [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-010](ADR-010-manage-data-ownership-and-schema.md) | Data Ownership & Schema Management | Shared PostgreSQL, mỗi bảng có một module sở hữu, quản lý schema và lịch sử Flyway chung | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-011](ADR-011-secure-browser-sessions.md) | Session Management | Lưu refresh token trong cookie HttpOnly và bảo vệ bằng CSRF token | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-012](ADR-012-control-booking-concurrency-and-admission.md) | Booking Concurrency & Admission Control | Kiểm soát tiếp nhận theo chuyến, giao dịch và thứ tự khóa dữ liệu | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |

---

**Đọc tiếp**

- [Mục lục tài liệu](../README.md)
- [Chương 02 · Các yếu tố chi phối kiến trúc](../02-architecture-drivers.md)
- [Chương 03 · Kiến trúc hệ thống](../03-system-architecture.md)
