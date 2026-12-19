# ADR-012 — Giữ ghế, xác nhận và hoàn tiền

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Booking của bản gốc chỉ có `CONFIRMED` và `CANCELLED`. Khi nhiều `USER` đặt cùng chuyến, cần giữ đủ ghế trong lúc chờ xác nhận, tránh trừ ghế hai lần nếu mất phản hồi và theo dõi riêng các vé phải hoàn tiền khi hủy chuyến.

## Quyết định (Decision)

[Reservation](../../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) ghi booking và thay đổi tồn ghế trong cùng giao dịch. [V3](../../src/main/resources/db/migration/V3__core.sql) kiểm tra sức chứa, tổng tiền bằng đơn giá nhân số lượng, hạn giữ ghế và thời điểm hoàn tiền.

| Thao tác | Trạng thái và tác động |
|---|---|
| Tạo vé | `UPDATE … RETURNING` trừ ghế khi chuyến còn đủ điều kiện. Vé vào `HELD`, mặc định giữ 10 phút (`booking.hold-minutes`). Tổng số ghế `HELD` và `CONFIRMED` của một tài khoản trên một chuyến mặc định tối đa 10 (`booking.max-seats-per-user-per-trip`). |
| Gửi lại yêu cầu | Nếu có `Idempotency-Key`, lưu khóa theo tài khoản trong 24 giờ. Cùng nội dung trả về trạng thái hiện tại của vé cũ. Khác nội dung trả `409`. |
| Xác nhận | Chủ vé hoặc `ADMIN` đã xác thực 2FA xác nhận trước hạn và trước giờ khởi hành. Vé thành `CONFIRMED`, không trừ ghế lần nữa. |
| Hết hạn hoặc hủy vé | `expireHolds` chuyển vé quá hạn sang `EXPIRED`. Hủy vé hợp lệ chuyển sang `CANCELLED`. `USER` chỉ được hủy khi thời gian còn lại lớn hơn `cancellation_notice_minutes` của vé. Giá trị được chốt khi giữ theo `booking.cancellation-notice-minutes`, mặc định 30 phút. `ADMIN` có thể hủy đến trước khi chuyến khởi hành. Mỗi vé chỉ trả ghế một lần. Khi rời `HELD`, hệ thống xóa `hold_expires_at`. |
| Hủy chuyến (FR-23) | Vé `HELD` chuyển sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING`. Workflows xếp [email hủy chuyến](ADR-005-use-transactional-email-outbox.md) vào hàng đợi. |
| Ghi nhận hoàn tiền (FR-24) | Sau khi hoàn tiền bên ngoài, `ADMIN` chuyển vé sang `REFUNDED`. Thời điểm hoàn tiền phải sau thời điểm đặt. |

Sau khi giữ được khóa dòng chuyến bằng `UPDATE … RETURNING`, Reservation dùng một câu SQL để kiểm tra hạn mức tài khoản, tạo vé `HELD` và gắn mã vé vào khóa idempotency nếu có. Bước này tách khỏi lệnh trừ ghế để PostgreSQL ở mức `READ COMMITTED` thấy vé mà giao dịch giữ khóa trước đó vừa commit. Quá hạn mức hoặc không gắn được khóa thì giao dịch rollback cả vé, ghế và khóa mới.

Giữ phương án A theo [kết quả chấm lại ASR-02](../appendices/performance-history.md#đánh-giá-lại-asr-02). Cả hai bản đạt SLO của chuyến thường. Bản A có ít phản hồi 503 lần đầu hơn trong phép đo chính và cơ chế tiếp nhận đơn giản hơn.

Để nghiệm thu ASR-02 hiện tại, dùng `fixed` trên Phase 2 theo [chương 08](../08-verification-and-validation.md#giữ-ghế-trên-chuyến-thường-asr-02). Phép so sánh hai phương án tiếp nhận ở trên chỉ giải thích quyết định thiết kế.

Sau xác thực, [BookingAdmission](../../src/main/java/com/example/busbooking/reservation/internal/booking/BookingAdmission.java) cấp suất theo chuyến trước khi cấp suất giao dịch. Trên mỗi JVM, các chuyến dùng chung tối đa 160 chỗ chờ theo chuyến trong tổng số 168 chỗ chờ. Nhóm đã phải chờ theo chuyến dùng tối đa 6 trong 8 suất giao dịch. Tổng thời gian chờ tối đa là 2 giây, trong đó các bước chờ suất giao dịch chung chiếm tối đa 500 ms. Yêu cầu đang xếp hàng chưa lấy kết nối DB.

Trước khi ghi, Reservation kiểm tra nhanh số ghế trên chuyến còn mở bán. Nếu thiếu ghế và chưa có khóa idempotency tương ứng, trả `409` sớm. Nếu đã có khóa, xử lý gửi lại trước khi quyết định trừ ghế. Câu lệnh cập nhật có điều kiện quyết định việc trừ ghế. Hạn mức tài khoản được kiểm tra sau khi khóa dòng chuyến.

Giới hạn theo chuyến áp dụng trên từng JVM. Với 1, 2 và 3 JVM, tối đa 2, 4 và 6 yêu cầu cùng chuyến có thể vào giao dịch đồng thời. PostgreSQL tuần tự hóa cập nhật cùng dòng. [Phép đo A/B](../appendices/performance-history.md#kiểm-tải-ab-trên-1-2-và-3-jvm) ghi nhận chủ yếu hết hạn chờ trước giao dịch, chưa đủ căn cứ để thêm khóa phân tán. Xem xét lại khi thời gian chờ khóa DB tăng theo số JVM.

[Phép đo cô lập tài nguyên](../appendices/performance-history.md#cô-lập-http-kết-nối-và-máy-phát-tải) chưa chứng minh được lợi ích ổn định của virtual thread và pool xác thực riêng trên 1–3 JVM. Giữ Tomcat với platform thread và một pool HikariCP dùng chung cho xác thực và nghiệp vụ.

### Thu hồi ghế hết hạn

Mỗi giao dịch xử lý tối đa 128 chuyến, ưu tiên chuyến có vé quá hạn lâu nhất. Tác vụ khóa chuyến trước khi cập nhật vé và tồn ghế, dùng `SKIP LOCKED` để nhường chuyến đang được giao dịch khác xử lý. Mỗi lượt chạy tiếp tối đa 64 lô và commit riêng từng lô. Khi lô lấy được ít hơn 128 chuyến, tác vụ nhường phần còn lại cho kỳ chạy tiếp theo.

Các giao dịch xác nhận, hủy từng vé và ghi nhận hoàn tiền đọc và khóa các dòng cần thiết qua JDBC rồi cập nhật với `UPDATE ... RETURNING`. Khi xác nhận hoặc hủy vé, một câu SQL kiểm tra quyền truy cập, khóa chuyến rồi khóa vé. Xác nhận dùng `FOR SHARE` trên chuyến để nhiều vé khác nhau có thể được xác nhận đồng thời. Hủy vé cần hoàn ghế nên dùng `FOR NO KEY UPDATE` trên chuyến. Cả hai thao tác đều khóa vé bằng `FOR NO KEY UPDATE` trước khi kiểm tra thời hạn và trạng thái.

## Hệ quả (Consequences)

Khi xác nhận hoặc hủy, hệ thống khóa chuyến trước khi khóa vé. [Sức chứa của chuyến](ADR-004-store-trip-seat-capacity.md) là giới hạn khi hoàn ghế. Các giao dịch tranh cùng một chuyến có thể phải chờ nhau. `BookingAdmission` giới hạn yêu cầu đồng thời theo chuyến và tổng trên từng instance. Khi hết chỗ chờ hoặc hết thời gian chờ, API trả `503` kèm `Retry-After`. Giao diện thử lại tối đa một lần với cùng khóa nếu yêu cầu vẫn còn hiệu lực.

## Kiểm chứng (Compliance)

Đối chiếu [hợp đồng đặt vé](../05-api-design.md#534-booking), [truy vấn đối soát tồn ghế](../04-database-design.md#47-migration-và-vận-hành-schema) và [kiểm thử tranh ghế, rollback và hết hạn](../08-verification-and-validation.md#đặt-vé-và-quản-lý-chuyến).

Đối chiếu thay đổi trạng thái vé với số ghế còn lại sau từng giao dịch. Xem [`TripBookingIntegrationTest`](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
