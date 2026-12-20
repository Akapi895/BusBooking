# 2. Các yếu tố chi phối kiến trúc (Architecture Drivers)

- [2.1. Động lực nghiệp vụ](#21-động-lực-nghiệp-vụ-business-drivers)
- [2.2. Đặc tính kiến trúc](#22-đặc-tính-kiến-trúc-architecture-characteristics)
- [2.3. Đánh giá kiến trúc Phase 1 (Phase 1 Architecture Assessment)](#23-đánh-giá-kiến-trúc-phase-1-phase-1-architecture-assessment)
- [2.4. Ràng buộc kiến trúc](#24-ràng-buộc-kiến-trúc-architecture-constraints)
- [2.5. Yêu cầu có ý nghĩa kiến trúc](#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements)
- [2.6. Đánh đổi kiến trúc (Architecture Trade-offs)](#26-đánh-đổi-kiến-trúc-architecture-trade-offs)
- [2.7. Truy vết yêu cầu](#27-truy-vết-yêu-cầu-requirements-traceability)

Khi hai người cùng đặt những ghế cuối, hệ thống phải quyết định ai được giữ chỗ. Khi hàng trăm người cùng đặt một chuyến, hệ thống còn phải giữ cho các chuyến khác hoạt động bình thường. Hai tình huống cùng xuất phát từ chức năng đặt vé nhưng cần hai phép kiểm chứng khác nhau, một cho tính đúng đắn và một cho khả năng cô lập tải.

## 2.1. Động lực nghiệp vụ (Business Drivers)

Từ [9 yêu cầu nghiệp vụ](01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements), nhóm xác định bảy vấn đề ảnh hưởng trực tiếp đến cách phân chia trách nhiệm, quản lý dữ liệu và vận hành hệ thống.

| Động lực | Nguồn | Câu hỏi thiết kế |
|---|---|---|
| Tìm chuyến phù hợp | BReq-01 | Dữ liệu nào có thể hiển thị chậm và khi nào phải kiểm tra lại số ghế? |
| Giữ đủ ghế và quản lý vé | BReq-02, BReq-03 | Làm sao để trừ ghế và tạo vé cùng thành công, kể cả khi người đặt gửi lại yêu cầu sau khi mất kết nối? |
| Duy trì bán vé lúc cao điểm | BReq-04 | Khi nhiều người tranh ghế trên một chuyến, làm sao giới hạn thời gian chờ của người đặt chuyến khác? |
| Điều phối xe và lịch chạy | BReq-05 | Khi đổi xe, ai kiểm tra trùng lịch và sức chứa so với các vé đã cam kết? |
| Hủy vé, hủy chuyến và hoàn tiền | BReq-06 | Những thay đổi nào phải ghi trong cùng giao dịch để tránh trả ghế hai lần hoặc bỏ sót vé chờ hoàn tiền? |
| Bảo vệ tài khoản và giải trình | BReq-07, BReq-08 | Ai được xem từng vé và làm sao truy vết thao tác quản trị mà vẫn bảo vệ dữ liệu cá nhân? |
| Gửi thông báo đúng người | BReq-09 | Khi email gián đoạn, làm sao gửi bù thư hủy chuyến nhưng vẫn loại bỏ OTP hết hiệu lực? |

## 2.2. Đặc tính kiến trúc (Architecture Characteristics)

Một đặc tính mô tả phẩm chất cần có của hệ thống. Trong tài liệu này, mỗi yêu cầu có ý nghĩa kiến trúc (Architecturally Significant Requirement, ASR) gắn với một tình huống và tiêu chí có thể kiểm chứng. Ví dụ, **Responsiveness** được đo cả khi tra cứu bình thường và khi nhiều người tranh những ghế cuối.

### 2.2.1. Đặc tính tường minh (Explicit Characteristics)

Đây là các yêu cầu chất lượng có thể đọc trực tiếp từ [chức năng](01-overview-and-requirements.md#132-yêu-cầu-chức-năng-functional-requirements) và [quy tắc nghiệp vụ](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules).

| Căn cứ | Điều phải bảo đảm | Đặc tính |
|---|---|---|
| FR-14, FR-15, BR-10, BR-16 | Giữ đủ ghế cho cả nhóm hoặc từ chối toàn bộ. Gửi lại hợp lệ không tạo vé trùng. | Data integrity |
| BReq-04, FR-12, FR-15 | Người đặt chuyến khác vẫn tra cứu và đặt vé được khi tải tăng. Người bị từ chối biết khi nào có thể thử lại. | Responsiveness, Scalability |
| FR-09, FR-10, BR-05, BR-19 | Kiểm tra chủ vé, yêu cầu 2FA cho quản trị và thu hồi phiên đã cấp. | Security |

### 2.2.2. Đặc tính ngầm định (Implicit Characteristics)

Các tình huống dưới đây cho thấy những rủi ro cần xử lý ngay cả khi luồng thành công chỉ mô tả kết quả cuối cùng. Chương 01 đã tổng hợp các đặc tính suy ra từ những rủi ro này vào [yêu cầu phi chức năng](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements).

| Tình huống | Hệ quả đối với thiết kế | Đặc tính |
|---|---|---|
| Hủy chuyến đúng lúc SMTP ngừng hoạt động | Lưu công việc gửi thư cùng giao dịch hủy chuyến để có thể gửi bù sau khi khôi phục. | Fault tolerance |
| Đổi chính sách hủy sau khi đã bán vé | Cô lập thay đổi trong nghiệp vụ vé và giữ điều kiện đã cam kết trên từng vé. | Modularity, Data integrity |
| Nhóm cần chạy bản demo trên một máy nhỏ | Hạn chế số dịch vụ bắt buộc và số bước khởi chạy. | Simplicity |
| Nhiều yêu cầu cùng chờ ghi trên một chuyến | Đo tác động lên các chuyến khác ngay cả khi tổng thông lượng vẫn cao. | Responsiveness, Scalability |

### 2.2.3. Lựa chọn đặc tính (Characteristics Selection)

Nhóm chọn bảy đặc tính trực tiếp ảnh hưởng đến cách quản lý giao dịch, phân chia nghiệp vụ và vận hành trong giới hạn của dự án. Một số mục tiêu liên quan được kiểm tra riêng để tránh tính điểm hai lần khi so sánh kiến trúc.

| Yếu tố được cân nhắc | Cách xử lý trong Phase 2 |
|---|---|
| Availability | Theo dõi theo chức năng. ASR-05 yêu cầu khôi phục an toàn. Mục tiêu tỷ lệ sẵn sàng ở production chưa được xác nhận. Fault tolerance mô tả cách hệ thống tiếp tục phục vụ khi có lỗi. |
| Reliability | Đối soát ghế và vé, diễn tập khôi phục và kiểm tra khả năng gửi bù theo ASR-01, ASR-05 và ASR-06. |
| Elasticity | AC-05 chưa yêu cầu tự động co giãn. AC-06 quy định cách chia sẻ trạng thái giữa các instance. Thử nghiệm tăng thông lượng là tùy chọn. |
| Maintainability | Dùng phạm vi thay đổi nghiệp vụ trong ASR-07 để đánh giá lợi ích của Modularity. |
| Overall cost | AC-01 và AC-03 giới hạn chi phí công nghệ và hạ tầng cho mọi phương án. |

### 2.2.4. Thứ tự ưu tiên (Characteristics Prioritization)

**Data integrity** và **Security** là hai điều kiện bắt buộc khi xét phương án. Nếu vi phạm một trong hai, phương án cần được điều chỉnh trước khi so sánh năm tiêu chí còn lại. Mức ưu tiên dùng để phân bổ công sức phát triển và kiểm chứng. Vai trò cho biết cách dùng đặc tính khi chọn kiến trúc.

| Đặc tính | Ưu tiên | Vai trò | Căn cứ lựa chọn |
|---|---|---|---|
| Data integrity | Rất cao | Bắt buộc | Sai lệch một lần có thể dẫn đến hai nhóm cùng nhận những ghế cuối. |
| Responsiveness | Rất cao | So sánh | Người đặt cần biết sớm đã giữ được ghế hay phải chọn chuyến khác. |
| Scalability | Rất cao | So sánh | Lưu lượng tăng theo mùa và có thể tập trung vào một số chuyến. |
| Modularity | Rất cao | So sánh | Đổi quy tắc đặt vé hoặc nhà cung cấp email cần giới hạn phạm vi sửa đổi. |
| Security | Cao | Bắt buộc | Vé và thao tác quản trị phải được bảo vệ trên mọi instance. |
| Fault tolerance | Cao | So sánh | Lỗi gửi thư hoặc lỗi một tiến trình có thể xảy ra khi đang bán vé. |
| Simplicity | Cao | So sánh | Nhóm cần khởi chạy, kiểm thử và phát hành trong giới hạn AC-03. |

## 2.3. Đánh giá kiến trúc Phase 1 (Phase 1 Architecture Assessment)

### 2.3.1. Đánh giá theo đặc tính (Architecture Characteristics Evaluation)

Phase 1 tổ chức backend theo lớp kỹ thuật, chạy trong một tiến trình và sử dụng chung PostgreSQL. Bảng dưới đánh giá mức hỗ trợ của kiến trúc ban đầu theo thang 5 sao.

| Đặc tính | Điểm | Căn cứ và giới hạn |
|---|---:|---|
| Data integrity | 4/5 | Khóa dòng chuyến, trừ ghế và lưu vé trong cùng giao dịch. Chưa có khóa nhận diện yêu cầu gửi lại. |
| Responsiveness | 3/5 | Với 20 người dùng ảo, P95 đọc chuyến là 6 ms và đặt vé rải đều là 25 ms. Chưa đo tải tập trung trong hai lượt này. |
| Scalability | 1/5 | Mở rộng cả backend. Các bản sao vẫn dùng chung DB và chờ khóa trên cùng chuyến. Chưa đo mức tăng thông lượng. |
| Modularity | 1/5 | Phân lớp theo kỹ thuật. Ranh giới giữa các miền chủ yếu dựa vào quy ước. |
| Security | 3/5 | Có JWT, phân quyền theo vai trò và kiểm tra chủ vé. Chưa bắt buộc 2FA cho quản trị. |
| Fault tolerance | 1/5 | Compose có một backend và một PostgreSQL. Có tự khởi động lại nhưng chưa có bản dự phòng tiếp quản. |
| Simplicity | 5/5 | Một ứng dụng backend, một đơn vị triển khai và một cơ sở dữ liệu. |

**Cách đọc điểm.** Năm điểm về kiểu kiến trúc phân lớp lấy từ hình 10-6 của *Fundamentals of Software Architecture*, ấn bản 2. Điểm Data integrity và Security là đánh giá định tính riêng cho BusBooking. Các điểm chỉ biểu thị mức hỗ trợ, không thay thế số đo nghiệm thu. Xem [tiêu chí của FoSA](adr/ADR-001-adopt-modular-monolith.md#tiêu-chí-so-sánh-của-fosa).

**Căn cứ Phase 1.** Xem [luồng đặt vé](../docs-upstream/03-system-architecture.md#35-luồng-xử-lý-nghiệp-vụ-điển-hình), [phân quyền](../docs-upstream/01-overview-and-requirements.md#141-tài-khoản-xác-thực-và-phân-quyền) và [cấu hình thực thi tại `fd6b5f3`](https://github.com/BuiHuy16/Bus-booking-system/blob/fd6b5f3026412d2359d70bfad681fc0773c8bcae/compose.yaml). [Kết quả kiểm tải Phase 1](../load-tests/phase1-baseline/README.md) đến từ hai lượt chạy riêng, mỗi lượt 60 giây trên Kaggle. Chưa xác định được commit tạo JAR kiểm thử. Phase 1 đặt vé trực tiếp, còn Phase 2 tách giữ chỗ và xác nhận, nên không thể dùng hai số P95 trên để kết luận mức cải thiện giữa hai phiên bản.

### 2.3.2. Phân tích khoảng cách (Gap Analysis)

| Từ Phase 1 | Điều cần đạt ở Phase 2 | ASR và ràng buộc |
|---|---|---|
| Giao dịch cục bộ giữ nhất quán ghế và vé | Giữ ưu điểm này khi bổ sung giữ chỗ có thời hạn, chống trùng khi gửi lại và khôi phục sau sự cố. | ASR-01, ASR-05 |
| Hai lượt đo tải rải đều | Đo tranh ghế, độ trễ chuyến thường và độ mới dữ liệu. Tăng riêng số người dùng đồng thời, tốc độ giao dịch và dữ liệu lịch sử trên cùng cấu hình. | ASR-02, ASR-03, AC-06 |
| Kiểm tra vai trò và chủ vé | Bắt buộc 2FA cho quản trị, thu hồi phiên trên mọi instance và bảo vệ nhật ký. | ASR-04, ASR-08 |
| Một backend có thể tự khởi động lại | Đánh giá hoạt động khi mất một instance và khả năng gửi bù qua gián đoạn SMTP. | ASR-05, ASR-06 |
| Ranh giới nghiệp vụ dựa vào quy ước | Kiểm soát phụ thuộc bằng kiểm thử và đo phạm vi thay đổi một nghiệp vụ. | ASR-07 |
| Một đơn vị phát hành dễ khởi chạy | Duy trì cách chạy đơn giản, bổ sung kiểm chứng thời gian phát hành và quay lui. | ASR-05, ASR-07 |

## 2.4. Ràng buộc kiến trúc (Architecture Constraints)

Các ràng buộc áp dụng chung cho [ba phương án trong ADR-001](adr/ADR-001-adopt-modular-monolith.md#các-phương-án).

| Mã | Nhóm | Ràng buộc | Tác động đến thiết kế |
|---|---|---|---|
| AC-01 | Công nghệ | Java 21, Spring Boot, Maven, PostgreSQL, REST/JSON theo OpenAPI và Docker. Dùng phần mềm mã nguồn mở hoặc miễn phí. | Redis, Prometheus và Grafana là tùy chọn. Các chức năng chính phải có cấu hình chạy cơ bản. |
| AC-02 | Nghiệp vụ | Mỗi vé ghi số lượng ghế trên một chuyến, không chọn vị trí. Dùng VND và giờ `Asia/Ho_Chi_Minh`. Chỉ lưu vai trò `USER` và `ADMIN`. Cấp quyền quản trị bên ngoài ứng dụng. Nhà xe không có tài khoản. | Xác nhận vé là cam kết mua. Thu tiền và hoàn tiền diễn ra bên ngoài. Hệ thống theo dõi trạng thái hoàn tiền. |
| AC-03 | Hạ tầng | Demo trên một máy với mục tiêu 1 vCPU, 2 GB RAM, 10 GB đĩa. Gói miễn phí cần chạy đúng chức năng. Đo tải trên cấu hình cố định, ghi rõ giới hạn tài nguyên. | Giới hạn số tiến trình bắt buộc. Tách kiểm tra chức năng trên gói miễn phí khỏi phép đo năng lực phục vụ. |
| AC-04 | Dữ liệu | PostgreSQL là nguồn quyết định tồn ghế và vé trong giao dịch. Dữ liệu đệm chỉ dùng để hiển thị. Quản lý phiên bản schema, lưu tiền chính xác, dùng dữ liệu giả lập hoặc đã ẩn danh khi kiểm thử. | Kiểm tra lại ghế khi ghi, quản lý thay đổi schema bằng migration và tách dữ liệu kiểm thử khỏi dữ liệu thật. |
| AC-05 | Phạm vi | Chưa yêu cầu triển khai độc lập từng miền, đa vùng, tự động co giãn, đồng bộ tồn ghế với quầy vé hoặc FIFO tuyệt đối. | Có thể phát hành chung các module và tăng số bản sao toàn backend. Kiểm soát tải không cam kết thứ tự phục vụ tuyệt đối. |
| AC-06 | Khả năng mở rộng | Backend không phụ thuộc phiên cục bộ hoặc định tuyến cố định theo người dùng. Mọi instance phải xử lý nhất quán việc thu hồi phiên, giới hạn tần suất và yêu cầu gửi lại. | Bảo toàn ASR-01 và ASR-04 khi đổi instance. Cô lập tải theo ASR-02 và kiểm soát độ trễ theo ASR-03. |

**Kiểm tra AC-06.** Khi có nhiều instance, gửi lại cùng yêu cầu và thu hồi phiên qua các instance khác nhau. Kiểm tra các phản hồi, số vé và bộ đếm dùng chung. Kiểm tra này đánh giá tính nhất quán giữa các instance. S8 giữ nguyên một JVM để đo khả năng mở rộng ở tầng ứng dụng.

## 2.5. Yêu cầu có ý nghĩa kiến trúc (Architecturally Significant Requirements)

Tám ASR mô tả tình huống có thể làm thay đổi ranh giới giao dịch, cách chia module, quyền truy cập hoặc cách hệ thống ứng phó với tải và sự cố. [Chương 01](01-overview-and-requirements.md) định nghĩa nghiệp vụ. [Chương 08](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) đối chiếu kết quả kiểm chứng.

| Loại tiêu chí | Cách sử dụng |
|---|---|
| Nghiệp vụ | BReq, FR và BR phải được bảo toàn kể cả khi quá tải hoặc xảy ra lỗi. |
| Thước đo | Kiểm tra kết quả quan sát được. SLO là mục tiêu kỹ thuật nội bộ theo [kịch bản kiểm tải](../load-tests/ACCEPTANCE.md). P95 và P99 là phân vị 95 và 99 của thời gian phản hồi. |
| Giả định và chỉ số theo dõi | Mức tải, dữ liệu và môi trường giúp tái hiện phép đo. Các đề xuất chưa được xác nhận không dùng để đánh trượt ASR. |

### ASR-01 · Tính toàn vẹn giao dịch

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-02, BReq-03, BReq-05, BReq-06, FR-14–18, FR-23–24, BR-09–13, BR-16–18, AC-04 |
| Nguồn tác động | USER, ADMIN, tác vụ nền |
| Tác động | Giữ, xác nhận, hủy hoặc hết hạn vé đồng thời. Yêu cầu có thể gửi lại hoặc bị ngắt giữa chừng. |
| Điều kiện | Hoạt động bình thường, tranh chấp hoặc khởi động lại với bộ lưu trữ còn nguyên. |
| Thành phần chịu tác động | Vé, tồn ghế, trạng thái hoàn tiền, khóa chống trùng. |
| Phản hồi mong đợi | Cập nhật vé, ghế và khóa chống trùng nguyên tử. Chỉ báo thành công sau khi ghi bền. Giữ giá và điều kiện hủy đã chốt. Khi gửi lại hợp lệ, trả vé gốc. |
| Thước đo | 0 vé trùng, 0 ghế bán vượt, 0 giao dịch dở dang. Ghế trống bằng sức chứa trừ tổng ghế HELD và CONFIRMED. Trả ghế đúng một lần, không xác nhận vé hết hạn dù worker dừng. Hủy chuyến, cập nhật vé và hoàn trả ghế cùng thành công hoặc cùng hoàn tác. Không mất giao dịch đã ghi bền khi API hoặc PostgreSQL khởi động lại với dữ liệu còn nguyên. |
| Cách kiểm chứng | Kiểm tra riêng yêu cầu bị từ chối khi chờ khóa DB và yêu cầu đã commit nhưng client mất phản hồi. Gửi lại trong 24 giờ, đối soát vé, chủ vé, tồn ghế và khóa. Kiểm tra hủy lặp trong hạn mức, từ chối khi quá tải, hết hạn giữ, hủy chuyến, lỗi giữa giao dịch và khởi động lại. |
| Quyết định liên quan | [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |

### ASR-02 · Cô lập ảnh hưởng của chuyến nóng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-04, FR-14, FR-15, BR-09, BR-10, BR-16 |
| Nguồn tác động | USER đặt vé trên nhiều chuyến |
| Tác động | Nhiều người cùng tranh số ghế hữu hạn trên một chuyến. |
| Điều kiện | Trạng thái ổn định sau 30 giây tải Normal trên một JVM mới cho mỗi vòng. |
| Thành phần chịu tác động | Tiếp nhận yêu cầu giữ ghế và tồn ghế từng chuyến. |
| Phản hồi mong đợi | Giới hạn thời gian chờ, tiếp tục phục vụ chuyến khác. Phân biệt hết ghế với quá tải tạm thời và hướng dẫn thử lại. |
| Thước đo | Cả 3 cặp đều giữ được 20/20 ghế ở từng nhóm thường. Cả khi chạy riêng và khi có tranh chấp, P95 đến HELD và tỷ lệ lỗi phải đạt SLO của ASR-03. Đối soát theo ASR-01. |
| Cách kiểm chứng | Đo cùng tải thường trước và trong đợt 160 yêu cầu tranh 40 ghế. Thử lại tối đa một lần. Đối soát phản hồi đầu, kết quả cuối và DB. Khi chỉ giữ từng ghế, không hủy hay hết hạn, nếu báo hết ghế thì tồn cuối phải bằng 0. |
| Quyết định liên quan | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |

### ASR-03 · Khả năng đáp ứng và mở rộng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-01, BReq-02, BReq-04, BReq-08, FR-04, FR-11–18, FR-26, BR-09, BR-11, AC-04 |
| Nguồn tác động | GUEST, USER, ADMIN |
| Tác động | Tăng số người dùng đồng thời, tốc độ giữ ghế hoặc số vé lịch sử khi tra cứu, đặt vé và đọc lại dữ liệu. |
| Điều kiện | Đo Normal, High và Peak, tách 30 giây đầu sau readiness khỏi 120 giây ổn định. S8 thay đổi từng yếu tố trên cùng cấu hình. |
| Thành phần chịu tác động | API tra cứu, xác thực, đặt vé, lịch sử và dashboard. |
| Phản hồi mong đợi | Trả kết quả đúng hạn và đọc được ngay vé vừa ghi. Áp dụng ASR-01 khi quyết định tồn ghế. |
| Thước đo | P95 tìm chuyến, xem chi tiết và địa điểm ≤ 300 ms. P95 giữ ghế chuyến thường, xác nhận, hủy và đăng nhập ≤ 500 ms. Tỷ lệ lỗi ngoài dự kiến ≤ 0,1% theo từng thao tác. Vi phạm dữ liệu hoặc hợp đồng làm phép thử thất bại. |
| Cách kiểm chứng | S1 đo ở 50/1, 200/10 và 500/10 lượt đọc/giữ ghế mỗi giây. S2 áp dụng SLO giữ ghế sau tải chuẩn bị. S4 mặc định kiểm tra 10 hành trình xuyên module trên nền High. [Phép đo đăng nhập riêng](../load-tests/phase-comparison/README.md#kiểm-chứng-adr-trên-phase-2) bổ sung 240 mẫu mỗi lượt có tải đăng nhập. |
| Độ mới dữ liệu | S3 đọc lại tồn ghế sau xác nhận. S4 kiểm tra vé, lịch sử và ghế sau hủy. Ghi thời điểm quan sát đầu tiên và báo riêng mẫu còn cũ. |
| Khả năng mở rộng | [S8](../load-tests/ACCEPTANCE.md#s8--scalability-testing) kiểm tra tải thực phát trước khi chấm SLO trong 120 giây ổn định. So sánh xu hướng P95, P99, thông lượng thành công và tỷ lệ lỗi theo User, Transaction và Data. Báo riêng lỗi khởi động. Các mức tải là giả định thí nghiệm. P99 và hệ số tăng thông lượng chưa có ngưỡng bắt buộc. |
| Quyết định liên quan | [ADR-002](adr/ADR-002-compose-trip-read-models.md), [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |

### ASR-04 · Xác thực và kiểm soát truy cập

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-07, BReq-08, FR-01–10, FR-17–18, FR-24–25, BR-01–05, BR-19, AC-06 |
| Nguồn tác động | GUEST, USER, ADMIN |
| Tác động | Đăng nhập, đổi thiết bị, thu hồi phiên hoặc truy cập dữ liệu của tài khoản khác. |
| Điều kiện | Một hoặc nhiều instance, kể cả sau khi thay đổi quyền. |
| Thành phần chịu tác động | Tài khoản, phiên, vé và API quản trị. |
| Phản hồi mong đợi | Kiểm tra xác minh email, quyền trên từng bản ghi và hiệu lực phiên. Bảo vệ mật khẩu, OTP và token khi lưu trữ. ADMIN hoàn tất 2FA và xác thực lại khi cần. Thực thi giới hạn tần suất nhất quán. |
| Thước đo | 0 truy cập trái quyền. Mọi phiên bị thu hồi đều bị từ chối theo BR-19. OTP chỉ dùng một lần. Không dùng lại refresh token đã xoay. |
| Cách kiểm chứng | Kiểm tra ma trận quyền, thiết lập và phục hồi 2FA, đăng xuất, xoay token, CSRF và thu hồi phiên giữa các instance theo [chương 09](09-security-architecture.md). |
| Quyết định liên quan | [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-011](adr/ADR-011-secure-browser-sessions.md) |

### ASR-05 · Khả năng chịu lỗi và phục hồi

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-01, BReq-03, BReq-04, BReq-06, BReq-09, FR-12, FR-14–16, FR-23, BR-10, BR-13, AC-03–04 |
| Nguồn tác động | Dịch vụ phụ trợ, máy chủ dữ liệu, nhóm vận hành |
| Tác động | Mất instance, gián đoạn cache hoặc SMTP, hỏng lưu trữ hay phát hành thất bại. |
| Điều kiện | Đang phục vụ, bị suy giảm hoặc phục hồi sau sự cố. |
| Thành phần chịu tác động | API, dữ liệu giao dịch, tác vụ nền và phiên bản ứng dụng. |
| Phản hồi mong đợi | Tiếp tục chức năng còn an toàn. Dừng bán phần bị ảnh hưởng khi không xác minh được tồn ghế. Khi SMTP gián đoạn, tiếp tục nghiệp vụ nếu lưu được yêu cầu gửi theo ASR-06. Khôi phục dữ liệu hoặc quay lui ứng dụng và worker với phiên bản DB tương thích theo [chương 07](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback). |
| Thước đo | 0 vé được bán khi không xác minh được tồn. Khi dịch vụ phục hồi, đối soát phải khớp trước khi mở bán lại. ASR-01 kiểm chứng toàn vẹn giao dịch, kể cả từ chối xác nhận vé hết hạn khi worker dừng; ASR-06 kiểm chứng công việc gửi thư. |
| Cách kiểm chứng | Mô phỏng mất dịch vụ, phục hồi bản sao lưu và diễn tập quay lui. Nếu lịch sử Flyway thay đổi, kiểm tra cả cặp ứng dụng và DB dự phòng, đối soát các giao dịch phát sinh sau chuyển đổi. S7 chỉ đo phục hồi sau đỉnh tải. Đo thời gian gián đoạn, lượng dữ liệu mất và công việc tồn đọng theo từng loại sự cố. |
| Quyết định liên quan | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-005](adr/ADR-005-use-transactional-email-outbox.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |

### ASR-06 · Độ tin cậy của thông báo

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-06, BReq-09, FR-01–03, FR-06, FR-23, BR-03, BR-13 |
| Nguồn tác động | Người yêu cầu OTP, ADMIN hủy chuyến, dịch vụ email |
| Tác động | SMTP gián đoạn hoặc ứng dụng dừng sau khi ghi nhận yêu cầu gửi thư. |
| Điều kiện | Hoạt động bình thường, mất kết nối và phục hồi. |
| Thành phần chịu tác động | Mã xác minh và thông báo hủy chuyến cho từng vé chờ hoàn tiền. |
| Phản hồi mong đợi | Bảo toàn yêu cầu gửi cùng giao dịch. Gửi tiếp sau phục hồi, bỏ OTP hết hạn hoặc bị thay thế. Đối soát khi chưa rõ SMTP đã nhận thư hay chưa. |
| Thước đo | Không mất yêu cầu hợp lệ sau restart. Giữ công việc thông báo hủy chuyến ít nhất 7 ngày khi SMTP gián đoạn. Khi SMTP hoạt động, P95 từ yêu cầu OTP đến lúc SMTP chấp nhận ≤ 1 phút. |
| Cách kiểm chứng | Ngắt SMTP, dừng worker và kiểm tra gửi bù theo người nhận. Tách thời điểm SMTP chấp nhận khỏi thời điểm thư tới hộp thư. |
| Quyết định liên quan | [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |

### ASR-07 · Khả năng thay đổi và tích hợp

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-02, BReq-05, BReq-06, BReq-09, FR-14, FR-18, FR-23, BR-09, BR-12, BR-18, AC-01, AC-04–05 |
| Nguồn tác động | Nhóm phát triển và vận hành |
| Tác động | Thay đổi chính sách đặt vé, nhà cung cấp email, API hoặc schema. |
| Điều kiện | Phát hành phiên bản mới khi vẫn còn vé và công việc theo phiên bản trước. |
| Thành phần chịu tác động | Hợp đồng module, API, schema và dữ liệu đã chốt trên vé. |
| Phản hồi mong đợi | Giới hạn phạm vi thay đổi. Giữ điều kiện của vé cũ và bảo toàn hợp đồng tới khi có kế hoạch chuyển đổi. Kiểm tra tương thích ngược của API, schema và worker. ASR-05 kiểm chứng thao tác quay lui. |
| Thước đo | Đổi hạn giữ qua cấu hình. Thay nhà cung cấp email không sửa controller hay logic đặt vé. Không vi phạm ranh giới module hoặc làm hỏng hợp đồng đã công bố. |
| Cách kiểm chứng | Kiểm thử ranh giới module, hợp đồng API, vé trước và sau thay đổi, migration lỗi. Trên DB thử nghiệm đã nâng cấp, khởi động lại ứng dụng và worker phiên bản trước. Nếu không tương thích, ghi rõ giới hạn và kiểm tra [phương án chuyển đổi và quay lui](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback). |
| Quyết định liên quan | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md), [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |

### ASR-08 · Khả năng kiểm toán và bảo vệ dữ liệu

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | BReq-07, BReq-08, FR-07, FR-17, FR-24–26, BR-05, BR-15, AC-04 |
| Nguồn tác động | USER, ADMIN và tác vụ lưu trữ |
| Tác động | Tra cứu lịch sử, đối soát hành động nhạy cảm và dọn nhật ký hết hạn. |
| Điều kiện | Trong thời hạn lưu, khi sao lưu và khi dọn dữ liệu. |
| Thành phần chịu tác động | Dữ liệu cá nhân, lịch sử vé, audit log và bản sao lưu. |
| Phản hồi mong đợi | Ghi nhật ký hành động theo BR-15, giữ dữ liệu kiểm toán trong thời hạn quy định và bảo vệ bản sao lưu. Giảm dữ liệu thu thập và loại thông tin nhạy cảm khỏi log kỹ thuật. Quyền đọc và xóa áp dụng ASR-04. |
| Thước đo | Truy vết được tác nhân, thời điểm và kết quả. Không xóa nhật ký trước 90 ngày từ `occurred_at`. ASR-04 kiểm chứng quyền đọc và xóa. |
| Cách kiểm chứng | Kiểm tra nội dung và tính toàn vẹn của nhật ký, mốc lưu, quyền bảo vệ nhật ký và bản sao lưu. Dùng kết quả kiểm tra truy cập của ASR-04. |
| Quyết định liên quan | [ADR-006](adr/ADR-006-isolate-audit-schema.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |

### Các chỉ số theo dõi ngoài tiêu chí nghiệm thu

| Phạm vi | Nội dung |
|---|---|
| ASR-01, ASR-02 | Độ trễ trả ghế hết hạn, P99 chuyến nóng, thời gian giữ đủ ghế và mức tăng P95 theo cặp. Mốc tăng 20% và P99 nóng 2 giây chỉ dùng để so sánh. |
| ASR-03 | Theo dõi P99 từng thao tác. Đề xuất độ trễ hiển thị tồn ghế tối đa 30 giây ở Normal và 60 giây ở High, Peak. Giá và thống kê ADMIN tối đa 60 giây, trạng thái hủy chuyến tối đa 30 giây. |
| ASR-05 | Khi mất máy chủ dữ liệu, đề xuất RPO ≤ 1 phút cho vé, ≤ 5 phút cho dữ liệu khác và RTO ≤ 1 giờ. Cần xác nhận qua diễn tập. Theo dõi tính sẵn sàng theo chức năng. Chưa cam kết tỷ lệ sẵn sàng ở production. |
| ASR-06 | Đo tỷ lệ gửi trùng, số công việc tồn và số thư chưa rõ kết quả. Kiểm tra [gửi bù thủ công](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến) khi SMTP mất xác nhận. |
| ASR-08 | Chưa xác nhận thời hạn tra cứu và lưu trữ booking hay chính sách xóa tài khoản. Mốc 90 ngày chỉ áp dụng cho nhật ký kiểm toán. |

## 2.6. Đánh đổi kiến trúc (Architecture Trade-offs)

Hai quyết định khi mất kết nối cho thấy cách áp dụng thứ tự ưu tiên. Nếu mất kết nối với nơi quyết định số ghế, hệ thống phải dừng nhận đặt vé bị ảnh hưởng. Nếu mất kết nối SMTP, hệ thống vẫn có thể hủy chuyến khi lưu được cả thay đổi nghiệp vụ lẫn công việc gửi thư.

| Đặc tính cần cân bằng | Quyết định cho BusBooking | Chi phí hoặc giới hạn chấp nhận | ASR và ràng buộc |
|---|---|---|---|
| Data integrity và Responsiveness | Kiểm tra tồn ghế và ghi vé trong cùng giao dịch. Giới hạn số yêu cầu đi vào giao dịch. | Có thể phải chờ hoặc thử lại khi nhiều người tranh ghế. | ASR-01, ASR-02 |
| Data integrity và Availability | Từ chối ghi khi không xác minh được ghế. | Tạm ngừng bán trên phần dữ liệu bị ảnh hưởng. | ASR-01, ASR-05 |
| Scalability và Simplicity | Tăng số bản sao của toàn backend trước khi cân nhắc tách dịch vụ. | Mỗi bản sao chạy đủ các module. Tăng số bản sao vẫn có thể làm tăng tranh chấp trên cùng chuyến. | ASR-02, ASR-03, AC-06 |
| Security và Responsiveness | Kiểm tra quyền, phiên và điều kiện 2FA trên yêu cầu được bảo vệ. | Cần đo và kiểm soát chi phí xác thực trên đường xử lý yêu cầu. | ASR-03, ASR-04 |
| Modularity và Simplicity | Tách trách nhiệm bằng hợp đồng và kiểm thử phụ thuộc trong cùng một ứng dụng. | Nhóm phải duy trì các hợp đồng và phát hành chung. | ASR-07 |
| Fault tolerance và Simplicity | Ghi yêu cầu gửi thư trong giao dịch, chuyển thư qua SMTP sau khi giao dịch thành công. | Cần quản lý hàng đợi, phát hiện lỗi, đối soát và xử lý khả năng gửi trùng. | ASR-05, ASR-06 |

[ADR-001](adr/ADR-001-adopt-modular-monolith.md#các-phương-án) so sánh Modular Monolith, Service-Based và Space-Based trên cơ sở các ưu tiên này. [Chương 03](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture) mô tả cách triển khai phương án đã chọn.

## 2.7. Truy vết yêu cầu (Requirements Traceability)

Mỗi dòng nối [nhu cầu nghiệp vụ](01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements) với một ASR và các quyết định liên quan. Đặc tính đầu tiên là đặc tính chính theo [mục 1.3.3](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements). Các đặc tính tiếp theo giải thích tác động liên quan. Chọn mã ASR để xem tiêu chí và phương pháp đo.

| Nhu cầu nghiệp vụ | Đặc tính | ASR | Quyết định liên quan |
|---|---|---|---|
| BReq-02, BReq-03, BReq-05, BReq-06 | Data integrity | [ASR-01](#asr-01--tính-toàn-vẹn-giao-dịch) · Transactional Integrity | [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |
| BReq-04 | Responsiveness, Scalability | [ASR-02](#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) · Hotspot Isolation | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |
| BReq-01, BReq-02, BReq-04, BReq-08 | Responsiveness, Scalability | [ASR-03](#asr-03--khả-năng-đáp-ứng-và-mở-rộng) · Responsiveness and Scalability | [ADR-002](adr/ADR-002-compose-trip-read-models.md), [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md) |
| BReq-07, BReq-08 | Security | [ASR-04](#asr-04--xác-thực-và-kiểm-soát-truy-cập) · Authentication and Access Control | [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-011](adr/ADR-011-secure-browser-sessions.md) |
| BReq-01, BReq-03, BReq-04, BReq-06, BReq-09 | Fault tolerance, Data integrity | [ASR-05](#asr-05--khả-năng-chịu-lỗi-và-phục-hồi) · Fault Tolerance and Recoverability | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-005](adr/ADR-005-use-transactional-email-outbox.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |
| BReq-06, BReq-09 | Fault tolerance | [ASR-06](#asr-06--độ-tin-cậy-của-thông-báo) · Reliable Notification Delivery | [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |
| BReq-02, BReq-05, BReq-06, BReq-09 | Modularity, Simplicity | [ASR-07](#asr-07--khả-năng-thay-đổi-và-tích-hợp) · Modifiability and Integration | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md), [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |
| BReq-07, BReq-08 | Security, Data integrity | [ASR-08](#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) · Auditability and Data Protection | [ADR-006](adr/ADR-006-isolate-audit-schema.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md) |

**Ví dụ truy vết** · BReq-04 yêu cầu duy trì bán vé lúc cao điểm. [ASR-02](#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) giữ giới hạn P95 chuyến thường ở 500 ms và theo dõi mức tăng so với đối chứng. LC-16 kiểm soát tải, LC-17 cấp ghế và LC-18 quản lý giữ chỗ. [Phép đo trên chuyến nóng](08-verification-and-validation.md#giữ-ghế-trên-chuyến-thường-asr-02) kiểm tra cả tính đúng đắn lẫn độ trễ.

[Danh sách 27 Logical Components](03-system-architecture.md#321-thành-phần-logic-logical-components) ghi các ASR chi phối từng thành phần. AC-06 áp dụng cho cả 9 module. [Ma trận kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi nhận kết quả và giới hạn của từng phép đo.

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 03 · Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture)
- [ADR-001 · Lựa chọn kiểu kiến trúc](adr/ADR-001-adopt-modular-monolith.md)
