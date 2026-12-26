# Bản ghi quyết định kiến trúc (Architecture Decision Records)

BusBooking Phase 2 có **12 ADR đã thông qua (Accepted)**. Mỗi bản ghi nêu phương án đã chọn, bối cảnh, hệ quả và bằng chứng. Mức đáp ứng ASR được tổng hợp trong [Chương 08](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix).

| Mã | Chủ đề | Quyết định | ASR liên quan |
|---|---|---|---|
| [ADR-001](ADR-001-adopt-modular-monolith.md) | Modular Monolith | Chọn Modular Monolith cho backend Phase 2. Giữ lịch chuyến, tồn ghế và vòng đời vé trong cùng module Reservation. | [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-002](ADR-002-compose-trip-read-models.md) | Ghép dữ liệu tìm chuyến | Discovery ghép chuyến, tuyến và xe theo lô qua hợp đồng đọc của Reservation và Catalogue. | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |
| [ADR-003](ADR-003-enforce-catalogue-usage-rules.md) | Điều phối liên module | Workflows điều phối quản trị chuyến và triển khai SPI kiểm tra danh mục đang được sử dụng. | [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-004](ADR-004-manage-seat-inventory-and-booking-lifecycle.md) | Tồn ghế và vòng đời vé | Chốt sức chứa theo chuyến. Reservation quản lý tồn ghế, vòng đời vé và hoàn tiền. | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-005](ADR-005-use-transactional-email-outbox.md) | Transactional Outbox | Ghi tác vụ email cùng giao dịch nghiệp vụ. Worker gửi sau commit và phục hồi qua hàng đợi PostgreSQL. | [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-06](../02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo) |
| [ADR-006](ADR-006-isolate-audit-schema.md) | Schema nhật ký kiểm toán | Lưu nhật ký trong schema `audit` của PostgreSQL dùng chung và giới hạn quyền sửa, xóa. | [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-007](ADR-007-manage-admin-privileges-externally.md) | Cấp quyền ADMIN | Cấp, thu quyền và khôi phục thiết lập 2FA bằng quy trình vận hành có quyền DB riêng. | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-008](ADR-008-cache-catalogue-snapshots.md) | Cache danh mục | Lưu snapshot danh mục trên từng instance. Kiểm tra phiên bản dùng chung để làm mới. | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |
| [ADR-009](ADR-009-use-two-phase-authentication.md) | Xác thực hai giai đoạn | Chạy BCrypt ngoài giao dịch ghi, rồi kiểm tra lại trạng thái tài khoản trước khi cập nhật hoặc cấp phiên. | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng), [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-010](ADR-010-manage-data-ownership-and-schema.md) | Sở hữu dữ liệu và Flyway | Dùng chung PostgreSQL và lịch sử Flyway. Mỗi bảng có một module sở hữu. | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-011](ADR-011-secure-browser-sessions.md) | Phiên trình duyệt và CSRF | Lưu refresh token trong cookie HttpOnly, xoay token và kiểm tra CSRF khi dùng cookie. | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-012](ADR-012-control-booking-concurrency-and-admission.md) | Kiểm soát đồng thời đặt vé | Giới hạn yêu cầu giữ ghế trước giao dịch, trừ ghế bằng UPDATE có điều kiện và thống nhất thứ tự khóa. | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) |

**Đọc tiếp**

- [Mục lục tài liệu](../README.md)
- [Chương 02 · Các yếu tố chi phối kiến trúc](../02-architecture-drivers.md)
- [Chương 03 · Kiến trúc hệ thống](../03-system-architecture.md)
