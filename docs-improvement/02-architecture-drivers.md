# 2. Các yếu tố chi phối kiến trúc (Architecture Drivers)

[Động lực](#21-động-lực-nghiệp-vụ) · [Đặc tính](#22-xác-định-đặc-tính-kiến-trúc) · [Ưu tiên](#23-ưu-tiên-và-đánh-giá-phase-1) · [Ràng buộc](#24-ràng-buộc-kiến-trúc) · [Yêu cầu](#25-yêu-cầu-có-ý-nghĩa-kiến-trúc) · [Truy vết](#26-truy-vết-yêu-cầu)

## 2.1. Động lực nghiệp vụ

Ba tình huống trong [yêu cầu nghiệp vụ](01-overview-and-requirements.md#13-yêu-cầu-nghiệp-vụ-business-requirements) ảnh hưởng trực tiếp đến cấu trúc hệ thống.

| Tình huống | Điều thiết kế phải bảo đảm |
|---|---|
| Hai nhóm cùng giữ những ghế cuối | Kiểm tra sức chứa, ghi vé và trừ ghế nhất quán. Khi mất phản hồi, người đặt có cách thử lại an toàn. |
| Lượng đặt vé tăng vào dịp lễ | Tách nhu cầu đọc nhiều chuyến khỏi tranh chấp ghi trên một chuyến. Đo cả độ trễ của những chuyến khác. |
| Đơn vị vận hành hủy chuyến khi email gián đoạn | Ghi nhận đầy đủ vé cần hoàn tiền, thông báo cần gửi và người thực hiện. Cho phép xử lý tiếp sau sự cố. |

Ở Phase 1, các lớp kỹ thuật dùng chung một tiến trình và một cơ sở dữ liệu. Giao dịch cục bộ giúp bảo vệ tồn ghế, nhưng ranh giới giữa các nghiệp vụ khó kiểm soát. Phase 2 cần duy trì tính đúng đắn khi thay đổi nghiệp vụ trong giới hạn chi phí của nhóm.

## 2.2. Xác định đặc tính kiến trúc

Một **đặc tính kiến trúc** mô tả phẩm chất cần có của hệ thống, chẳng hạn tính đúng đắn, hiệu năng hoặc khả năng khôi phục. Một **yêu cầu có ý nghĩa kiến trúc** (Architecturally Significant Requirement, ASR) đặt ra điều kiện cụ thể có ảnh hưởng đến thiết kế. Một ASR có thể liên quan đến nhiều đặc tính.

Ví dụ, khi hai nhóm cùng đặt những ghế cuối, tính đúng đắn đòi hỏi không bán vượt sức chứa (ASR-01). Nếu hàng trăm người cùng chọn chuyến đó, cần đo thêm thời gian chờ và mức ảnh hưởng đến các chuyến khác (ASR-03). Một lần kiểm thử có thể giữ đúng số ghế nhưng vẫn vượt ngưỡng thời gian chờ.

**Yêu cầu tường minh** đến từ các quy tắc đã nêu, chẳng hạn chỉ chủ vé hoặc người có quyền quản trị mới được hủy vé. **Yêu cầu ngầm định** có thể suy ra từ rủi ro nghiệp vụ, chẳng hạn một lần gửi lại sau khi mất kết nối có thể tạo hai vé. Nhóm cụ thể hóa rủi ro này thành BR-16 và ASR-01.

| [Nhu cầu nghiệp vụ](01-overview-and-requirements.md#13-yêu-cầu-nghiệp-vụ-business-requirements) | Rủi ro cần kiểm soát | Đặc tính cần đánh giá | Yêu cầu |
|---|---|---|---|
| BReq-01 · Tìm chuyến | Thông tin chậm hoặc quá cũ khiến hành khách chọn nhầm chuyến | Hiệu năng, độ mới dữ liệu | ASR-04 |
| BReq-02 · Quản lý vé | Vé vừa đặt chưa hiện trong lịch sử hoặc đặt sai hạn xác nhận | Tính nhất quán, hiệu năng | ASR-01, ASR-04 |
| BReq-03 · Giữ đủ ghế | Bán vượt sức chứa, tạo vé trùng hoặc mất vé sau sự cố | Tính đúng đắn, độ bền, khả năng khôi phục | ASR-01–02 |
| BReq-04 · Cao điểm | Tranh ghế trên một chuyến làm chậm những chuyến khác | Hiệu năng, khả năng mở rộng, tính sẵn sàng, khả năng triển khai | ASR-03–05, ASR-07, ASR-11 |
| BReq-05 · Điều phối xe | Trùng lịch hoặc đổi sang xe thiếu chỗ | Tính đúng đắn, khả năng thay đổi | ASR-01, ASR-09 |
| BReq-06 · Hủy và hoàn tiền | Bỏ sót vé cần hoàn tiền khi có lỗi giữa chừng | Tính nhất quán, khả năng khôi phục, độ tin cậy | ASR-01–02, ASR-08 |
| BReq-07 · Tài khoản và vé | Truy cập trái phép hoặc lộ dữ liệu cá nhân | An ninh, quyền riêng tư | ASR-06, ASR-10 |
| BReq-08 · Giải trình | Thiếu bằng chứng, tra cứu chậm hoặc lộ nhật ký | Khả năng kiểm toán, hiệu năng, an ninh | ASR-04, ASR-06, ASR-10 |
| BReq-09 · Thông báo | Mất thư khi dịch vụ gián đoạn hoặc gửi mã đã hết hạn | Độ tin cậy, khả năng chịu lỗi | ASR-07–08 |

## 2.3. Ưu tiên và đánh giá Phase 1

Phase 2 chọn **bảy đặc tính** để đánh giá kiến trúc. Data integrity và Security là điều kiện bắt buộc. Năm đặc tính còn lại giúp so sánh các phương án trong [ADR-001](adr/ADR-001-adopt-modular-monolith.md#các-phương-án). Một đặc tính có thể liên quan đến nhiều ASR.

| Đặc tính kiến trúc | Ưu tiên Phase 2 | Mục tiêu | Phase 1 (trên 5 sao) | Căn cứ và giới hạn |
|---|---|---|---|---|
| Data integrity | Rất cao | Giữ đủ ghế hoặc từ chối toàn bộ. Gửi lại theo BR-16 không tạo thêm vé (ASR-01). | 4/5 | Khóa dòng chuyến, trừ ghế và lưu vé trong cùng giao dịch. Chưa có khóa nhận diện yêu cầu gửi lại. |
| Responsiveness | Rất cao | P95 tra cứu ≤ 300 ms, giữ ghế chuyến thường ≤ 500 ms. Khi tranh ghế, P95 chuyến thường tăng tối đa 20% (ASR-03–04). | 3/5 | Với 20 người dùng ảo, P95 đọc chuyến là 6 ms và đặt vé rải đều là 25 ms. Chưa đo tải tập trung trong hai lượt này. |
| Scalability | Rất cao | Khi DB chưa bão hòa, tăng từ 1 lên 3 bản sao API cần tăng thông lượng đạt mục tiêu ít nhất 2,1 lần (ASR-05). | 1/5 | Mở rộng cả backend. Các bản sao vẫn dùng chung DB và chờ khóa trên cùng chuyến. Chưa đo mức tăng thông lượng. |
| Modularity | Rất cao | Kiểm soát phụ thuộc giữa các miền để thay đổi nghiệp vụ trong phạm vi hẹp (ASR-09). | 1/5 | Phân lớp theo kỹ thuật. Ranh giới giữa các miền chủ yếu dựa vào quy ước. |
| Security | Cao | Bảo vệ vé theo chủ tài khoản, bắt buộc 2FA khi quản trị và cho phép thu hồi phiên (ASR-06). | 3/5 | Có JWT, phân quyền theo vai trò và kiểm tra chủ vé. Chưa bắt buộc 2FA cho quản trị. |
| Fault tolerance | Cao | Khi một tiến trình hoặc dịch vụ email gặp lỗi, duy trì các chức năng còn đủ dữ liệu để hoạt động an toàn (ASR-07–08). | 1/5 | Compose có một backend và một PostgreSQL. Có tự khởi động lại nhưng chưa có bản dự phòng tiếp quản. |
| Simplicity | Cao | Dễ chạy trên một máy và phát hành với nguồn lực của nhóm (AC-03, ASR-11). | 5/5 | Một ứng dụng backend, một đơn vị triển khai và một cơ sở dữ liệu. |

**Cách đọc điểm.** Năm điểm về kiểu kiến trúc phân lớp lấy từ hình 10-6 của *Fundamentals of Software Architecture*, ấn bản 2. Điểm Data integrity và Security là đánh giá định tính riêng cho BusBooking. Các điểm chỉ biểu thị mức hỗ trợ, không thay thế số đo nghiệm thu. Xem [tiêu chí của FoSA](adr/ADR-001-adopt-modular-monolith.md#tiêu-chí-so-sánh-của-fosa).

**Các yêu cầu liên quan.** Availability vẫn có mục tiêu riêng ở ASR-07. Reliability cần được kiểm chứng qua ASR-01–02 và ASR-08. AC-05 không bắt buộc tự động co giãn tài nguyên (Elasticity).

**Căn cứ Phase 1.** Xem [luồng đặt vé](../docs-upstream/03-system-architecture.md#35-luồng-xử-lý-nghiệp-vụ-điển-hình), [phân quyền](../docs-upstream/01-overview-and-requirements.md#141-tài-khoản-xác-thực-và-phân-quyền) và [cấu hình thực thi tại `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/blob/fd6b5f3026412d2359d70bfad681fc0773c8bcae/compose.yaml). [Kết quả kiểm tải Phase 1](../load-tests/phase1-baseline/README.md) đến từ hai lượt chạy riêng, mỗi lượt 60 giây trên Kaggle. Chưa xác định được commit tạo JAR kiểm thử. Phase 1 đặt vé trực tiếp, còn Phase 2 tách giữ chỗ và xác nhận, nên không thể dùng hai số P95 trên để kết luận mức cải thiện giữa hai phiên bản.

**Ưu tiên khi có xung đột.** Khi không xác minh được số ghế, hệ thống phải tạm dừng nhận đặt vé thay vì báo thành công (ASR-01, ASR-07). Khi dịch vụ email gián đoạn, hệ thống vẫn phải lưu được quyết định hủy chuyến và công việc gửi thông báo (ASR-08). Hai tình huống này đòi hỏi cách xử lý lỗi khác nhau.

## 2.4. Ràng buộc kiến trúc

**Overall cost** giới hạn mức đầu tư xây dựng và vận hành. AC-01 và AC-03 cụ thể hóa giới hạn này qua công nghệ và cấu hình triển khai. Các ràng buộc dưới đây áp dụng cho cả ba phương án trong [ADR-001](adr/ADR-001-adopt-modular-monolith.md).

| ID | Nhóm | Ràng buộc |
| --- | --- | --- |
| AC-01 | Công nghệ | Java 21, Spring Boot, Maven; PostgreSQL là nguồn dữ liệu chuẩn; REST/JSON theo OpenAPI; đóng gói Docker; phần mềm mã nguồn mở hoặc miễn phí. Redis, Prometheus, Grafana là tùy chọn. |
| AC-02 | Nghiệp vụ | Bán theo số lượng ghế, không chọn vị trí. Vai trò USER và ADMIN, ADMIN được cấp ngoài hệ thống; nhà xe không có tài khoản. Xác nhận vé là cam kết mua. Không thanh toán trực tuyến, hoàn tiền ngoài hệ thống. VND, múi giờ `Asia/Ho_Chi_Minh`. |
| AC-03 | Hạ tầng | Demo chạy trên một máy (mục tiêu 1 vCPU, 2 GB RAM, 10 GB đĩa); free tier chạy đúng chức năng. Benchmark dùng cấu hình cố định có ghi giới hạn tài nguyên. |
| AC-04 | Dữ liệu | Một nguồn có thẩm quyền quyết định ghế và booking trong giao dịch; cache chỉ phục vụ hiển thị. Schema có phiên bản. Tiền dùng kiểu số chính xác. Chỉ dùng dữ liệu cá nhân giả lập hoặc đã ẩn danh khi kiểm thử. |
| AC-05 | Phạm vi | Không yêu cầu triển khai độc lập từng vùng nghiệp vụ, đa vùng, autoscaling, đồng bộ tồn ghế với quầy vé hay FIFO tuyệt đối khi tranh ghế. |

## 2.5. Yêu cầu có ý nghĩa kiến trúc

Phase 2 có **7 ASR chính**, **4 ASR thứ cấp** và **5 ràng buộc kiến trúc**. Các ngưỡng là mục tiêu thiết kế và nghiệm thu. Tải và quy mô dữ liệu là giả định kiểm thử. Xem [kịch bản nghiệm thu](../load-tests/ACCEPTANCE.md) và [kết quả đã đo](08-verification-and-validation.md#đo-tranh-ghế-trên-local-ngày-13122026).

P95 và P99 là các mốc thời gian mà lần lượt 95% và 99% số lượt đo không vượt quá. Với yêu cầu có thử lại, cần phân biệt thời gian phản hồi lần đầu với tổng thời gian tới kết quả cuối cùng. Ghi riêng số lượt hết ghế, số lượt bị từ chối vì quá tải và số lỗi kỹ thuật.

### Yêu cầu chính

#### ASR-01 · Tính đúng đắn của giao dịch

Khi USER, ADMIN và tác vụ nền đồng thời thao tác trên cùng chuyến, mọi bất biến về ghế, booking và lịch xe phải được giữ, kể cả khi có retry hoặc lỗi giữa giao dịch. Mục tiêu là **0 vi phạm**.

- Ghế còn lại bằng sức chứa trừ ghế đang giữ và đã xác nhận, luôn trong khoảng 0 đến sức chứa. Mỗi lượt giữ được đủ số ghế hoặc bị từ chối toàn bộ.
- Mỗi tài khoản giữ và xác nhận tối đa 10 ghế trên một chuyến. Chỉ nhận lượt giữ cho chuyến đang mở bán và chưa khởi hành.
- Vòng đời booking:
  - `HELD` chỉ sang `CONFIRMED`, `CANCELLED` hoặc `EXPIRED`;
  - `CONFIRMED` sang `CANCELLED` theo chính sách hủy, hoặc sang `REFUND_PENDING` khi chuyến bị hủy, rồi `REFUNDED`.
- USER chỉ được tự hủy vé khi còn hơn 30 phút trước giờ khởi hành. Giá và chính sách hủy phải được chốt lúc giữ ghế.
- Hạn giữ 10 phút. Từ đúng mốc hết hạn thì từ chối xác nhận, kể cả khi tác vụ nền chưa chạy. Ghế được trả đúng một lần, trong ≤ 1 phút.
- Cùng `Idempotency-Key` và cùng nội dung, trong 24 giờ và theo từng tài khoản, chỉ tạo tối đa một booking. Cùng key nhưng khác nội dung thì bị từ chối.
- Hủy chuyến, cập nhật booking liên quan và cập nhật ghế cùng thành công hoặc cùng hoàn tác. Đổi xe không làm sức chứa thấp hơn số ghế đã bán. Một xe không chạy hai chuyến chồng giờ.

#### ASR-02 · Độ bền và khôi phục dữ liệu

Giao dịch phải ghi bền trước khi báo thành công. Sau sự cố, hệ thống phải về trạng thái nhất quán.

- Mất một API instance hoặc PostgreSQL khởi động lại: RPO = 0 cho booking đã ghi bền, không có thay đổi dở dang.
- Mất toàn bộ máy chủ DB: RPO ≤ 1 phút cho booking. Có thể tạm dừng bán cho tới khi đối soát xong.
- Dữ liệu ít quan trọng hơn: RPO ≤ 5 phút. Khôi phục sau thảm họa: RTO ≤ 1 giờ.

#### ASR-03 · Xử lý chuyến nóng

Khi hàng trăm người tranh số ghế hữu hạn, hệ thống phải xử lý đúng, bán hết ghế và hạn chế ảnh hưởng tới chuyến thường.

- 0 vi phạm ASR-01. Bán hết ghế trong ≤ 10 giây nếu có đủ yêu cầu hợp lệ.
- P99 giữ ghế ≤ 2 giây. Mọi yêu cầu, kể cả bị từ chối, kết thúc trong ngân sách chờ của client.
- P95 của chuyến thường tăng ≤ 20% và vẫn đạt SLO của ASR-04.
- Từ chối vì quá tải: ≤ 5% ở tải mùa lễ, ≤ 0,1% ở tải ngày thường. Lỗi kỹ thuật ≤ 0,1%. Lý do từ chối phải rõ ràng.

#### ASR-04 · Hiệu năng và độ mới dữ liệu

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

#### ASR-05 · Khả năng mở rộng

Tăng năng lực bằng cách thêm tài nguyên, không đổi logic nghiệp vụ.

- Từ 1 lên 3 API instance, khi DB chưa bão hòa: thông lượng đạt SLO tăng ≥ 2,1 lần, tức hiệu suất ≥ 70%.
- Tải gấp 10 lần nhu cầu ngày thường dự kiến (20–50 lượt đọc/s, 1 lượt giữ ghế/s) vẫn đạt SLO mùa lễ.
- Yêu cầu không phụ thuộc trạng thái riêng của một instance. Thêm instance không làm kết quả chuyến nóng xấu đi.

#### ASR-06 · An ninh và kiểm soát truy cập

Mọi instance áp dụng nhất quán xác thực, phân quyền, thu hồi và giới hạn tần suất.

- 0 truy cập trái phép. USER chỉ thao tác trên booking của mình.
- ADMIN phải qua 2FA khi quản trị và xác thực lại cho thao tác nhạy cảm. Chỉ thay thiết bị hoặc khôi phục 2FA qua quy trình được cấp quyền.
- Access token ≤ 15 phút; refresh token xoay vòng, phiên thu hồi được. Mục tiêu giới hạn mỗi USER ở 5 phiên và mỗi ADMIN ở 2 phiên. Thu hồi có hiệu lực trong vài giây (USER chấp nhận tối đa 1 phút).
- Phải xác minh email trước khi đăng nhập. OTP dùng một lần, hiệu lực 10 phút, tối đa 5 lần sai, gửi lại cách ít nhất 60 giây. Giới hạn theo IP và theo tài khoản áp dụng xuyên instance.
- Mật khẩu, giá trị đối chiếu OTP và refresh token lưu dạng băm. Nội dung OTP chờ gửi được mã hóa.
- Chi phí kiểm tra xác thực mỗi request: P95 trong khoảng 30–50 ms. Đánh giá theo OWASP ASVS Level 2 trong phạm vi dự án.

#### ASR-07 · Tính sẵn sàng và chịu lỗi

Khi một thành phần hỏng hoặc quá tải, phần còn đủ dữ liệu phải tiếp tục phục vụ an toàn.

- Mục tiêu production:
  - tìm chuyến và đặt vé: mỗi chức năng ≥ 99,9%, mùa lễ ≥ 99,95%;
  - chức năng ADMIN: ≥ 99,5%.
- Một API instance hỏng: phát hiện ≤ 30 giây, loại khỏi luồng phục vụ ≤ 1 phút.
- SMTP, giám sát hoặc cache lỗi: nghiệp vụ chính vẫn đúng. Lỗi SMTP không hoàn tác giao dịch đã thành công.
- Nguồn dữ liệu chuẩn lỗi: dừng ghi bị ảnh hưởng, từ chối đặt vé khi không xác minh được ghế.
- Quá tải: giới hạn thời gian chờ, phản hồi rõ ràng kèm hướng dẫn thử lại.
- Tác vụ hết hạn ngừng chạy: vẫn từ chối xác nhận quá hạn. Phát hiện và cảnh báo ≤ 5 phút; xử lý phần tồn đọng ≤ 5 phút sau khi chạy lại.

### Yêu cầu thứ cấp

#### ASR-08 · Xử lý bất đồng bộ tin cậy

- Công việc gửi OTP và thông báo hủy chuyến được ghi bền, tiếp tục sau khi ứng dụng khởi động lại hoặc SMTP phục hồi.
- OTP: P95 từ lúc yêu cầu đến lúc bàn giao cho dịch vụ mail ≤ 1 phút. Dừng gửi khi OTP hết hiệu lực.
- Thông báo hủy chuyến: bàn giao ít nhất một lần cho mỗi người nhận, không bỏ sót. Trùng ≤ 1%, mỗi người nhận tối đa 2 email cho một sự kiện.
- Công việc gửi được giữ ít nhất 7 ngày khi SMTP gián đoạn. Công việc thất bại hẳn phải được phát hiện, cảnh báo và xử lý thủ công được.

#### ASR-09 · Khả năng thay đổi và tích hợp

- Đổi thời gian giữ ghế bằng cấu hình. Đổi giới hạn ghế chỉ chạm vào phạm vi nghiệp vụ liên quan.
- Khi chính sách hủy thay đổi, các vé cũ phải tiếp tục áp dụng chính sách tại thời điểm giữ ghế.
- Thay nhà cung cấp email mà không sửa controller hay logic đặt vé. Thêm SMS chỉ chạm phần thông báo.
- Thay đổi nhỏ một nghiệp vụ hoàn tất trong ≤ 1 ngày (sửa, kiểm thử, review, deploy). Giữ tương thích API cho tới khi có kế hoạch chuyển đổi.

#### ASR-10 · Vòng đời dữ liệu và quyền riêng tư

- Benchmark với 5 triệu booking. Thiết kế hướng tới 15 triệu booking trong 3 năm mà vẫn giữ SLO cho dữ liệu đang hoạt động.
- Lịch sử cá nhân truy cập trực tuyến ít nhất 12 tháng. Thời hạn lưu booking (đề xuất 5 năm) chưa xác nhận.
- Bảo vệ sự kiện trong [`audit.audit_log`](adr/ADR-006-isolate-audit-schema.md) tối thiểu 90 ngày tính theo `occurred_at`. Tác vụ tự dọn theo lô khi backend đang chạy. Ứng dụng không có quyền xóa trực tiếp trên bảng khi tách role.
- Thu thập dữ liệu cá nhân tối thiểu; không ghi dữ liệu cá nhân thô vào log hay công cụ giám sát. Bản sao lưu được mã hóa và giới hạn quyền truy cập.
- Yêu cầu xóa tài khoản được xử lý theo chính sách lưu trữ, khiếu nại và đối soát.

#### ASR-11 · Khả năng triển khai

- Khởi chạy cục bộ bằng một lệnh. CI hoàn thành trong ≤ 15 phút.
- Phát hành thông thường không gây downtime nghiệp vụ chính. Phát hiện triển khai thất bại trong ≤ 5 phút.
- Rollback ≤ 5 phút. Schema tương thích với bản ứng dụng ngay trước đó. Migration thất bại không mất dữ liệu.
- Không triển khai theo kế hoạch trong mùa lễ. Thay đổi DB lớn có thể dùng cửa sổ downtime ngắn ngoài cao điểm.

## 2.6. Truy vết yêu cầu

Dùng mã ASR để đi từ nhu cầu ở mục 2.2 đến quyết định thiết kế và [kết quả kiểm chứng từng yêu cầu](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr). Một ADR có thể góp phần đáp ứng nhiều yêu cầu. Với các mục tiêu vận hành, bằng chứng cần đến từ phép đo hoặc diễn tập.

| Yêu cầu | Đặc tính liên quan | Quyết định hoặc cơ chế cần đánh giá |
|---|---|---|
| ASR-01 | Data integrity | [ADR-004](adr/ADR-004-store-trip-seat-capacity.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) · Sức chứa, vòng đời vé và chống trùng |
| ASR-02 | Data integrity, Fault tolerance | [ADR-010](adr/ADR-010-use-module-owned-migrations.md) · Giao dịch trên PostgreSQL và diễn tập khôi phục |
| ASR-03 | Responsiveness, Scalability | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) · Giới hạn giữ ghế và cô lập tải |
| ASR-04 | Responsiveness | [ADR-002](adr/ADR-002-compose-trip-read-models.md), [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md) · Truy vấn, độ mới danh mục và thời gian giữ kết nối |
| ASR-05 | Scalability | [ADR-001](adr/ADR-001-adopt-modular-monolith.md) · Đo thông lượng khi tăng số bản sao |
| ASR-06 | Security | [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-011](adr/ADR-011-secure-browser-sessions.md) · Phân quyền, đăng nhập và phiên |
| ASR-07 | Fault tolerance | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) · Tách lỗi gửi thư và kiểm tra khả năng phục vụ |
| ASR-08 | Fault tolerance | [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) · Ghi bền công việc và xử lý lỗi gửi |
| ASR-09 | Modularity, Simplicity | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md), [ADR-004](adr/ADR-004-store-trip-seat-capacity.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) · Giới hạn phạm vi thay đổi |
| ASR-10 | Security, Data integrity | [ADR-006](adr/ADR-006-isolate-audit-schema.md), [ADR-010](adr/ADR-010-use-module-owned-migrations.md) · Sở hữu và lưu giữ dữ liệu |
| ASR-11 | Simplicity, Fault tolerance | [ADR-010](adr/ADR-010-use-module-owned-migrations.md) · Migration, [phát hành và xử lý lỗi](07-deployment-and-operations.md) |

**Đọc tiếp** · [Mục lục](README.md) · [Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture) · [ADR-001 · Lựa chọn kiểu kiến trúc](adr/ADR-001-adopt-modular-monolith.md)
