# ADR-008 — Bản sao danh mục trong bộ nhớ cho tìm chuyến

## Bối cảnh

Theo ADR-002, mỗi lượt tìm chuyến hoặc xem chi tiết chuyến từng tốn tối đa bốn lần lấy connection và bốn câu SQL:

1. tìm ID tuyến;
2. lấy một trang chuyến;
3. lấy tên tuyến và địa điểm;
4. lấy loại xe và nhà xe.

Ba trong bốn câu đọc lại cùng một tập dữ liệu nhỏ và hầu như không đổi: vài chục tuyến, vài trăm xe. Mỗi câu tốn chi phí cố định ở cả backend (connection, transaction, mapping) lẫn PostgreSQL (phân tích, lập kế hoạch, commit), và khi pool có hàng chờ thì mỗi lần lấy connection lại phải xếp hàng.

## Quyết định

- `catalogue.internal.application.CatalogueSnapshot` giữ trong bộ nhớ một bản sao **chỉ gồm dữ liệu hiển thị**: điểm đầu cuối và tên của tuyến, loại xe, sức chứa, tên nhà xe. `CatalogueQueries` trả lời `routeIdsBetween`, `routeSummaries` và `vehicleSummaries` từ bản sao này.
- **Làm mới:**
  - Bản sao được nạp lại khi cũ hơn `catalogue.snapshot-ttl` (mặc định 30 s, biến `CATALOGUE_SNAPSHOT_TTL`; đặt 0 là tắt).
  - Trong lúc một luồng nạp lại, các luồng khác dùng bản cũ.
  - Lần nạp đầu tiên thì mọi luồng chờ.
- **Thấy thay đổi ngay trên instance ghi:** mọi thao tác ghi danh mục gọi `invalidateAfterCommit()`. Bản sao bị bỏ ngay sau khi transaction ghi commit, nên instance thực hiện ghi thấy thay đổi ngay.
- **Không bao giờ thiếu dữ liệu:** ID chưa có trong bản sao (ví dụ vừa được tạo ở instance khác) được tra riêng trong DB.
- **Không đưa vào bản sao:** ghế trống, giá, trạng thái và giờ chạy luôn đọc từ Core. Đặt, xác nhận và hủy vé vẫn kiểm tra dưới khóa dòng chuyến.

## Hệ quả

- Trường hợp thường gặp, một lượt tìm chỉ còn một truy vấn `trips`. Đo trong container giới hạn 2 CPU cho backend và 2 CPU cho PostgreSQL, với 50.000 chuyến:

  | Phép đo | Trước | Sau |
  |---|---|---|
  | Tải bão hòa | 585 rps, p95 110 ms | 1.236 rps, p95 55 ms |
  | Cùng tải cố định khoảng 245 rps: CPU PostgreSQL | 0,42 core | 0,23 core |
  | Cùng tải cố định khoảng 245 rps: CPU backend | 0,57 core | 0,34 core |

- Khi chạy nhiều instance, instance khác có thể hiển thị tên tuyến/xe cũ, hoặc chưa thấy tuyến mới khi lọc theo điểm đi/đến, trong tối đa một TTL. Mức này nằm trong giới hạn độ mới hiển thị 30 s.
- Profile `test` đặt TTL bằng 0, để các test chèn dữ liệu bằng SQL rồi tìm ngay vẫn đúng. Hành vi của bản sao có unit test riêng.
