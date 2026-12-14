# ADR-008 — Bản sao danh mục trong bộ nhớ cho tìm chuyến

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Theo ADR-002, mỗi lượt tìm chuyến hoặc xem chi tiết chuyến từng tốn tối đa bốn lần lấy connection và bốn câu SQL:

1. tìm ID tuyến;
2. lấy một trang chuyến;
3. lấy tên tuyến và địa điểm;
4. lấy loại xe và nhà xe.

Ba trong bốn câu đọc lại cùng một tập dữ liệu nhỏ và hầu như không đổi: vài chục tuyến, vài trăm xe. Mỗi câu tốn chi phí cố định ở cả backend (connection, transaction, mapping) lẫn PostgreSQL (phân tích, lập kế hoạch, commit), và khi pool có hàng chờ thì mỗi lần lấy connection lại phải xếp hàng.

## Quyết định (Decision)

- `catalogue.internal.application.CatalogueSnapshot` giữ trong bộ nhớ một bản sao **chỉ gồm dữ liệu hiển thị**: điểm đầu cuối và tên của tuyến, loại xe, sức chứa, tên nhà xe. `CatalogueQueries` trả lời `routeIdsBetween`, `routeSummaries` và `vehicleSummaries` từ bản sao này.
- **Làm mới:**
  - Truy vấn đầu tiên sau khi hết TTL kích hoạt nạp lại bản sao. TTL do `catalogue.snapshot-ttl` quy định, mặc định 30 giây. Đặt `CATALOGUE_SNAPSHOT_TTL=0` để tắt bản sao.
  - Trong lúc một luồng nạp lại, các luồng khác dùng bản cũ.
  - Lần nạp đầu tiên thì mọi luồng chờ.
- **Sau khi ghi danh mục**, `invalidateAfterCommit()` tăng số phiên bản trên instance vừa commit. Truy vấn tiếp theo phát hiện bản sao cũ và nạp lại. Các instance khác vẫn dùng bản sao riêng cho tới khi hết TTL hoặc có thay đổi cục bộ.
- **Tra cứu theo ID.** Khi ghép dữ liệu của chuyến, `routeSummaries` và `vehicleSummaries` tra thêm trong DB theo lô nếu bản sao thiếu ID. Khi lọc theo điểm đi và đến, `routeIdsBetween` vẫn có thể chưa thấy tuyến mới trên instance khác.
- **Không đưa vào bản sao:** ghế trống, giá, trạng thái và giờ chạy luôn đọc từ Reservation. Đặt, xác nhận và hủy vé vẫn kiểm tra dưới khóa dòng chuyến.

## Hệ quả (Consequences)

- Khi bản sao có đủ dữ liệu, Reservation đọc một trang `trips` và có thể chạy thêm `COUNT` theo [quy tắc phân trang](ADR-002-compose-trip-read-models.md#quyết-định-decision).
- TTL là mốc kiểm tra độ mới khi đọc. Trong lúc một luồng nạp lại, luồng khác vẫn có thể đọc dữ liệu đã quá TTL. Vì thế 30 giây không phải giới hạn tuyệt đối về độ trễ hiển thị trên toàn cụm.
- Profile `test` đặt TTL bằng 0, để các test chèn dữ liệu bằng SQL rồi tìm ngay vẫn đúng. Hành vi của bản sao có unit test riêng.

## Kiểm chứng (Compliance)

Kiểm tra dữ liệu danh mục mà Discovery nhận được khi bản sao được cập nhật. Xem [`CatalogueSnapshotTest`](../../src/test/java/com/example/busbooking/business/CatalogueSnapshotTest.java).

**Yêu cầu liên quan** · [ASR-04](../02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
