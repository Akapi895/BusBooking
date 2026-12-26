# Tài liệu hệ thống BusBooking

Tài liệu Phase 2 mô tả yêu cầu nghiệp vụ, kiến trúc **Modular Monolith**, cách triển khai và kết quả kiểm chứng hệ thống đặt vé xe khách BusBooking.

## Mục lục

| Chương | Tài liệu | Phạm vi |
|:---:|---|---|
| 01 | [Tổng quan và yêu cầu hệ thống](01-overview-and-requirements.md) | Tác nhân, yêu cầu, quy tắc và luồng nghiệp vụ |
| 02 | [Các yếu tố chi phối kiến trúc](02-architecture-drivers.md) | Động lực thiết kế, đặc tính ưu tiên và ràng buộc kiến trúc |
| 03 | [Kiến trúc hệ thống](03-system-architecture.md) | Thành phần logic, ranh giới module và quan hệ phụ thuộc |
| 04 | [Thiết kế cơ sở dữ liệu](04-database-design.md) | Mô hình dữ liệu, ràng buộc toàn vẹn, chỉ mục và migration |
| 05 | [Thiết kế API](05-api-design.md) | Giao diện HTTP, phân quyền, định dạng phản hồi và mã lỗi |
| 06 | [Tổ chức mã nguồn](06-code-organization.md) | Cấu trúc dự án, ánh xạ thành phần vào mã nguồn và luồng thực thi |
| 07 | [Triển khai và vận hành](07-deployment-and-operations.md) | [Docker Compose](07-deployment-and-operations.md#73-triển-khai-cục-bộ-local-deployment), [tự quản lý](07-deployment-and-operations.md#74-triển-khai-tự-quản-lý-self-hosted-deployment), giám sát và [quay lui phiên bản](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) |
| 08 | [Kiểm chứng và đánh giá](08-verification-and-validation.md) | Kết quả kiểm thử, mức đáp ứng yêu cầu và giới hạn của phép đo |
| 09 | [Kiến trúc bảo mật](09-security-architecture.md) | Tài sản cần bảo vệ, ranh giới tin cậy và biện pháp kiểm soát |

## Từ bài toán đến quyết định kiến trúc

1. **Xác định yêu cầu.** Từ [3 động lực thiết kế](02-architecture-drivers.md#21-ba-động-lực-thiết-kế-design-drivers), nhóm ưu tiên [6 đặc tính kiến trúc](02-architecture-drivers.md#22-đặc-tính-kiến-trúc-architecture-characteristics) và xác định [8 yêu cầu có ý nghĩa kiến trúc (ASR)](02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements).
2. **Lựa chọn kiến trúc.** [Mục 3.1](03-system-architecture.md#31-tổng-quan-kiến-trúc-architecture-overview) mô tả cách tổ chức backend theo Modular Monolith. [Mục 2.4](02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) liên kết từng ASR với yêu cầu nghiệp vụ, chức năng, quy tắc và ràng buộc liên quan.
3. **Phân chia trách nhiệm.** Nhóm [ánh xạ 26 yêu cầu chức năng và 20 quy tắc nghiệp vụ](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) vào [27 thành phần logic](03-system-architecture.md#321-thành-phần-logic-logical-components), sau đó tổ chức mã nguồn thành [9 module](03-system-architecture.md#33-kiến-trúc-module-module-architecture).
4. **Kiểm chứng.** [Ma trận kiểm chứng ASR](08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) trình bày kết quả theo từng tiêu chí nghiệm thu, kèm [giới hạn đánh giá](08-verification-and-validation.md#85-giới-hạn-đánh-giá-evaluation-limitations).

## So sánh với bản gốc

| Hạng mục | Phase 1 · [`fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae) | Phase 2 · `dev` |
|---|---|---|
| Tổ chức backend | Layered Monolith, phân chia theo tầng kỹ thuật | Modular Monolith, phân chia theo miền nghiệp vụ |
| Ranh giới module | Phụ thuộc theo cấu trúc package | [Spring Modulith và ArchUnit kiểm tra các phụ thuộc được phép](../src/test/README.md#kiểm-tra-ranh-giới-9-module) |
| Cơ sở dữ liệu | PostgreSQL, 9 bảng, Flyway V1–V16 | [PostgreSQL, 15 bảng, Flyway V1–V5](04-database-design.md#41-tổng-quan-overview) |
| Vòng đời đặt vé | Xác nhận và hủy vé | [Giữ ghế, xác nhận, hủy vé, trả ghế khi hết hạn và theo dõi hoàn tiền](05-api-design.md#534-đặt-vé-booking) |
| Phiên đăng nhập | JWT có hiệu lực mặc định 24 giờ | [JWT có hiệu lực mặc định 15 phút, refresh token lưu trong cookie HttpOnly](09-security-architecture.md#xác-thực-và-phiên) |
| Triển khai | Docker Compose | Docker Compose với Nginx, có cấu hình TLS cho máy chủ tự quản lý |

Đối chiếu thiết kế với [tài liệu Phase 1](https://github.com/BuiHuy16/Bus-booking-system/tree/fd6b5f3026412d2359d70bfad681fc0773c8bcae/docs). Khi so sánh hiệu năng, dùng [cặp phiên bản thực tế đã kiểm tải trên Kaggle](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2).

## Tài liệu kỹ thuật

| Chủ đề | Tài liệu tham chiếu |
|---|---|
| Sơ đồ | [Danh mục sơ đồ](diagrams/README.md) · [Thành phần logic](diagrams/logical-components/) · [Luồng dữ liệu bảo mật](diagrams/security-dfd/) |
| API | [Đặc tả OpenAPI](openapi.json) · [Quy trình đồng bộ](05-api-design.md#55-openapi-và-swagger-ui) |
| Quản trị | [Cấp và thu hồi quyền ADMIN](07-deployment-and-operations.md#cấp-và-thu-hồi-quyền-admin) · [Quản trị hệ thống](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration) |
| Kiểm tải | [Kịch bản và ngưỡng SLO](../load-tests/TEST-PLAN.md) · [Kiểm tra chỉ mục](../load-tests/sql/README.md) · [Kết quả S1–S8](../load-tests/RESULTS.md) |
| Phương pháp đánh giá | [Đối chiếu tiêu chuẩn](../src/test/README.md#đối-chiếu-tiêu-chuẩn) · [Mốc kỹ thuật Phase 2 `919bcef`](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/phase2-before-after.json) |
