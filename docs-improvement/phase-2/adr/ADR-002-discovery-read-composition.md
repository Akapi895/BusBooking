# ADR-002 — Discovery ghép dữ liệu qua hợp đồng, không JOIN chéo module

## Bối cảnh

Tìm chuyến cần dữ liệu của hai module:
- Core cung cấp chuyến, giờ, giá và ghế trống.
- Catalogue cung cấp tên tuyến, địa điểm, loại xe và nhà xe.

Một câu JPQL `JOIN FETCH` qua năm bảng buộc entity chuyến giữ quan hệ JPA tới entity của Catalogue, khiến Core phụ thuộc vào persistence của Catalogue.

## Quyết định

- Core chỉ biết `route_id` và `vehicle_id` dạng số. Core công bố `TripReadQueries` (`searchBookable`, `findTrip`, `listForAdmin`), trả về `TripSnapshot`.
- Catalogue công bố `CatalogueQueries`:
  - `routeIdsBetween(origin, destination)`;
  - `routeSummaries(ids)`;
  - `vehicleSummaries(ids)`.
- `discovery.internal.application.TripDiscovery` ghép kết quả theo lô. Số truy vấn không tăng theo số chuyến:
  1. Lấy ID các tuyến khớp, chỉ khi có lọc theo điểm đi/đến. Nếu không tuyến nào khớp, trả rỗng mà không đọc bảng `trips`.
  2. Lấy một trang chuyến. [TripQueryService](../../../src/main/java/com/example/busbooking/core/internal/trip/TripQueryService.java) chạy thêm `COUNT` nếu trang đầy hoặc trang rỗng có `page > 0`. Với trang ngắn còn lại, tổng số chuyến bằng số dòng bỏ qua cộng số dòng vừa đọc.
  3. Lấy thông tin tuyến và xe cho các ID trên trang.
- Hình dạng JSON giữ nguyên (`discovery.api.TripView`). Trang quản trị `/api/admin/trips` dùng cùng `TripViews.describe`.

## Hệ quả

- Không còn quan hệ JPA hay SQL chéo module trên đường đọc công khai.
- [Bản sao danh mục](ADR-008-catalogue-snapshot.md) giảm các lần đọc thông tin tuyến và xe. Chi phí đếm tổng số chuyến vẫn phụ thuộc vào trang kết quả. Cần [đo lại độ trễ](../verification-report.md#6-việc-cần-kiểm-chứng-và-cách-chạy-lại) với phân trang hiện tại.
- Ghế trống, giá và trạng thái luôn đọc mới từ Core. Discovery không dùng chúng để ra quyết định ghi.
