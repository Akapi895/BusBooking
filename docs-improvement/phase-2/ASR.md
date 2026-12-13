# BusBooking V1 · Architecturally Significant Requirements

ASR là yêu cầu ảnh hưởng trực tiếp tới quyết định kiến trúc. BusBooking có **7 ASR chính**, **4 ASR thứ cấp** và **5 ràng buộc kiến trúc**. Các ngưỡng dưới đây là mục tiêu thiết kế và nghiệm thu; tải và quy mô dữ liệu là giả định benchmark.

## Ràng buộc kiến trúc

| ID | Nhóm | Ràng buộc |
| --- | --- | --- |
| AC-01 | Công nghệ | Java 21, Spring Boot, Maven; PostgreSQL là nguồn dữ liệu chuẩn; REST/JSON theo OpenAPI; đóng gói Docker; phần mềm mã nguồn mở hoặc miễn phí. Redis, Prometheus, Grafana là tùy chọn. |
| AC-02 | Nghiệp vụ | Bán theo số lượng ghế, không chọn vị trí. Vai trò USER và ADMIN, ADMIN được cấp ngoài hệ thống; nhà xe không có tài khoản. Xác nhận vé là cam kết mua. Không thanh toán trực tuyến, hoàn tiền ngoài hệ thống. VND, múi giờ `Asia/Ho_Chi_Minh`. |
| AC-03 | Hạ tầng | Demo chạy trên một máy (mục tiêu 1 vCPU, 2 GB RAM, 10 GB đĩa); free tier chạy đúng chức năng. Benchmark dùng cấu hình cố định có ghi giới hạn tài nguyên. |
| AC-04 | Dữ liệu | Một nguồn có thẩm quyền quyết định ghế và booking trong giao dịch; cache chỉ phục vụ hiển thị. Schema có phiên bản. Tiền dùng kiểu số chính xác. Chỉ dùng dữ liệu cá nhân giả lập hoặc đã ẩn danh khi kiểm thử. |
| AC-05 | Phạm vi | Không yêu cầu triển khai độc lập từng vùng nghiệp vụ, đa vùng, autoscaling, đồng bộ tồn ghế với quầy vé hay FIFO tuyệt đối khi tranh ghế. |

## ASR chính

### ASR-01 · Tính đúng đắn của giao dịch

Khi USER, ADMIN và tác vụ nền đồng thời thao tác trên cùng chuyến, mọi bất biến về ghế, booking và lịch xe phải được giữ, kể cả khi có retry hoặc lỗi giữa giao dịch. Mục tiêu là **0 vi phạm**.

- Ghế còn lại bằng sức chứa trừ ghế đang giữ và đã xác nhận, luôn trong khoảng 0 đến sức chứa. Mỗi lượt giữ được đủ số ghế hoặc bị từ chối toàn bộ.
- Mỗi tài khoản giữ và xác nhận tối đa 10 ghế trên một chuyến. Chỉ nhận lượt giữ cho chuyến đang mở bán và chưa khởi hành.
- Vòng đời booking:
  - `HELD` chỉ sang `CONFIRMED`, `CANCELLED` hoặc `EXPIRED`;
  - `CONFIRMED` sang `CANCELLED` theo chính sách hủy, hoặc sang `REFUND_PENDING` khi chuyến bị hủy, rồi `REFUNDED`.
- USER tự hủy chậm nhất 30 phút trước giờ khởi hành. Giá và chính sách được chốt lúc giữ ghế.
- Hạn giữ 10 phút. Từ đúng mốc hết hạn thì từ chối xác nhận, kể cả khi tác vụ nền chưa chạy. Ghế được trả đúng một lần, trong ≤ 1 phút.
- Cùng `Idempotency-Key` và cùng nội dung, trong 24 giờ và theo từng tài khoản, chỉ tạo tối đa một booking. Cùng key nhưng khác nội dung thì bị từ chối.
- Hủy chuyến, cập nhật booking liên quan và cập nhật ghế cùng thành công hoặc cùng hoàn tác. Đổi xe không làm sức chứa thấp hơn số ghế đã bán. Một xe không chạy hai chuyến chồng giờ.

### ASR-02 · Độ bền và khôi phục dữ liệu

Giao dịch phải ghi bền trước khi báo thành công. Sau sự cố, hệ thống phải về trạng thái nhất quán.

- Mất một API instance hoặc PostgreSQL khởi động lại: RPO = 0 cho booking đã ghi bền, không có thay đổi dở dang.
- Mất toàn bộ máy chủ DB: RPO ≤ 1 phút cho booking. Có thể tạm dừng bán cho tới khi đối soát xong.
- Dữ liệu ít quan trọng hơn: RPO ≤ 5 phút. Khôi phục sau thảm họa: RTO ≤ 1 giờ.

### ASR-03 · Xử lý chuyến nóng

Khi hàng trăm người tranh số ghế hữu hạn, hệ thống phải xử lý đúng, bán hết ghế và hạn chế ảnh hưởng tới chuyến thường.

- 0 vi phạm ASR-01. Bán hết ghế trong ≤ 10 giây nếu có đủ yêu cầu hợp lệ.
- P99 giữ ghế ≤ 2 giây. Mọi yêu cầu, kể cả bị từ chối, kết thúc trong ngân sách chờ của client.
- P95 của chuyến thường tăng ≤ 20% và vẫn đạt SLO của ASR-04.
- Từ chối vì quá tải: ≤ 5% ở tải mùa lễ, ≤ 0,1% ở tải ngày thường. Lỗi kỹ thuật ≤ 0,1%. Lý do từ chối phải rõ ràng.

### ASR-04 · Hiệu năng và độ mới dữ liệu

| Thao tác | P95 | P99 |
| --- | ---: | ---: |
| Tìm chuyến, xem chi tiết chuyến, xem địa điểm | ≤ 300 ms | ≤ 800 ms |
| Giữ ghế chuyến thường, xác nhận, hủy, đăng nhập | ≤ 500 ms | ≤ 1 giây |
| Giữ ghế chuyến nóng | theo ASR-03 | ≤ 2 giây |

- Năng lực ngày thường: ≥ 200 lượt đọc/s và ≥ 10 lượt giữ ghế/s. Mùa lễ: ≥ 500 lượt đọc/s và ≥ 10 lượt giữ ghế thành công/s. Đỉnh mở bán gấp 3–5 lần tải mùa lễ, có phản hồi quá tải được kiểm soát.
- Độ mới hiển thị:
  - số ghế: tối đa 30 giây ở tải thường, 60 giây ở tải cao;
  - giá và thống kê ADMIN: 60 giây;
  - trạng thái chuyến đã hủy: 30 giây.
- Lịch sử cá nhân đọc được ngay booking vừa đặt. Giữ và xác nhận ghế luôn dựa trên dữ liệu chuẩn.

### ASR-05 · Khả năng mở rộng

Tăng năng lực bằng cách thêm tài nguyên, không đổi logic nghiệp vụ.

- Từ 1 lên 3 API instance, khi DB chưa bão hòa: thông lượng đạt SLO tăng ≥ 2,1 lần, tức hiệu suất ≥ 70%.
- Tải gấp 10 lần nhu cầu ngày thường dự kiến (20–50 lượt đọc/s, 1 lượt giữ ghế/s) vẫn đạt SLO mùa lễ.
- Yêu cầu không phụ thuộc trạng thái riêng của một instance. Thêm instance không làm kết quả chuyến nóng xấu đi.

### ASR-06 · An ninh và kiểm soát truy cập

Mọi instance áp dụng nhất quán xác thực, phân quyền, thu hồi và giới hạn tần suất.

- 0 truy cập trái phép. USER chỉ thao tác trên booking của mình.
- ADMIN phải qua 2FA khi quản trị và xác thực lại cho thao tác nhạy cảm. Chỉ thay thiết bị hoặc khôi phục 2FA qua quy trình được cấp quyền.
- Access token ≤ 15 phút; refresh token xoay vòng, phiên thu hồi được. USER tối đa 5 phiên, ADMIN tối đa 2 phiên. Thu hồi có hiệu lực trong vài giây (USER chấp nhận tối đa 1 phút).
- Phải xác minh email trước khi đăng nhập. OTP dùng một lần, hiệu lực 10 phút, tối đa 5 lần sai, gửi lại cách ít nhất 60 giây. Giới hạn theo IP và theo tài khoản áp dụng xuyên instance.
- Mật khẩu, giá trị đối chiếu OTP và refresh token lưu dạng băm. Nội dung OTP chờ gửi được mã hóa.
- Chi phí kiểm tra xác thực mỗi request: P95 trong khoảng 30–50 ms. Đánh giá theo OWASP ASVS Level 2 trong phạm vi dự án.

### ASR-07 · Tính sẵn sàng và chịu lỗi

Khi một thành phần hỏng hoặc quá tải, phần còn đủ dữ liệu phải tiếp tục phục vụ an toàn.

- Mục tiêu production:
  - tìm chuyến và đặt vé: mỗi chức năng ≥ 99,9%, mùa lễ ≥ 99,95%;
  - chức năng ADMIN: ≥ 99,5%.
- Một API instance hỏng: phát hiện ≤ 30 giây, loại khỏi luồng phục vụ ≤ 1 phút.
- SMTP, giám sát hoặc cache lỗi: nghiệp vụ chính vẫn đúng. Lỗi SMTP không hoàn tác giao dịch đã thành công.
- Nguồn dữ liệu chuẩn lỗi: dừng ghi bị ảnh hưởng, từ chối đặt vé khi không xác minh được ghế.
- Quá tải: giới hạn thời gian chờ, phản hồi rõ ràng kèm hướng dẫn thử lại.
- Tác vụ hết hạn ngừng chạy: vẫn từ chối xác nhận quá hạn. Phát hiện và cảnh báo ≤ 5 phút; xử lý phần tồn đọng ≤ 5 phút sau khi chạy lại.

## ASR thứ cấp

### ASR-08 · Xử lý bất đồng bộ tin cậy

- Công việc gửi OTP và thông báo hủy chuyến được ghi bền, tiếp tục sau khi ứng dụng khởi động lại hoặc SMTP phục hồi.
- OTP: P95 từ lúc yêu cầu đến lúc bàn giao cho dịch vụ mail ≤ 1 phút. Dừng gửi khi OTP hết hiệu lực.
- Thông báo hủy chuyến: bàn giao ít nhất một lần cho mỗi người nhận, không bỏ sót. Trùng ≤ 1%, mỗi người nhận tối đa 2 email cho một sự kiện.
- Công việc gửi được giữ ít nhất 7 ngày khi SMTP gián đoạn. Công việc thất bại hẳn phải được phát hiện, cảnh báo và xử lý thủ công được.

### ASR-09 · Khả năng thay đổi và tích hợp

- Đổi thời gian giữ ghế bằng cấu hình. Đổi giới hạn ghế chỉ chạm vào phạm vi nghiệp vụ liên quan.
- Đổi chính sách hủy không ảnh hưởng booking cũ, vì booking cũ giữ chính sách đã chốt lúc giữ ghế.
- Thay nhà cung cấp email mà không sửa controller hay logic đặt vé. Thêm SMS chỉ chạm phần thông báo.
- Thay đổi nhỏ một nghiệp vụ hoàn tất trong ≤ 1 ngày (sửa, kiểm thử, review, deploy). Giữ tương thích API cho tới khi có kế hoạch chuyển đổi.

### ASR-10 · Vòng đời dữ liệu và quyền riêng tư

- Benchmark với 5 triệu booking. Thiết kế hướng tới 15 triệu booking trong 3 năm mà vẫn giữ SLO cho dữ liệu đang hoạt động.
- Lịch sử cá nhân truy cập trực tuyến ít nhất 12 tháng. Thời hạn lưu booking (đề xuất 5 năm) chưa xác nhận.
- Bảo vệ sự kiện trong [`audit.audit_log`](adr/ADR-006-audit-schema.md) tối thiểu 90 ngày tính theo `occurred_at`. Tác vụ tự dọn theo lô khi backend đang chạy. Ứng dụng không có quyền xóa trực tiếp trên bảng khi tách role.
- Thu thập dữ liệu cá nhân tối thiểu; không ghi dữ liệu cá nhân thô vào log hay công cụ giám sát. Bản sao lưu được mã hóa và giới hạn quyền truy cập.
- Yêu cầu xóa tài khoản được xử lý theo chính sách lưu trữ, khiếu nại và đối soát.

### ASR-11 · Khả năng triển khai

- Khởi chạy cục bộ bằng một lệnh. CI hoàn thành trong ≤ 15 phút.
- Phát hành thông thường không gây downtime nghiệp vụ chính. Phát hiện triển khai thất bại trong ≤ 5 phút.
- Rollback ≤ 5 phút. Schema tương thích với bản ứng dụng ngay trước đó. Migration thất bại không mất dữ liệu.
- Không triển khai theo kế hoạch trong mùa lễ. Thay đổi DB lớn có thể dùng cửa sổ downtime ngắn ngoài cao điểm.
