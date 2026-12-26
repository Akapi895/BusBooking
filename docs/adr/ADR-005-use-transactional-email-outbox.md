# ADR-005 — Transactional Outbox

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-06](../02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo)

Ghi tác vụ email cùng giao dịch nghiệp vụ. Worker gửi sau commit và phục hồi qua hàng đợi PostgreSQL.

## Bối cảnh (Context)

Gửi email đồng bộ kéo dài giao dịch. Nếu worker tự ghép dữ liệu từ nhiều bảng thì Notification phải đọc bảng do các module khác sở hữu.

## Quyết định (Decision)

### Ghi tác vụ trong giao dịch nghiệp vụ

`NotificationCommands` yêu cầu transaction của bên gọi (`MANDATORY`). Khi hủy chuyến, Workflows chuẩn bị dữ liệu từ các hợp đồng module và ghi một tác vụ cho mỗi vé vừa chuyển sang `REFUND_PENDING` đủ thông tin gửi. Dữ liệu người nhận và nội dung được mã hóa khi lưu vào `notification_jobs`. Các dòng được ghi theo lô tối đa 128 trong cùng transaction. Xem [migration V4](../../src/main/resources/db/migration/V4__notification.sql).

### Gửi và phục hồi sau commit

| Tình huống | Cách xử lý |
|---|---|
| Tác vụ đến hạn | Worker nhận dòng bằng `SKIP LOCKED` và lease 60 giây. Worker khác có thể nhận lại khi lease hết hạn. |
| SMTP từ chối rõ ràng | Hẹn gửi lại với khoảng chờ tăng dần. Thư hủy chuyến có cửa sổ thử lại 7 ngày, khoảng chờ tối đa 15 phút. |
| SMTP đã nhận thư | Ghi hoàn tất. Nếu ghi DB lỗi tạm thời, worker thử lại bước ghi nhận kết quả. |
| Mất phản hồi SMTP của thư hủy chuyến | Đặt `failed_at` và giữ payload mã hóa để đối soát. Định danh gửi giữ nguyên qua các lần thử. |

<details>
<summary>Điều phối hàng đợi và hiệu lực của mã</summary>

- Mỗi instance mặc định có hai luồng gửi, xử lý tối đa 10 thư mỗi lô và nghỉ một giây giữa các lô. Worker ưu tiên nhóm thư mã ba lượt rồi đến nhóm còn lại một lượt. Trong từng nhóm, lấy theo `next_attempt_at`, rồi `id`.
- Thư thường thử tối đa 8 lần, khoảng chờ từ 5 đến 120 giây. Job đã kết thúc được dọn sau một ngày.
- `supersedeKey` kết thúc các job cùng key còn chờ. Worker kiểm tra lease, lượt xử lý và trạng thái trước khi gửi. Với OTP và mã đặt lại mật khẩu, worker kiểm tra lại sau phản hồi `354`, trước khi truyền nội dung. Mã phải còn hiệu lực trên 30 giây ở cả hai lần kiểm tra.
- Nếu thư hủy chuyến được nhận lại do lease hết hạn và tổng số lần nhận từ ba trở lên, worker chuyển sang đối soát (`delivery_uncertain`).
- Khi SMTP đã chấp nhận, worker thử ghi nhận kết quả vào PostgreSQL tối đa ba lần. `Message-ID` và `X-BusBooking-Delivery-Id` hỗ trợ đối soát.

</details>

## Hệ quả (Consequences)

- Notification chỉ đọc và ghi bảng của chính nó, và không còn phụ thuộc vòng.
- [Giới hạn gửi và chỉ số hàng đợi](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi) áp dụng theo cấu hình từng instance. Khi tăng số instance, cần kiểm tra lại tổng lưu lượng gửi với hạn mức nhà cung cấp.
- Mã OTP có hiệu lực ngay khi phát hành, không đợi gửi xong. Gửi lại mã thì mã cũ hết hiệu lực ngay, kể cả khi email mới chưa tới.
- Thư hủy chuyến có `failed_at` dừng tự gửi và được giữ để [đối soát, gửi bù](../07-deployment-and-operations.md#đối-soát-thư-hủy-chuyến). SMTP có thể nhận thư trước khi worker kịp đánh dấu hoàn tất. Định danh giúp đối soát. Nếu tiến trình dừng trước khi lưu kết quả, việc nhận lại tác vụ sau khi lease hết hạn vẫn có thể gây trùng thư. Sau lần kiểm tra cuối, mã vẫn có thể bị thay thế trong lúc SMTP nhận thư. Hệ thống chỉ chấp nhận mã đang có hiệu lực khi xác minh.

## Kiểm chứng (Compliance)

- [`NotificationQueueIntegrationTest`](../../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) kiểm tra ưu tiên OTP, giới hạn lô, gửi song song, hai worker dùng chung PostgreSQL, thử lại và phục hồi sau gián đoạn.
- [`SmtpDeliveryTest`](../../src/test/java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) kiểm tra mất phản hồi sau `DATA`, phản hồi `451` và giới hạn thời gian còn lại của OTP.
- [`SmtpMailpitSmokeIT`](../../src/test/java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) kiểm tra đường gửi từ lúc ghi tác vụ trong giao dịch đến khi Mailpit nhận thư.

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
