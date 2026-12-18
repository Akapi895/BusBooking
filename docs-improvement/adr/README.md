# Quyết định kiến trúc (ADR)

Mười hai quyết định dưới đây có trạng thái **Accepted** theo thiết kế đang áp dụng cho BusBooking. Trạng thái này cho biết nhóm đã chọn phương án. [Ma trận kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) cho biết các yêu cầu liên quan đã đạt đến đâu.

Mỗi bản ghi nêu trạng thái, bối cảnh, quyết định, hệ quả và cách kiểm chứng. Bắt đầu với ADR-001 để xem các phương án kiến trúc đã cân nhắc.

| Mã | Quyết định | ASR liên quan |
|---|---|---|
| [ADR-001](ADR-001-adopt-modular-monolith.md) | Chọn Modular Monolith cho backend | [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-002](ADR-002-compose-trip-read-models.md) | Ghép dữ liệu tìm chuyến qua hợp đồng module | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-độ-mới-dữ-liệu) |
| [ADR-003](ADR-003-enforce-catalogue-usage-rules.md) | Điều phối quản trị chuyến qua Workflows và kiểm tra sử dụng danh mục qua SPI | [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-004](ADR-004-store-trip-seat-capacity.md) | Lưu sức chứa trên từng chuyến | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |
| [ADR-005](ADR-005-use-transactional-email-outbox.md) | Ghi công việc gửi email cùng giao dịch | [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-06](../02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo) |
| [ADR-006](ADR-006-isolate-audit-schema.md) | Tách nhật ký kiểm toán vào schema audit | [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-007](ADR-007-manage-admin-privileges-externally.md) | Quản lý quyền ADMIN ngoài ứng dụng | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-008](ADR-008-cache-catalogue-snapshots.md) | Lưu bản sao danh mục trong bộ nhớ | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-độ-mới-dữ-liệu) |
| [ADR-009](ADR-009-use-two-phase-authentication.md) | Xác thực theo hai giai đoạn | [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-độ-mới-dữ-liệu), [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-010](ADR-010-use-module-owned-migrations.md) | Quản lý migration theo module | [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp), [ASR-08](../02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) |
| [ADR-011](ADR-011-secure-browser-sessions.md) | Bảo vệ phiên trình duyệt bằng cookie và CSRF | [ASR-04](../02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) |
| [ADR-012](ADR-012-implement-booking-lifecycle.md) | Quản lý vòng đời vé và hoàn tiền | [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) |

[Mục lục](../README.md) · [Các yếu tố chi phối kiến trúc](../02-architecture-drivers.md) · [Kiến trúc hệ thống](../03-system-architecture.md)
