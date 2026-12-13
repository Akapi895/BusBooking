# ADR-001 — Modular monolith kiểm tra bằng Spring Modulith

## Bối cảnh

Backend từng được tổ chức theo lớp kỹ thuật (`api`, `business`, `data`, `domain`, `security`, `notification`). Bất kỳ service hay repository nào cũng có thể inject vào bất kỳ chỗ nào, nên ranh giới nghiệp vụ chỉ nằm trong quy ước:

- Tìm chuyến JOIN thẳng sang bảng danh mục.
- Worker gửi email đọc bảng của ba vùng nghiệp vụ khác.
- Handler lỗi toàn cục phải biết mọi exception.

Hệ thống cần dễ thay đổi theo từng nghiệp vụ, nhưng quy mô nhóm và ngân sách không biện minh cho microservices. Tính đúng của ghế và booking lại dựa vào transaction cục bộ trên một PostgreSQL.

## Quyết định

- **Một deployable Spring Boot**, một PostgreSQL chính, chạy được nhiều instance giống nhau. Không tách thành service, không dùng Maven nhiều module. Các module nghiệp vụ dùng chung schema `public`, riêng module `audit` sử dụng schema `audit`.
- **Tám module**, mỗi module là một package con trực tiếp của `com.example.busbooking`:

  | Loại | Module |
  |---|---|
  | Nghiệp vụ | `core` (chuyến, tồn ghế, booking); `catalogue` (địa điểm, tuyến, nhà xe, xe); `discovery` (tìm và xem chuyến); `identity` (tài khoản, phiên, OTP, TOTP, bảo mật HTTP); `notification` (hàng đợi email); `audit` (nhật ký kiểm toán) |
  | Hỗ trợ | `workflows` điều phối use case cần nhiều module và không sở hữu dữ liệu; `platform` là kernel kỹ thuật trung lập (lỗi API, thời gian, phân trang, mã hóa payload) |

- **Hợp đồng công bố:**
  - Mỗi module chỉ công bố các package dưới `api/` (named interface). Mọi thứ trong `internal/` là riêng tư.
  - `package-info.java` khai báo `allowedDependencies` là danh sách đóng. Phụ thuộc phải một chiều, không vòng.
  - `platform` không phụ thuộc module nào; không module nào phụ thuộc `workflows`.
- **Dữ liệu:**
  - Mỗi bảng có đúng một module sở hữu, và chỉ module đó được nêu tên bảng trong SQL.
  - Module khác lấy dữ liệu qua hợp đồng, giữ tham chiếu bằng ID. Khóa ngoại giữa các bảng vẫn được giữ trong DB.
- **Transaction và tác dụng phụ:**
  - Use case xuyên module chạy trong một transaction do module chủ use case hoặc `workflows` mở. Các hợp đồng ghi dùng `MANDATORY`.
  - Các bước nghiệp vụ không dùng `REQUIRES_NEW`. Ngoại lệ duy nhất là `JdbcAuditRecorder.recordOutcome` theo ADR-006, khi không có transaction hoặc trong `afterCompletion`.
- Worker gửi SMTP sau commit. Ghi audit thành công nằm ngay trong transaction nghiệp vụ.
- **Kiểm tra tự động trong CI** qua [ModularityTests, ArchitectureRulesTest và GateRejectsViolationsTest](../../../src/test/java/com/example/busbooking/architecture/) khi chạy `mvn verify`:
  - `ApplicationModules.verify()` của Spring Modulith;
  - luật ArchUnit bổ sung: hợp đồng không lộ kiểu persistence, controller không `@Transactional`, SQL chỉ nêu bảng của module;
  - các fixture cố tình vi phạm phải làm test đỏ.

## Hệ quả

- Ranh giới module được build kiểm tra. Vi phạm làm CI đỏ thay vì chờ review phát hiện.
- Bên trong mỗi module vẫn giữ phân lớp cũ (web → application → port ← persistence), nên chi phí chuyển đổi chủ yếu là di chuyển package.
- Đọc chéo module tốn thêm truy vấn so với JOIN (ADR-002, ADR-008). Sức chứa của chuyến phải lưu trên chính chuyến (ADR-004).
- Hàng đợi email chạy trên mọi instance và dựa vào `SKIP LOCKED` và lease; chưa có leader election.
- Khi một module cần tách thành service riêng, hợp đồng `api/` và quy tắc sở hữu bảng đã là đường ranh sẵn có.
