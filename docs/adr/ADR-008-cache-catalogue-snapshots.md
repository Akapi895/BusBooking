# ADR-008 — Cache danh mục

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng)

Lưu snapshot danh mục trên từng instance. Kiểm tra phiên bản dùng chung để làm mới.

## Bối cảnh (Context)

Theo ADR-002, mỗi lượt tìm chuyến hoặc xem chi tiết chuyến từng tốn tối đa bốn lần lấy connection và bốn câu SQL:

1. tìm ID tuyến;
2. lấy một trang chuyến;
3. lấy tên tuyến và địa điểm;
4. lấy loại xe và nhà xe.

Ba trong bốn câu đọc lại cùng một tập dữ liệu nhỏ và hầu như không đổi: vài chục tuyến, vài trăm xe. Mỗi câu tốn chi phí cố định ở cả backend (connection, transaction, mapping) lẫn PostgreSQL (phân tích, lập kế hoạch, commit), và khi pool có hàng chờ thì mỗi lần lấy connection lại phải xếp hàng.

## Quyết định (Decision)

- `CatalogueSnapshot` quản lý hai bản sao độc lập trên mỗi instance.
  - `trips` lưu điểm đầu cuối, tên tuyến, loại xe, sức chứa và tên nhà xe. Khi có cả hai đầu tuyến, `routeIdsBetween` tra bảng băm theo cặp có thứ tự `(originId, destinationId)` với chi phí trung bình O(1). Ràng buộc `uk_routes_origin_destination` bảo đảm cặp này duy nhất. Lọc một đầu tuyến vẫn duyệt danh mục.
  - `locations` lưu danh sách địa điểm công khai theo thứ tự PostgreSQL trả về. Tìm theo từ khóa và tra cứu của ADMIN vẫn đọc PostgreSQL.
- **Làm mới theo phiên bản**
  - Khi phiên bản không đổi, lần kiểm tra thành công gia hạn bản sao. Cơ chế dự phòng dùng TTL 30 giây tính từ lần nạp hoặc xác minh thành công gần nhất. Đặt `CATALOGUE_SNAPSHOT_TTL=0` để tắt cả hai bản sao và bỏ qua truy vấn phiên bản.
  - Nếu không xác minh được và TTL hết hạn, một luồng nạp lại. Các luồng khác có thể dùng dữ liệu cũ cùng thế hệ trong lúc nạp. Khi chưa có dữ liệu hoặc bản sao đã bị vô hiệu hóa, các luồng chờ lần nạp hiện tại.
- **Sau commit**, thay đổi địa điểm vô hiệu hóa cả hai bản sao vì tên địa điểm xuất hiện trong tuyến. Thay đổi tuyến, xe hoặc nhà xe chỉ vô hiệu hóa `trips`. Các instance khác phát hiện thay đổi qua phiên bản dùng chung.
- Theo dõi [chỉ số bộ nhớ đệm](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi) qua Micrometer.
- **Tra cứu theo ID.** Khi ghép dữ liệu của chuyến, `routeSummaries` và `vehicleSummaries` tra thêm trong DB theo lô nếu bản sao thiếu ID. Khi lọc theo điểm đi và đến, `routeIdsBetween` có thể chưa thấy tuyến mới cho tới lần kiểm tra phiên bản kế tiếp.
- **Không đưa vào bản sao:** ghế trống, giá, trạng thái và giờ chạy luôn đọc từ Reservation. Đặt, xác nhận và hủy vé vẫn kiểm tra dưới khóa dòng chuyến.

### Đồng bộ giữa các instance

1. [Flyway V2](../../src/main/resources/db/migration/V2__catalogue.sql) tạo một dòng trong `public.catalogue_revision`. Trigger tăng phiên bản theo câu lệnh ghi ngay trong giao dịch thay đổi danh mục. Rollback hoàn tác cả thay đổi và phiên bản.
2. [CatalogueSnapshot](../../src/main/java/com/example/busbooking/catalogue/internal/application/CatalogueSnapshot.java) kiểm tra phiên bản khi đọc lần đầu và ở lượt đọc đầu tiên sau mỗi khoảng `CATALOGUE_REVISION_INTERVAL` (mặc định 1 giây). Hai bản sao dùng chung một lần kiểm tra. Sau một commit cục bộ, lượt đọc tiếp theo kiểm tra phiên bản trước khi nạp lại. Instance không có lượt đọc không truy vấn định kỳ.
3. Một luồng kiểm tra phiên bản. Các lượt đọc đồng thời có thể tiếp tục dùng bản đã xác minh trong khi chờ PostgreSQL. Khi chưa có mốc phiên bản hoặc vừa có commit cục bộ, các luồng cùng chờ một lần kiểm tra.
4. Khi phát hiện thay đổi, instance vô hiệu hóa bản sao tương ứng trước khi đọc lại. Lượt đọc trong giao dịch truy vấn trực tiếp PostgreSQL để tránh đưa dữ liệu chưa commit vào cache.

### Xác thực lại phản hồi HTTP

- [GET /api/locations](../05-api-design.md#533-tra-cứu-địa-điểm-và-chuyến-xe-public-locations-and-trips) trả `ETag` theo nội dung và thứ tự của kết quả. Trình duyệt có thể lưu riêng và phải xác thực lại trước khi dùng. Khi `If-None-Match` khớp, API trả `304` với phần thân rỗng.
- Controller luôn lấy danh sách từ Catalogue trước khi so sánh. Chỉ danh sách đầy đủ dùng lại DTO và ETag khi vẫn là cùng bản sao bất biến. Kết quả lọc theo từ khóa không lưu trong bộ nhớ của controller.

### Làm nóng trước khi nhận tải

- Khi bật `catalogue.warmup-enabled`, [PublicReadWarmup](../../src/main/java/com/example/busbooking/discovery/internal/web/PublicReadWarmup.java) gọi `GET /api/locations`, `GET /api/trips?size=20&compact=true` và chi tiết chuyến đầu tiên qua HTTP loopback. Nếu chưa có chuyến, ứng dụng nạp thông tin tuyến và xe qua hợp đồng của Catalogue.
- Khi có điểm đi và ngày phù hợp, ứng dụng thử lần lượt các truy vấn tìm theo ngày và đọc chi tiết. Có hai truy vấn khi chỉ biết điểm đi. Nếu có cả điểm đến hợp lệ, ứng dụng thử thêm tìm theo điểm đến và theo cặp điểm.
- Sau khi các truy vấn thử thành công, mỗi truy vấn chạy trên một luồng ảo riêng và có thể tái sử dụng kết nối HTTP. Mỗi truy vấn được gọi tối đa 400 lần, kể cả lần thử. Tất cả dùng chung 5 giây tính từ lần thử đầu tiên.
- Bước tùy chọn này ngừng phát yêu cầu khi hết thời gian, gặp lỗi I/O hoặc nhận HTTP khác `200`. Ứng dụng đợi các yêu cầu đang chạy kết thúc trước khi báo sẵn sàng, nên tổng thời gian có thể vượt 5 giây.
- Spring Boot hoàn tất bước này trước khi chuyển sang `ACCEPTING_TRAFFIC`. Compose kiểm tra `/readyz`. Các lệnh gọi trực tiếp đến cổng API có thể đến sớm hơn nếu client bỏ qua readiness.

## Hệ quả (Consequences)

- Khi bản sao có đủ dữ liệu, Reservation lấy trang đầu và tổng số chuyến trong một câu SQL. Các trang sau dùng truy vấn đếm riêng theo [quy tắc phân trang](ADR-002-compose-trip-read-models.md#quyết-định-decision).
- Nhất quán cuối cùng (eventual consistency). Khoảng kiểm tra một giây chưa tính thời gian chờ kết nối và nạp lại. Khi đọc phiên bản lỗi, instance chưa có mốc đối chiếu sẽ đọc trực tiếp PostgreSQL. Instance đã có mốc tiếp tục dùng TTL và thử lại ở kỳ tiếp theo.
- Các lệnh ghi danh mục cùng cập nhật một dòng. Cần đo lại tranh chấp nếu danh mục thay đổi thường xuyên. Giữ ghế và xác nhận vé không ghi dòng này.
- Bước làm nóng tăng thời gian chờ readiness. Có thể tắt qua `CATALOGUE_WARMUP_ENABLED=false` theo [hướng dẫn vận hành](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi).
- Profile `test` đặt TTL bằng 0, để các test chèn dữ liệu bằng SQL rồi tìm ngay vẫn đúng. Hành vi của bản sao có unit test riêng.

## Kiểm chứng (Compliance)

- [Phiên bản, TTL và lỗi đọc](../../src/test/java/com/example/busbooking/business/CatalogueSnapshotTest.java)
- [Đồng bộ phiên bản danh mục và rollback](../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java)
- [Readiness và nạp cache](../../src/test/java/com/example/busbooking/api/ActuatorIntegrationTest.java)
- [ETag và phản hồi 304](../../src/test/java/com/example/busbooking/integration/LocationManagementIntegrationTest.java)
- [Kết quả đối chứng TTL trên một JVM](../../load-tests/RESULTS.md#kiểm-chứng-quyết-định-kiến-trúc) đo P95 tìm chuyến và số lệnh SQL.
- [Đối chứng cache](../../load-tests/comparison/README.md#kiểm-chứng-adr-trên-phase-2) so sánh TTL `0` và `30s` ở High. Kiểm tra cache hit, P95 tìm chuyến và mức sử dụng connection.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
