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

## Hệ quả (Consequences)

Khi xác nhận hoặc hủy, hệ thống khóa chuyến trước khi khóa vé. [Sức chứa của chuyến](ADR-004-store-trip-seat-capacity.md) là giới hạn khi hoàn ghế. Các giao dịch tranh cùng một chuyến có thể phải chờ nhau. `BookingAdmission` giới hạn yêu cầu đồng thời theo chuyến và tổng trên từng instance. Khi hết chỗ chờ hoặc hết thời gian chờ, API trả `503` kèm `Retry-After`. Giao diện thử lại tối đa một lần với cùng khóa nếu yêu cầu vẫn còn hiệu lực.

## Kiểm chứng (Compliance)

Đối chiếu [hợp đồng đặt vé](../05-api-design.md#534-booking), [truy vấn đối soát tồn ghế](../04-database-design.md#47-migration-và-vận-hành-schema) và [kiểm thử tranh ghế, rollback và hết hạn](../08-verification-and-validation.md#đặt-vé-và-quản-lý-chuyến).

Đối chiếu thay đổi trạng thái vé với số ghế còn lại sau từng giao dịch. Xem [`TripBookingIntegrationTest`](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-đúng-đắn-của-giao-dịch), [ASR-03](../02-architecture-drivers.md#asr-03--xử-lý-chuyến-nóng), [ASR-09](../02-architecture-drivers.md#asr-09--khả-năng-thay-đổi-và-tích-hợp)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
