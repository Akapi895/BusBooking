# ADR-003 — Điều phối quản trị chuyến qua Workflows và kiểm tra sử dụng danh mục qua SPI

## Trạng thái (Status)

**Accepted** · Đã áp dụng trong [kiến trúc 9 module](../03-system-architecture.md#33-kiến-trúc-module-module-architecture).

## Bối cảnh (Context)

- Khi tạo hoặc sửa chuyến, hệ thống phải kiểm tra tuyến, xe và các ghế đã cam kết. Khi hủy chuyến, hệ thống phải cập nhật vé, trả ghế, ghi nhật ký và xếp thư trong cùng giao dịch.
- Khi sửa danh mục, `catalogue` cần biết xe hoặc tuyến đã có chuyến hay còn chuyến đang hoạt động. Trước đây, repository của `catalogue` đọc trực tiếp bảng `trips`.
- API quản trị trả về cả thông tin chuyến, tuyến và xe. `discovery` đã dùng `reservation::read` để xây dựng kết quả tra cứu.

## Quyết định (Decision)

Giữ `workflows` là module hỗ trợ riêng cho các thao tác quản trị chuyến. `reservation` chủ trì LC-13 và LC-14. `workflows` mở giao dịch cho lệnh ghi và điều phối các bước qua API công khai của từng module.

| Thao tác | Trình tự xử lý |
|---|---|
| Tạo chuyến | `TripResources` khóa tuyến rồi khóa xe. `reservation` kiểm tra lịch và tạo chuyến. `workflows` gọi `audit` để ghi nhận kết quả. |
| Sửa chuyến | Khóa chuyến trước, sau đó khóa tuyến và xe. `reservation` kiểm tra lịch, hành trình và sức chứa trước khi lưu. |
| Hủy chuyến | `reservation` khóa chuyến, xử lý vé và trả ghế. Với lần hủy đầu tiên, `workflows` ghi nhật ký và xếp thư cho các vé chờ hoàn tiền có đủ thông tin. [Worker gửi thư sau khi giao dịch thành công](ADR-005-use-transactional-email-outbox.md). |
| Ngừng hoạt động nhà xe, sửa xe hoặc tuyến | `catalogue` khóa bản ghi cần sửa và gọi `CatalogueUsageGuard` khi cần kiểm tra tham chiếu đến chuyến. `TripBackedUsageGuard` lấy dữ kiện từ `TripUsageQueries` để `catalogue` áp dụng quy tắc của mình. |

**Đảo chiều phụ thuộc.** `catalogue` định nghĩa giao diện mở rộng (SPI) [`CatalogueUsageGuard`](../../src/main/java/com/example/busbooking/catalogue/api/coordination/CatalogueUsageGuard.java). `workflows` cung cấp [lớp triển khai](../../src/main/java/com/example/busbooking/workflows/internal/catalogue/TripBackedUsageGuard.java). Khi chạy, `catalogue` gọi SPI mà không cần tham chiếu mã nguồn của `workflows` hoặc `reservation`.

| Dữ kiện từ SPI | Quy tắc do `catalogue` áp dụng |
|---|---|
| `vehicleHasAnyTrips`, `routeHasAnyTrips` | Khi xe hoặc tuyến đã có chuyến, bảo vệ thông tin định danh xe và điểm đầu, điểm cuối của tuyến. |
| `vehicleHasOperationalTrips`, `routeHasOperationalTrips` | Kiểm tra các chuyến đang vận hành trước khi đổi sức chứa, ngừng xe hoặc ngừng tuyến. |
| `anyOperationalTrips` | Khi ngừng nhà xe, kiểm tra cả trạng thái xe trong danh mục và các chuyến đang vận hành của nhóm xe đó. |

## Các phương án đã cân nhắc (Alternatives)

| Phương án | Đánh đổi |
|---|---|
| Giữ `workflows` riêng | Thêm một module và một lớp chuyển tiếp cho SPI. `reservation` chỉ phụ thuộc trực tiếp vào `audit` và `platform`. |
| Gộp vào `reservation` | Giảm một module. Nếu chuyển nguyên controller, `TripViews` tạo vòng `reservation → discovery → reservation` cho cả truy vấn danh sách lẫn phản hồi sau lệnh ghi. Muốn gộp phải thiết kế lại hợp đồng đọc và chuyển trách nhiệm phối hợp danh mục, tài khoản và thông báo. |

## Hệ quả (Consequences)

- Việc gán xe và sửa danh mục cùng khóa bản ghi liên quan để tránh thay đổi đồng thời trái quy tắc.
- `workflows` có nhiều phụ thuộc đi ra. Giới hạn module này ở điều phối quản trị chuyến và kiểm tra sử dụng danh mục. Module không sở hữu bảng và không truy cập repository nội bộ của module khác.
- `reservation` bảo toàn tồn ghế và áp dụng chính sách vé. `reporting` chủ trì Dashboard (LC-27). `platform` cung cấp tiện ích kỹ thuật dùng chung.

## Kiểm chứng (Compliance)

| Kiểm thử | Nội dung |
|---|---|
| [ModularityTests](../../src/test/java/com/example/busbooking/architecture/ModularityTests.java) | Kiểm tra 9 module, phụ thuộc vòng và các giao diện được phép dùng. |
| [ReservationCatalogWorkflowIntegrationTest](../../src/test/java/com/example/busbooking/integration/ReservationCatalogWorkflowIntegrationTest.java) | Kiểm tra quản trị chuyến, quyền truy cập và các xung đột khi thay đổi danh mục đang được sử dụng. |
| [AdminTripServiceTest](../../src/test/java/com/example/busbooking/business/AdminTripServiceTest.java) | Kiểm tra thứ tự khóa khi tạo, sửa chuyến và xử lý vé khi hủy chuyến. |
| [WorkflowsModuleTest](../../src/test/java/com/example/busbooking/workflows/WorkflowsModuleTest.java) | Kiểm tra ghi nhật ký khi thiếu tuyến hoặc email và tiếp tục xếp thư cho người nhận đủ thông tin. |

**Yêu cầu liên quan** · [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)

---

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
