# ADR-012 — Kiểm soát đồng thời đặt vé

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng)

Giới hạn yêu cầu giữ ghế trước giao dịch, trừ ghế bằng UPDATE có điều kiện và thống nhất thứ tự khóa.

## Bối cảnh (Context)

Nhiều USER có thể tranh cùng những ghế cuối. PostgreSQL phải tuần tự hóa các lệnh ghi cùng dòng chuyến. Nếu yêu cầu giữ kết nối DB trong khi chờ khóa, một chuyến nóng có thể làm chậm cả những chuyến còn ghế. [ADR-004](ADR-004-manage-seat-inventory-and-booking-lifecycle.md) xác định các bất biến tồn ghế và vòng đời vé cần bảo toàn.

## Quyết định (Decision)

### Đồng thời trong giao dịch

Sau khi giữ được khóa dòng chuyến bằng `UPDATE … RETURNING`, Reservation dùng một câu SQL để kiểm tra hạn mức tài khoản, tạo vé `HELD` và gắn mã vé vào khóa idempotency nếu có. Bước này tách khỏi lệnh trừ ghế để PostgreSQL ở mức `READ COMMITTED` thấy vé mà giao dịch giữ khóa trước đó vừa commit. Quá hạn mức hoặc không gắn được khóa thì giao dịch rollback cả vé, ghế và khóa mới.

Trước khi ghi, Reservation kiểm tra nhanh số ghế trên chuyến còn mở bán. Nếu thiếu ghế và chưa có khóa idempotency tương ứng, trả `409` sớm. Nếu đã có khóa, xử lý gửi lại trước khi quyết định trừ ghế. Câu lệnh cập nhật có điều kiện quyết định việc trừ ghế. Hạn mức tài khoản được kiểm tra sau khi khóa dòng chuyến.

Các giao dịch xác nhận, hủy từng vé và ghi nhận hoàn tiền đọc và khóa các dòng cần thiết qua JDBC rồi cập nhật với `UPDATE ... RETURNING`. Khi xác nhận hoặc hủy vé, một câu SQL kiểm tra quyền truy cập, khóa chuyến rồi khóa vé. Xác nhận dùng `FOR SHARE` trên chuyến để nhiều vé khác nhau có thể được xác nhận đồng thời. Hủy vé cần hoàn ghế nên dùng `FOR NO KEY UPDATE` trên chuyến. Cả hai thao tác đều khóa vé bằng `FOR NO KEY UPDATE` trước khi kiểm tra thời hạn và trạng thái.

### Kiểm soát tiếp nhận (Admission Control)

[BookingAdmission](../../src/main/java/com/example/busbooking/reservation/internal/booking/BookingAdmission.java) kiểm tra suất theo tài khoản và chuyến trước khi cấp suất toàn JVM. Yêu cầu chờ bên ngoài transaction nên chưa chiếm kết nối DB.

| Giới hạn mặc định | Phạm vi mỗi JVM |
|---|---|
| Giữ ghế đang xử lý | 2 lượt mỗi chuyến, 8 lượt tổng cộng. Các yêu cầu đã chờ theo chuyến dùng tối đa 6 trong 8 suất. |
| Yêu cầu vé đang xử lý | Tối đa 2 lượt mỗi tài khoản, tính cả giữ, xác nhận và hủy vé. |
| Hàng chờ | 168 yêu cầu tổng cộng, gồm tối đa 160 yêu cầu chờ theo chuyến. |
| Thời gian chờ | Tối đa 2 giây, trong đó chờ suất chung tối đa 500 ms. |

Với 1, 2 và 3 JVM, tối đa 2, 4 và 6 yêu cầu cùng chuyến có thể vào giao dịch đồng thời. PostgreSQL tuần tự hóa cập nhật cùng dòng. Xem [chỉ số timeout theo giai đoạn](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi) để xác định nơi phát sinh chờ.

### Thu hồi ghế hết hạn

Mỗi giao dịch xử lý tối đa 128 chuyến, ưu tiên chuyến có vé quá hạn lâu nhất. Tác vụ khóa chuyến trước khi cập nhật vé và tồn ghế, dùng `SKIP LOCKED` để nhường chuyến đang được giao dịch khác xử lý. Mỗi lượt chạy tiếp tối đa 64 lô và commit riêng từng lô. Khi lô lấy được ít hơn 128 chuyến, tác vụ nhường phần còn lại cho kỳ chạy tiếp theo.

## Hệ quả (Consequences)

- Các giao dịch trên cùng chuyến vẫn có thể chờ nhau. Giữ thứ tự khóa chuyến rồi vé. Hạn chế số yêu cầu chờ trước giao dịch để bảo vệ tài nguyên chung.
- Khi hết chỗ chờ hoặc hết thời gian chờ, API trả `503` cùng `Retry-After`. Giao diện thử lại tối đa một lần với cùng khóa khi yêu cầu còn hiệu lực.
- Các instance phối hợp tính nhất quán qua PostgreSQL. Việc giới hạn tiếp nhận theo từng JVM có thể thay đổi nếu số liệu chứng minh cần kiểm soát toàn cụm.

## Kiểm chứng (Compliance)

- Kiểm tra tranh chấp, rollback và hết hạn bằng [TripBookingIntegrationTest](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) và [BookingAdmissionTest](../../src/test/java/com/example/busbooking/api/BookingAdmissionTest.java).
- [S2 trong fixed](../../load-tests/TEST-PLAN.md#ma-trận-kịch-bản-kiến-trúc) nghiệm thu ASR-02. S1, S6 và S8 cung cấp bằng chứng về độ trễ và hành vi theo tải cho ASR-03. Đối soát ASR-01 cho giao dịch ghi.
- [Kết quả S2](../../load-tests/RESULTS.md#giữ-ghế-trên-chuyến-thường-asr-02) ghi kết quả theo từng phiên bản và điều kiện đo.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
