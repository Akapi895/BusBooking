# ADR-002 — Discovery ghép dữ liệu qua hợp đồng, không JOIN chéo module

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Tìm chuyến cần dữ liệu của hai module:
- Reservation cung cấp chuyến, giờ, giá và ghế trống.
- Catalogue cung cấp tên tuyến, địa điểm, loại xe và nhà xe.

Một câu JPQL `JOIN FETCH` qua năm bảng buộc entity chuyến giữ quan hệ JPA tới entity của Catalogue, khiến Reservation phụ thuộc vào persistence của Catalogue.

## Quyết định (Decision)

- Reservation chỉ biết `route_id` và `vehicle_id` dạng số. Reservation công bố `TripReadQueries` (`searchBookable`, `findTrip`, `findTrips`, `listForAdmin`), trả về `TripSnapshot`.
- Catalogue công bố `CatalogueQueries`:
  - `routeIdsBetween(origin, destination)`;
  - `routeSummaries(ids)`;
  - `vehicleSummaries(ids)`.
- `discovery.internal.application.TripDiscovery` ghép kết quả theo lô. Số truy vấn không tăng theo số chuyến:
  1. Lấy ID các tuyến khớp, chỉ khi có lọc theo điểm đi/đến. Nếu không tuyến nào khớp, trả rỗng mà không đọc bảng `trips`.
  2. Lấy một trang chuyến. [TripQueryService](../../src/main/java/com/example/busbooking/reservation/internal/trip/TripQueryService.java) chạy thêm `COUNT` nếu trang đầy hoặc trang rỗng có `page > 0`. Với trang ngắn còn lại, tổng số chuyến bằng số dòng bỏ qua cộng số dòng vừa đọc.
  3. Lấy thông tin tuyến và xe cho các ID trên trang.
- [SpringDataTripRepository](../../src/main/java/com/example/busbooking/reservation/internal/persistence/SpringDataTripRepository.java) dùng phép chiếu JPQL để tạo `TripSnapshot` từ tám trường cho tìm kiếm, chi tiết, lịch sử vé và danh sách chuyến của ADMIN. Truy vấn này bỏ qua `created_at` và `seat_capacity`. Luồng ghi và khóa ghế vẫn dùng dữ liệu nghiệp vụ đầy đủ.
- Hình dạng JSON giữ nguyên (`discovery.api.TripView`). Trang quản trị `/api/admin/trips` dùng cùng `TripViews.describe`.
- Với `GET /api/users/me/bookings`, Reservation lấy vé của USER hiện tại và chuyển tập ID chuyến duy nhất trên trang cho [BookingTripViews](../../src/main/java/com/example/busbooking/reservation/api/read/BookingTripViews.java). Discovery đọc các chuyến theo lô qua `findTrips`, ghép danh mục và trả thông tin hiển thị theo ID. Lịch sử bao gồm cả chuyến đã kết thúc và chuyến đã hủy.

## Hệ quả (Consequences)

- Không còn quan hệ JPA hay SQL chéo module trên đường đọc công khai.
- [Bản sao danh mục](ADR-008-cache-catalogue-snapshots.md) giảm các lần đọc thông tin tuyến và xe. Chi phí đếm tổng số chuyến vẫn phụ thuộc vào trang kết quả. Xem [phép đo với phân trang hiện tại](../08-verification-and-validation.md#tối-ưu-cache-và-truy-vấn-đọc-ngày-14122026).
- Ghế trống, giá và trạng thái luôn đọc mới từ Reservation. Discovery không dùng chúng để ra quyết định ghi.

## Kiểm chứng (Compliance)

Kiểm tra cách Discovery ghép thông tin chuyến với danh mục qua các hợp đồng đọc. Xem [`DiscoveryModuleTest`](../../src/test/java/com/example/busbooking/discovery/DiscoveryModuleTest.java).

**Yêu cầu liên quan** · [ASR-04](../02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
