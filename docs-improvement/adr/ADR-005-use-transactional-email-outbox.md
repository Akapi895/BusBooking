# ADR-005 — Một hàng đợi email `notification_jobs` thuộc Notification

## Trạng thái (Status)

**Accepted** · Đã áp dụng.

## Bối cảnh (Context)

Gửi email đồng bộ kéo dài giao dịch. Nếu worker tự ghép dữ liệu từ nhiều bảng thì Notification phải đọc bảng do các module khác sở hữu.

## Quyết định (Decision)

- **Hợp đồng enqueue:**
  - `notification.api.NotificationCommands.enqueue(NotificationRequest)` dùng `MANDATORY`: yêu cầu gửi được ghi trong transaction của bên gọi, nên rollback thì không có email nào được gửi.
  - Mỗi loại có factory riêng: `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED`.
  - `supersedeKey` (ví dụ `verify-email:<userId>`) kết thúc các job cùng key còn chờ.
- **Lưu trữ:** bảng `notification_jobs` (V4) lưu loại thư và thông tin điều phối ở dạng rõ. Người nhận và nội dung được mã hóa AES-256-GCM bằng `OTP_OUTBOX_SECRET`, với dữ liệu liên kết là `kind`.
- **Gửi:**
  - Các instance cùng lấy job bằng `SKIP LOCKED`, lease 60 giây. OTP và cảnh báo đăng ký thử tối đa 8 lần, giãn cách từ 5 đến 120 giây.
  - Thư hủy chuyến thử lại từ 5 giây đến tối đa 15 phút giữa hai lần thử. Nếu lần gửi thất bại khi công việc đã tồn tại ít nhất 7 ngày, worker ghi `failed_at`, giữ payload mã hóa và phát log ERROR `TRIP_NOTICE_DELIVERY_FAILED`.
  - Job hết hạn (ví dụ OTP đã quá hạn) thì không gửi.
  - Job đã kết thúc được xóa sau một ngày.
- **Dữ liệu do bên gọi chuẩn bị:**
  - Identity tự ghi challenge OTP và đặt lại mật khẩu trong transaction của mình, cùng lúc enqueue. Email đặt lại mật khẩu chuyển sang bất đồng bộ.
  - Email hủy chuyến do Workflows enqueue. Email người nhận lấy qua `IdentityQueries`, tên tuyến lấy qua `CatalogueQueries`.

## Hệ quả (Consequences)

- Notification chỉ đọc và ghi bảng của chính nó, và không còn phụ thuộc vòng.
- Mã OTP có hiệu lực ngay khi phát hành, không đợi gửi xong. Gửi lại mã thì mã cũ hết hiệu lực ngay, kể cả khi email mới chưa tới.
- Thư hủy chuyến có `failed_at` dừng tự gửi và được giữ để [đối soát, gửi bù](../07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). SMTP có thể nhận thư trước khi worker kịp đánh dấu hoàn tất. Phải kiểm tra lịch sử bàn giao trước khi gửi bù.

## Kiểm chứng (Compliance)

Kiểm tra vòng đời công việc trong hàng đợi. Đối chiếu riêng yêu cầu lưu công việc khi SMTP gián đoạn tại mục 8.6. Xem [`NotificationQueueIntegrationTest`](../../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java).

**Yêu cầu liên quan** · [ASR-07](../02-architecture-drivers.md#asr-07--tính-sẵn-sàng-và-chịu-lỗi), [ASR-08](../02-architecture-drivers.md#asr-08--xử-lý-bất-đồng-bộ-tin-cậy)

[Danh mục ADR](README.md) · [Kết quả kiểm chứng](../08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr)
