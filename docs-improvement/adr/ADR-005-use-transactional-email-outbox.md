# ADR-005 — Một hàng đợi email `notification_jobs` thuộc Notification

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Gửi email đồng bộ kéo dài giao dịch. Nếu worker tự ghép dữ liệu từ nhiều bảng thì Notification phải đọc bảng do các module khác sở hữu.

## Quyết định (Decision)

- **Hợp đồng enqueue:**
  - `notification.api.NotificationCommands.enqueue(NotificationRequest)` dùng `MANDATORY`: yêu cầu gửi được ghi trong transaction của bên gọi, nên rollback thì không có email nào được gửi.
  - Khi hủy chuyến, Reservation lấy danh sách vé vừa chuyển sang `REFUND_PENDING` bằng `UPDATE ... RETURNING`. `enqueueTripCancellations` ghi tối đa 128 thông báo mỗi lô trong cùng giao dịch. Mỗi booking có một payload mã hóa riêng.
  - Mỗi loại có factory riêng: `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED`, `SECURITY_ALERT` (V4).
  - `supersedeKey` (ví dụ `verify-email:<userId>`) kết thúc các job cùng key còn chờ.
- **Lưu trữ:** bảng `notification_jobs` (V4) lưu loại thư và thông tin điều phối ở dạng rõ. Người nhận và nội dung được mã hóa AES-256-GCM bằng `OTP_OUTBOX_SECRET`, với dữ liệu liên kết là `kind`.
- **Gửi:**
  - Mỗi instance ưu tiên `VERIFY_EMAIL` và `PASSWORD_RESET` trong ba lượt lấy thư, sau đó ưu tiên các loại còn lại (`REGISTRATION_NOTICE`, `TRIP_CANCELLED`, `SECURITY_ALERT`) một lượt. Nếu nhóm ưu tiên trống, lấy ngay từ nhóm còn lại. Trong từng nhóm, chọn theo `next_attempt_at` rồi `id`.
  - [Hai chỉ mục V4](../../src/main/resources/db/migration/V4__notification.sql) hỗ trợ lấy việc theo nhóm và thứ tự đến hạn. Một câu SQL thử nhóm ưu tiên trước rồi thử nhóm còn lại khi chưa lấy được việc.
  - Bộ đếm lượt được giữ qua các lô. Mỗi luồng chỉ nhận một thư khi sẵn sàng gửi. Mặc định mỗi instance có hai luồng gửi, xử lý tối đa 10 thư mỗi lô và nghỉ một giây sau lô. Thứ tự hoàn tất phụ thuộc vào SMTP.
  - Các instance cùng lấy job bằng `SKIP LOCKED`, lease 60 giây. OTP và cảnh báo đăng ký thử tối đa 8 lần, giãn cách từ 5 đến 120 giây.
  - Khi lần thử thứ 8 thất bại, worker kết thúc tác vụ OTP hoặc cảnh báo đăng ký và xóa nội dung. Nếu worker dừng giữa chừng, tác vụ dọn dẹp xử lý sau khi lease hết hạn. Chỉ instance cập nhật thành công mới tăng bộ đếm. Thư đã hết hạn tính vào `notification.queue.expired`, còn lại tính vào `notification.queue.exhausted` theo loại thư.
  - Nếu chưa truyền nội dung hoặc SMTP phản hồi từ chối (4xx, 5xx), thư hủy chuyến được thử lại sau 5 giây đến tối đa 15 phút. Nếu lần gửi thất bại khi công việc đã tồn tại ít nhất 7 ngày, worker ghi `failed_at`, giữ payload mã hóa và phát log ERROR `TRIP_NOTICE_DELIVERY_FAILED`.
  - Khi đã bắt đầu truyền nội dung thư hủy chuyến nhưng không nhận được xác nhận hoặc từ chối rõ ràng, worker đặt `failed_at`, ghi `smtp_ack_unknown` và dừng gửi tự động. Chỉ gửi bù khi đã xác nhận nhà cung cấp chưa nhận thư.
  - Trước khi kết nối SMTP, worker kiểm tra lượt xử lý, lease và trạng thái tác vụ. Với OTP xác minh email và đặt lại mật khẩu, worker truy vấn lại ngay sau phản hồi `354`, trước khi ghi nội dung. Cả hai lần đều yêu cầu mã còn hiệu lực trên 30 giây.
  - Identity kết thúc thư cũ trong cùng giao dịch khi cấp mã mới, dùng mã hoặc hết lượt nhập. Nếu giao dịch này đã commit trước lần kiểm tra cuối, worker dừng truyền, không ghi nhận gửi thành công và không xếp lại thư cũ.
  - Mỗi tác vụ giữ nguyên `Message-ID` và `X-BusBooking-Delivery-Id` qua các lần gửi. Khi SMTP đã chấp nhận, worker chỉ thử ghi nhận kết quả vào PostgreSQL tối đa ba lần.
  - Nếu nhận lại thư hủy chuyến do lease hết hạn và tổng số lượt nhận đã từ ba trở lên, worker đặt `failed_at` với lý do `delivery_uncertain` trong log. Mọi lượt nhận đều được tính, kể cả lần gửi lỗi trước đó.
  - Job đã kết thúc được xóa sau một ngày.
- **Dữ liệu do bên gọi chuẩn bị:**
  - Identity tự ghi challenge OTP và đặt lại mật khẩu trong transaction của mình, cùng lúc enqueue. Email đặt lại mật khẩu chuyển sang bất đồng bộ.
  - Email hủy chuyến do Workflows enqueue. Email người nhận lấy qua `IdentityQueries`, tên tuyến lấy qua `CatalogueQueries`.

## Hệ quả (Consequences)

- Notification chỉ đọc và ghi bảng của chính nó, và không còn phụ thuộc vòng.
- [Giới hạn gửi và chỉ số hàng đợi](../07-deployment-and-operations.md#chỉ-số-cần-theo-dõi) áp dụng theo cấu hình từng instance. Khi tăng số instance, cần kiểm tra lại tổng lưu lượng gửi với hạn mức nhà cung cấp.
- Mã OTP có hiệu lực ngay khi phát hành, không đợi gửi xong. Gửi lại mã thì mã cũ hết hiệu lực ngay, kể cả khi email mới chưa tới.
- Thư hủy chuyến có `failed_at` dừng tự gửi và được giữ để [đối soát, gửi bù](../07-deployment-and-operations.md#đối-soát-thư-hủy-chuyến). SMTP có thể nhận thư trước khi worker kịp đánh dấu hoàn tất. Định danh giúp đối soát. Nếu tiến trình dừng trước khi lưu kết quả, việc nhận lại tác vụ sau khi lease hết hạn vẫn có thể gây trùng thư. Sau lần kiểm tra cuối, mã vẫn có thể bị thay thế trong lúc SMTP nhận thư. Hệ thống chỉ chấp nhận mã đang có hiệu lực khi xác minh.

## Kiểm chứng (Compliance)

- [`NotificationQueueIntegrationTest`](../../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) kiểm tra ưu tiên OTP, giới hạn lô, gửi song song, hai worker dùng chung PostgreSQL, thử lại và phục hồi sau gián đoạn.
- [`SmtpDeliveryTest`](../../src/test/java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) kiểm tra mất phản hồi sau `DATA`, phản hồi `451` và giới hạn thời gian còn lại của OTP.
- [`SmtpMailpitSmokeIT`](../../src/test/java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) kiểm tra đường gửi từ lúc ghi tác vụ trong giao dịch đến khi Mailpit nhận thư.

**Yêu cầu liên quan** · [ASR-05](../02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi), [ASR-06](../02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo)

---

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
