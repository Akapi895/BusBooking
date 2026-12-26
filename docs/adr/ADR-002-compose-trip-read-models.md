# ADR-002 — Ghép dữ liệu tìm chuyến

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng)

Discovery ghép chuyến, tuyến và xe theo lô qua hợp đồng đọc của Reservation và Catalogue.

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
  2. [TripQueryService](../../src/main/java/com/example/busbooking/reservation/internal/trip/TripQueryService.java) dùng cùng mốc thời gian và cùng ảnh chụp dữ liệu cho trang kết quả và tổng số chuyến.
  3. Lấy thông tin tuyến và xe cho các ID trên trang.
- [SpringDataTripRepository](../../src/main/java/com/example/busbooking/reservation/internal/persistence/SpringDataTripRepository.java) dùng phép chiếu JPQL để tạo `TripSnapshot` từ tám trường cho tìm kiếm, chi tiết, lịch sử vé và danh sách chuyến của ADMIN. Truy vấn này bỏ qua `created_at` và `seat_capacity`. Luồng ghi và khóa ghế vẫn dùng dữ liệu nghiệp vụ đầy đủ.
- Mặc định trả về `discovery.api.TripView`. Giao diện tìm chuyến yêu cầu `compact=true` để chỉ nhận các trường cần cho danh sách và biểu mẫu đặt vé. Trang quản trị `/api/admin/trips` dùng cùng `TripViews.describe`.
- Với `GET /api/users/me/bookings`, Reservation lấy trang vé và tổng số vé của USER hiện tại trong một câu SQL. Phép `LEFT JOIN` từ kết quả đếm sang trang vé giữ đúng tổng khi trang rỗng. Reservation chuyển tập ID chuyến duy nhất trên trang cho [BookingTripViews](../../src/main/java/com/example/busbooking/reservation/api/read/BookingTripViews.java). Discovery đọc các chuyến theo lô qua `findTrips`, ghép danh mục và tạo trực tiếp `BookingTripSummary` theo ID. Lịch sử bao gồm cả chuyến đã kết thúc và chuyến đã hủy.

### Phân trang tìm chuyến

[TripRepositoryAdapter](../../src/main/java/com/example/busbooking/reservation/internal/persistence/TripRepositoryAdapter.java) dùng chung điều kiện cho truy vấn trang và `COUNT`. Chỉ thêm bộ lọc tuyến và ngày khi có giá trị. Thứ tự công khai luôn tăng dần theo `(departure_time, id)`.

| Trường hợp | Cách đọc |
|---|---|
| Trang đầu | Một câu SQL lấy trang và tổng số chuyến bằng truy vấn con `COUNT`. Trang rỗng có tổng bằng 0. |
| Các trang tiếp theo | Đếm trước rồi đọc trang trong cùng giao dịch `REPEATABLE READ`. Nếu trang vượt phạm vi, trả danh sách rỗng với tổng chính xác. |
| Trang gần cuối | Đọc giảm dần cả hai khóa từ cuối tập kết quả, giới hạn đúng số dòng còn lại rồi đảo thứ tự trong bộ nhớ. |

### Gộp yêu cầu đồng thời (Request Coalescing)

- [TripController](../../src/main/java/com/example/busbooking/discovery/internal/web/TripController.java) chỉ gộp các lượt tìm công khai không có bộ lọc, cùng `page` và `size` trên một JVM.
- Một yêu cầu đọc dữ liệu. Các yêu cầu trùng đang chờ nhận cùng kết quả hoặc cùng lỗi. Controller xóa khóa trước khi trả kết quả, kể cả khi truy vấn lỗi.
- Mỗi yêu cầu chờ có thời hạn riêng, mặc định 500 ms. Khi hết hạn hoặc bị ngắt, yêu cầu đó nhận `503` và `Retry-After: 1`. Truy vấn gốc vẫn chạy và tiếp tục phục vụ các yêu cầu đang chờ khác. Giới hạn này chỉ áp dụng cho thời gian chờ kết quả dùng chung.
- [TripReadGate](../../src/main/java/com/example/busbooking/reservation/internal/trip/TripReadGate.java) chia sẻ giới hạn đọc giữa hai hàng đợi FIFO. Khi cả hai có yêu cầu, mỗi suất trả lại lần lượt phục vụ tìm chuyến không lọc và nhóm tìm có bộ lọc hoặc xem chi tiết. Khi chỉ một nhóm có tải, nhóm đó có thể dùng toàn bộ suất đọc.
- Lượt tìm có bộ lọc, xem chi tiết, lịch sử vé và các thao tác ghi luôn chạy riêng.

## Hệ quả (Consequences)

- Không còn quan hệ JPA hay SQL chéo module trên đường đọc công khai.
- [Bản sao danh mục](ADR-008-cache-catalogue-snapshots.md) giảm các lần đọc thông tin tuyến và xe. Trang đầu có kết quả luôn tính tổng, kể cả khi chưa đầy trang. Chi phí đếm tổng phụ thuộc số chuyến khớp và kế hoạch thực thi của PostgreSQL.
- Các yêu cầu đồng thời có thể thấy cùng ảnh chụp dữ liệu tại thời điểm giao dịch đọc. Controller không lưu trang đã hoàn tất. Reservation kiểm tra lại trạng thái chuyến và số ghế khi ghi.

## Kiểm chứng (Compliance)

- [Ghép thông tin chuyến với danh mục](../../src/test/java/com/example/busbooking/discovery/DiscoveryModuleTest.java)
- [Gộp yêu cầu trùng và phục hồi sau lỗi](../../src/test/java/com/example/busbooking/discovery/TripControllerTest.java)
- [Thứ tự và tổng số chuyến khi phân trang](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java)
- [Kết quả đọc chuyến và lỗi khi tăng tải ở 200 VU](../../load-tests/RESULTS.md#khả-năng-mở-rộng-theo-người-dùng-user-scalability-ở-200-vu) trên tải hỗn hợp.
- [Đối chứng TTL danh mục](../../load-tests/comparison/README.md#kiểm-chứng-adr-trên-phase-2) đo tác động của cache lên luồng đọc. Hai lượt cùng dùng cách ghép dữ liệu qua hợp đồng module.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
