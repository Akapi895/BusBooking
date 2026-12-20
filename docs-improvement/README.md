# Tài liệu BusBooking

Để chạy hệ thống, xem [chương 07](07-deployment-and-operations.md). Để đánh giá kiến trúc, bắt đầu từ nghiệp vụ và đối chiếu kết quả trong [ma trận kiểm chứng ASR](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr).

## Từ bài toán đến quyết định kiến trúc

| Chương | Câu hỏi cần trả lời |
|---|---|
| [01 · Tổng quan và yêu cầu](01-overview-and-requirements.md) | Ai sử dụng hệ thống và những quy tắc nào phải được bảo đảm? |
| [02 · Các yếu tố chi phối kiến trúc](02-architecture-drivers.md) | Vì sao chọn [7 đặc tính](02-architecture-drivers.md#224-thứ-tự-ưu-tiên-characteristics-prioritization) và [8 ASR](02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability) liên quan đến quyết định nào? |
| [03 · Kiến trúc hệ thống](03-system-architecture.md) | [27 Logical Components](03-system-architecture.md#321-thành-phần-logic-logical-components) được [phân bổ vào 9 module](03-system-architecture.md#331-phân-chia-module-module-decomposition) ra sao? [Ánh xạ 26 FR và 20 BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) |
| [04 · Thiết kế cơ sở dữ liệu](04-database-design.md) | Bảng, ràng buộc, chỉ mục và migration nằm ở đâu? |
| [05 · Thiết kế API](05-api-design.md) | Client gọi API nào và cần quyền gì? |
| [06 · Tổ chức mã nguồn](06-code-organization.md) | Từ một yêu cầu HTTP, cần tìm đến lớp và kiểm thử nào? |
| [07 · Triển khai và vận hành](07-deployment-and-operations.md) | Hướng dẫn Local Deployment, Cloud Deployment, giám sát và khôi phục hệ thống |
| [08 · Kiểm chứng và đánh giá](08-verification-and-validation.md) | Bằng chứng nào hỗ trợ từng yêu cầu và còn thiếu phép đo nào? |
| [09 · Kiến trúc bảo mật](09-security-architecture.md) | Hệ thống bảo vệ tài sản nào, tin ai đến đâu và còn rủi ro nào? |

## Quyết định kiến trúc

[ADR-001](adr/ADR-001-adopt-modular-monolith.md) giải thích vì sao nhóm chọn Modular Monolith cho Phase 2. Xem [danh mục 12 ADR](adr/README.md) để tra cứu quyết định theo yêu cầu.

## Tài liệu kỹ thuật

- [Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture) · [Sơ đồ 27 thành phần](diagrams/logical-components/) · [Các sơ đồ hệ thống](diagrams/README.md) · [Sơ đồ luồng dữ liệu bảo mật](diagrams/security-dfd/)
- [Đặc tả OpenAPI](openapi.json) và [hướng dẫn đồng bộ](05-api-design.md#đồng-bộ-openapi)
- [Kết quả Kaggle S1–S8 và kiểm chứng ADR](08-verification-and-validation.md#84-đánh-giá-hiệu-năng) và [phụ lục kiểm tải local](appendices/performance-history.md)
- [Đối chiếu tiêu chuẩn](08-verification-and-validation.md#85-đối-chiếu-tiêu-chuẩn) và [kiểm chứng tiếp theo](08-verification-and-validation.md#87-giới-hạn-và-kiểm-chứng-tiếp-theo)

## So sánh với bản gốc

Bảng dưới so sánh [mã nguồn gốc](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) và [tài liệu gốc](../docs-upstream/) với nhánh `dev`. [Baseline API](appendices/performance-history.md#baseline-hiệu-năng-api) được đo riêng tại `919bcef`.

| Hạng mục | Bản gốc `fd6b5f3` | Hiện tại |
|---|---|---|
| Backend | Phân lớp theo kỹ thuật | [Modular Monolith](adr/ADR-001-adopt-modular-monolith.md#quyết-định-decision) với Spring Modulith và ArchUnit kiểm tra ranh giới |
| PostgreSQL | 9 bảng, Flyway V1–V16 | [15 bảng, Flyway V1–V14](adr/ADR-010-manage-data-ownership-and-schema.md) trong cùng DB, gồm 14 bảng `public` và `audit.audit_log` |
| Đặt vé | Xác nhận hoặc hủy | [Giữ ghế, xác nhận, hết hạn và hoàn tiền](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md) |
| Tài khoản | JWT mặc định 24 giờ | [JWT 15 phút và refresh cookie](adr/ADR-011-secure-browser-sessions.md), [2FA cho ADMIN](adr/ADR-007-manage-admin-privileges-externally.md) |
| Kiểm thử | 37 lớp `*Test` | [Kiểm thử tích hợp, trình duyệt, kiến trúc và kiểm tải](08-verification-and-validation.md) |
| Vận hành | Docker Compose cơ bản | [Compose với Nginx, Redis và giám sát tùy chọn](07-deployment-and-operations.md), CI và Render |

## Tham khảo

- [`load-tests/ACCEPTANCE.md`](../load-tests/ACCEPTANCE.md): profile tải và ngưỡng SLO
- [Kịch bản kiểm tra chỉ mục trên schema V8 và V9](../load-tests/sql/README.md)
- [Baseline `919bcef`](../load-tests/results/phase2-before-after.json)
- [`docs-improvement/openapi.json`](openapi.json): đặc tả OpenAPI 3 (`/v3/api-docs`)
