# ADR-004 — Tồn ghế và vòng đời vé

**Trạng thái** · Đã thông qua (Accepted) · **ASR liên quan** · [ASR-01](../02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch), [ASR-07](../02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)

Chốt sức chứa theo chuyến. Reservation quản lý tồn ghế, vòng đời vé và hoàn tiền.

## Bối cảnh (Context)

Phase 1 chỉ có vé `CONFIRMED` và `CANCELLED`. Sức chứa đọc qua bảng `vehicles` thuộc Catalogue nên thay đổi cấu hình xe có thể ảnh hưởng ngầm tới chuyến đã lập. Phase 2 cần giữ ghế có thời hạn, chống tạo vé trùng khi gửi lại và theo dõi hoàn tiền khi hủy chuyến.

## Quyết định (Decision)

### Sở hữu tồn ghế

- Reservation sở hữu sức chứa, tồn ghế và vé. `trips.seat_capacity` có `NOT NULL` và ràng buộc `CHECK (seat_capacity > 0 AND available_seats <= seat_capacity)`.
- Reservation chốt sức chứa khi tạo chuyến hoặc đổi xe từ `AssignedVehicle` do Workflows truyền vào sau khi khóa dòng xe. Chỉ đổi xe khi sức chứa mới đủ cho ghế đang giữ và đã xác nhận. Tính lại số ghế trống khi đổi xe.
- Ghế trống bằng sức chứa trừ tổng ghế `HELD` và `CONFIRMED`. Mỗi lần trả ghế phải cập nhật vé và tồn ghế trong cùng giao dịch.

### Vòng đời vé

Reservation ghi vé, thay đổi tồn ghế và liên kết khóa idempotency trong cùng giao dịch. [V3](../../src/main/resources/db/migration/V3__reservation.sql) bảo vệ sức chứa, tổng tiền, hạn giữ và thời điểm hoàn tiền.

| Thao tác | Trạng thái và tác động |
|---|---|
| Tạo vé | Reservation trừ ghế khi chuyến còn đủ điều kiện. Vé vào `HELD`, mặc định giữ 10 phút (`booking.hold-minutes`). Tổng số ghế `HELD` và `CONFIRMED` của một tài khoản trên một chuyến mặc định tối đa 10 (`booking.max-seats-per-user-per-trip`). |
| Gửi lại yêu cầu | Nếu có `Idempotency-Key`, lưu khóa theo tài khoản trong 24 giờ. Cùng nội dung trả về trạng thái hiện tại của vé cũ. Khác nội dung trả `409`. |
| Xác nhận | Chủ vé hoặc `ADMIN` đã xác thực 2FA xác nhận trước hạn và trước giờ khởi hành. Vé thành `CONFIRMED`, không trừ ghế lần nữa. |
| Hết hạn hoặc hủy vé | `expireHolds` chuyển vé quá hạn sang `EXPIRED`. Hủy vé hợp lệ chuyển sang `CANCELLED`. `USER` chỉ được hủy khi thời gian còn lại lớn hơn `cancellation_notice_minutes` của vé. Giá trị được chốt khi giữ theo `booking.cancellation-notice-minutes`, mặc định 30 phút. `ADMIN` có thể hủy đến trước khi chuyến khởi hành. Mỗi vé chỉ trả ghế một lần. Khi rời `HELD`, hệ thống xóa `hold_expires_at`. |
| Hủy chuyến (FR-23) | Vé `HELD` chuyển sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING`. Workflows xếp [email hủy chuyến](ADR-005-use-transactional-email-outbox.md) vào hàng đợi. |
| Ghi nhận hoàn tiền (FR-24) | Sau khi hoàn tiền bên ngoài, `ADMIN` chuyển vé sang `REFUNDED`. Thời điểm hoàn tiền phải sau thời điểm đặt. |

[ADR-012](ADR-012-control-booking-concurrency-and-admission.md) quy định cách khóa dữ liệu, tiếp nhận yêu cầu đồng thời và xử lý tác vụ hết hạn để bảo toàn các quy tắc trên.

## Hệ quả (Consequences)

- Reservation dùng sức chứa đã chốt, không cần đọc Catalogue khi giữ và trả ghế. Sửa sức chứa xe trong Catalogue không tự đổi tồn ghế của chuyến. Catalogue vẫn cấm sửa sức chứa khi xe còn chuyến đang vận hành.
- Thay đổi chính sách hủy hoặc hạn giữ có phạm vi rõ ràng trong Reservation. Vé giữ điều kiện hủy đã chốt và thời điểm hết hạn đã lưu.
- Mọi chỗ INSERT trực tiếp vào `trips` (dữ liệu demo, test, fixture load test) phải có `seat_capacity`.
- Cần quản lý công việc thu hồi vé quá hạn. Hủy chuyến cần phối hợp với Workflows và Notification theo [ADR-003](ADR-003-enforce-catalogue-usage-rules.md) và [ADR-005](ADR-005-use-transactional-email-outbox.md).

## Kiểm chứng (Compliance)

Đối chiếu sức chứa khi đổi xe bằng [AdminTripServiceTest](../../src/test/java/com/example/busbooking/business/AdminTripServiceTest.java). Kiểm tra chuyển trạng thái, gửi lại yêu cầu, hết hạn, chính sách hủy và đối soát ghế bằng [TripBookingIntegrationTest](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) và [kiểm thử đặt vé và quản lý chuyến](../../src/test/README.md#đặt-vé-và-quản-lý-chuyến).

**Đọc tiếp**

- [Danh mục ADR](README.md)
- [Chương 08 · Kết quả kiểm chứng](../08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)
