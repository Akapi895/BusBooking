# ADR-003 — Catalogue hỏi Core qua SPI, use case chuyến quản trị nằm ở Workflows

## Bối cảnh

Catalogue phải từ chối một số thay đổi khi danh mục đang được chuyến sử dụng:
- ngừng xe, tuyến hoặc nhà xe khi còn chuyến đang vận hành;
- đổi biển số, loại xe, nhà xe của xe đã từng có chuyến;
- đổi điểm đầu cuối của tuyến đã từng có chuyến.

Các luật này từng là SQL đọc bảng `trips` ngay trong repository của Catalogue. Ngược lại, tạo chuyến phải khóa tuyến và xe của Catalogue. Nếu Catalogue và Core gọi trực tiếp nhau thì hai module phụ thuộc vòng.

## Quyết định

- Catalogue định nghĩa SPI `catalogue.api.coordination.CatalogueUsageGuard`:
  - `vehicleHasAnyTrips`, `vehicleHasOperationalTrips`;
  - `routeHasAnyTrips`, `routeHasOperationalTrips`;
  - `anyOperationalTrips(vehicleIds)`.

  Catalogue giữ **luật** (khi nào cấm sửa). Workflows cung cấp **dữ kiện**: `TripBackedUsageGuard` chuyển câu hỏi sang `core.api.coordination.TripUsageQueries`.
- Kiểm tra nhà xe tách làm hai phần: Catalogue tự xét xe ACTIVE/MAINTENANCE của nhà xe; Core chỉ trả lời các xe đó còn chuyến vận hành hay không.
- `catalogue.api.coordination.TripResources.lockRoute/lockVehicle` khóa dòng (`SELECT … FOR UPDATE`, `MANDATORY`) và trả về view tối thiểu (`active`, sức chứa).
- Tạo, sửa, hủy và liệt kê chuyến cho quản trị (`/api/admin/trips`) nằm ở `workflows`:
  - tạo/sửa cần cả Catalogue lẫn Core;
  - hủy cần thêm Identity (email) và Notification.

  Các controller CRUD danh mục ở lại Catalogue, vì kiểm tra sử dụng đã đi qua SPI.

## Hệ quả

- Không có vòng Catalogue ↔ Core. Luật nghiệp vụ của danh mục vẫn nằm trong Catalogue.
- Thứ tự khóa:
  - tạo chuyến: tuyến → xe → chuyến;
  - sửa chuyến: chuyến → tuyến → xe;
  - Catalogue sửa xe/tuyến: khóa dòng của nó rồi mới hỏi SPI.

  Vì tạo chuyến khóa cùng dòng đó trước khi ghi, việc kiểm tra và thay đổi được tuần tự hóa trên một dòng và không thể lệch nhau.
- Cách bố trí này được kiểm chứng bằng test tích hợp quản trị và test khởi động riêng module Catalogue với SPI giả lập.
