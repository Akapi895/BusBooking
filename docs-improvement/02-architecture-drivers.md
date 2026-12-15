# 2. Các yếu tố chi phối kiến trúc (Architecture Drivers)

[Động lực](#21-động-lực-nghiệp-vụ-business-drivers) · [Đặc tính](#22-đặc-tính-kiến-trúc-architecture-characteristics) · [Phase 1](#23-đánh-giá-kiến-trúc-phase-1-phase-1-architecture-assessment) · [Ràng buộc](#24-ràng-buộc-kiến-trúc-architecture-constraints) · [ASR](#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) · [Đánh đổi](#26-đánh-đổi-kiến-trúc-architecture-trade-offs) · [Truy vết](#27-truy-vết-yêu-cầu-requirements-traceability)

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
| Availability | Đặt mục tiêu sẵn sàng theo chức năng và mùa bán vé trong ASR-07. Fault tolerance mô tả cách hệ thống tiếp tục phục vụ khi có lỗi. |
| Reliability | Đối soát ghế và vé, diễn tập khôi phục và kiểm tra khả năng gửi bù theo ASR-01, ASR-02 và ASR-08. |
| Elasticity | AC-05 chưa yêu cầu tự động co giãn. ASR-05 đo mức tăng thông lượng khi bổ sung tài nguyên. |
| Maintainability | Dùng phạm vi và thời gian thay đổi nghiệp vụ trong ASR-09 để đánh giá lợi ích của Modularity. |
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

| Từ Phase 1 | Điều cần đạt ở Phase 2 | ASR |
|---|---|---|
| Giao dịch cục bộ giữ nhất quán ghế và vé | Giữ ưu điểm này khi bổ sung giữ chỗ có thời hạn, chống trùng khi gửi lại và khôi phục sau sự cố. | ASR-01, ASR-02 |
| Hai lượt đo tải rải đều | Bổ sung phép đo tranh ghế, độ trễ chuyến thường, độ mới dữ liệu và thông lượng khi tăng số instance. | ASR-03, ASR-04, ASR-05 |
| Kiểm tra vai trò và chủ vé | Bắt buộc 2FA cho quản trị, thu hồi phiên trên mọi instance và bảo vệ nhật ký. | ASR-06, ASR-10 |
| Một backend có thể tự khởi động lại | Đánh giá hoạt động khi mất một instance và khả năng gửi bù qua gián đoạn SMTP. | ASR-07, ASR-08 |
| Ranh giới nghiệp vụ dựa vào quy ước | Kiểm soát phụ thuộc bằng kiểm thử và đo phạm vi thay đổi một nghiệp vụ. | ASR-09 |
| Một đơn vị phát hành dễ khởi chạy | Duy trì cách chạy đơn giản, bổ sung kiểm chứng thời gian phát hành và quay lui. | ASR-11 |

## 2.4. Ràng buộc kiến trúc (Architecture Constraints)

Các ràng buộc áp dụng chung cho [ba phương án trong ADR-001](adr/ADR-001-adopt-modular-monolith.md#các-phương-án).

| Mã | Nhóm | Ràng buộc | Tác động đến thiết kế |
|---|---|---|---|
| AC-01 | Công nghệ | Java 21, Spring Boot, Maven, PostgreSQL, REST/JSON theo OpenAPI và Docker. Dùng phần mềm mã nguồn mở hoặc miễn phí. | Redis, Prometheus và Grafana là tùy chọn. Các chức năng chính phải có cấu hình chạy cơ bản. |
| AC-02 | Nghiệp vụ | Mỗi vé ghi số lượng ghế trên một chuyến, không chọn vị trí. Dùng VND và giờ `Asia/Ho_Chi_Minh`. Chỉ lưu vai trò `USER` và `ADMIN`. Cấp quyền quản trị bên ngoài ứng dụng. Nhà xe không có tài khoản. | Xác nhận vé là cam kết mua. Thu tiền và hoàn tiền diễn ra bên ngoài. Hệ thống theo dõi trạng thái hoàn tiền. |
| AC-03 | Hạ tầng | Demo trên một máy với mục tiêu 1 vCPU, 2 GB RAM, 10 GB đĩa. Gói miễn phí cần chạy đúng chức năng. Đo tải trên cấu hình cố định, ghi rõ giới hạn tài nguyên. | Giới hạn số tiến trình bắt buộc. Tách kiểm tra chức năng trên gói miễn phí khỏi phép đo năng lực phục vụ. |
| AC-04 | Dữ liệu | PostgreSQL là nguồn quyết định tồn ghế và vé trong giao dịch. Dữ liệu đệm chỉ dùng để hiển thị. Quản lý phiên bản schema, lưu tiền chính xác, dùng dữ liệu giả lập hoặc đã ẩn danh khi kiểm thử. | Kiểm tra lại ghế khi ghi, quản lý thay đổi schema bằng migration và tách dữ liệu kiểm thử khỏi dữ liệu thật. |
| AC-05 | Phạm vi | Chưa yêu cầu triển khai độc lập từng miền, đa vùng, tự động co giãn, đồng bộ tồn ghế với quầy vé hoặc FIFO tuyệt đối. | Có thể phát hành chung các module và tăng số bản sao toàn backend. Kiểm soát tải không cam kết thứ tự phục vụ tuyệt đối. |

## 2.5. Yêu cầu có ý nghĩa kiến trúc (Architecturally Significant Requirements)

**7 ASR chính** chi phối tính đúng đắn, phục hồi, hiệu năng, mở rộng, an ninh và khả năng phục vụ. **4 ASR thứ cấp** cụ thể hóa yêu cầu gửi thư, thay đổi, dữ liệu và triển khai. Mỗi ASR có tình huống, phản hồi mong đợi, tiêu chí nghiệm thu và cách kiểm chứng. [Ma trận truy vết](#27-truy-vết-yêu-cầu-requirements-traceability) nối từng ASR với nhu cầu nghiệp vụ và quyết định kiến trúc.

Các ngưỡng là mục tiêu thiết kế. Quy mô dữ liệu và tải là giả định kiểm thử. Xem [kịch bản nghiệm thu](../load-tests/ACCEPTANCE.md) và [kết quả đã kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr).

P95 và P99 là ngưỡng thời gian mà lần lượt 95% và 99% số lượt đo không vượt quá. Khi có thử lại, ghi riêng thời gian phản hồi đầu và tổng thời gian đến kết quả cuối. Phân biệt hết ghế, từ chối do quá tải và lỗi kỹ thuật. SLO là mục tiêu chất lượng dịch vụ.

### 2.5.1. Yêu cầu chính (Primary ASRs)

#### ASR-01 · Tính đúng đắn của giao dịch

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14–18, FR-23, BR-09–13, BR-16–18 |
| Tình huống | Chủ vé, `ADMIN` và tác vụ nền cùng thao tác trên một chuyến. Một yêu cầu có thể bị gửi lại hoặc gặp lỗi giữa giao dịch. |
| Phản hồi mong đợi | Kiểm tra điều kiện đặt trên dữ liệu chuẩn. Cập nhật vé, số ghế và khóa chống trùng trong cùng giao dịch. Chốt giá và điều kiện hủy trên từng vé. |
| Cách kiểm chứng | Cho nhiều tài khoản tranh ghế cuối, gửi lại yêu cầu, gây lỗi giữa giao dịch và chạy đồng thời xác nhận, hủy, thu hồi. Đối soát tồn ghế, khóa chống trùng, trạng thái vé và lịch xe sau từng đợt. |

**Tiêu chí nghiệm thu**

- Mục tiêu là **0 vi phạm**. Số ghế trống bằng sức chứa trừ tổng số ghế thuộc các vé `HELD` và `CONFIRMED`, luôn nằm trong khoảng từ 0 đến sức chứa. Giữ đủ số ghế yêu cầu hoặc từ chối toàn bộ.
- Chỉ nhận đặt trên chuyến `SCHEDULED` chưa khởi hành. Mặc định mỗi tài khoản giữ và xác nhận tổng cộng tối đa 10 ghế trên một chuyến.
- Trong 24 giờ, cùng tài khoản và `Idempotency-Key` với cùng nội dung đã chuẩn hóa chỉ tạo tối đa một vé. Từ chối cùng khóa với nội dung khác.
- `HELD` chỉ chuyển sang `CONFIRMED`, `CANCELLED` hoặc `EXPIRED`. Hạn giữ mặc định 10 phút. Từ đúng hạn, từ chối xác nhận dù tác vụ nền chưa chạy. Trả ghế hết hạn đúng một lần trong ≤ 1 phút.
- `CONFIRMED` chuyển sang `CANCELLED` khi hủy từng vé hợp lệ. `USER` chỉ tự hủy khi thời gian còn lại trước giờ đi lớn hơn mốc đã chốt, mặc định 30 phút. `ADMIN` có thể bỏ qua mốc này. Cả hai phải tuân thủ BR-12.
- Hủy chuyến, cập nhật vé liên quan và trả ghế cùng thành công hoặc cùng hoàn tác. Vé `CONFIRMED` chuyển sang `REFUND_PENDING`, sau đó sang `REFUNDED` khi ghi nhận hoàn tiền. Không xếp lịch chồng giờ cho cùng xe hoặc đổi sang xe thiếu chỗ cho các vé đang giữ và đã xác nhận.

#### ASR-02 · Độ bền và khôi phục dữ liệu

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-16, FR-23, BR-10, BR-13 |
| Tình huống | Một instance API dừng, PostgreSQL khởi động lại hoặc mất toàn bộ máy chủ dữ liệu. |
| Phản hồi mong đợi | Ghi bền giao dịch trước khi báo thành công. Khôi phục về trạng thái nhất quán và tạm dừng bán nếu còn phải đối soát. |
| Cách kiểm chứng | Diễn tập từng loại sự cố trên môi trường riêng. So sánh các vé đã báo thành công với dữ liệu khôi phục, đo khoảng dữ liệu bị mất và thời gian đến khi hệ thống phục vụ lại. |

**Tiêu chí nghiệm thu**

- Khi mất một instance API hoặc PostgreSQL khởi động lại, không mất vé đã ghi bền (RPO = 0) và không có giao dịch dở dang.
- Khi mất máy chủ dữ liệu, mức mất dữ liệu tối đa (RPO) là 1 phút cho booking và 5 phút cho dữ liệu ít quan trọng hơn. Thời gian khôi phục sau thảm họa (RTO) ≤ 1 giờ.

#### ASR-03 · Xử lý chuyến nóng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-15, BR-09, BR-10, BR-16 |
| Tình huống | Hàng trăm người tranh số ghế hữu hạn trên một chuyến trong khi người khác đặt các chuyến thường. |
| Phản hồi mong đợi | Giới hạn thời gian chờ, phân biệt hết ghế với tạm quá tải, hướng dẫn thử lại và duy trì khả năng đặt chuyến khác. |
| Cách kiểm chứng | Đo theo cặp, giữ cố định tải chuyến thường rồi thêm chuyến nóng. Tính mức tăng P95 bằng `(P95 chạy cùng / P95 chạy riêng − 1) × 100%`. Đối soát ghế và báo cáo riêng phản hồi đầu, kết quả sau thử lại và lỗi kỹ thuật. |

**Tiêu chí nghiệm thu**

- Đối soát ghi nhận 0 vi phạm ASR-01. Giữ hết ghế trong ≤ 10 giây nếu có đủ yêu cầu hợp lệ. P99 giữ ghế chuyến nóng ≤ 2 giây. Mọi yêu cầu, kể cả bị từ chối, kết thúc trong thời gian chờ của client.
- P95 giữ ghế chuyến thường tăng ≤ 20% so với khi chạy riêng và vẫn ≤ 500 ms theo ASR-04.
- Tỷ lệ từ chối vì quá tải ≤ 5% ở tải mùa lễ, ≤ 0,1% ở tải ngày thường. Tỷ lệ lỗi kỹ thuật ≤ 0,1%. Phản hồi phải nêu rõ lý do từ chối.

#### ASR-04 · Hiệu năng và độ mới dữ liệu

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-04, FR-11–18, FR-26, BR-09, BR-11 |
| Tình huống | Người dùng tìm chuyến, đặt vé và xem lại vé ở tải ngày thường hoặc mùa lễ. |
| Phản hồi mong đợi | Trả kết quả đúng hạn, giới hạn độ trễ hiển thị và cho phép đọc ngay vé vừa đặt. Khi giữ hoặc xác nhận ghế, luôn kiểm tra nguồn dữ liệu chuẩn. |
| Cách kiểm chứng | Đo riêng từng thao tác ở từng mức tải. So sánh thời điểm ghi thành công với thời điểm dữ liệu mới xuất hiện trên API tra cứu, lịch sử và dashboard. |

**Tiêu chí nghiệm thu**

- Độ trễ phải đạt các ngưỡng P95 và P99 theo bảng bên dưới.
- Ngày thường đạt ≥ 200 lượt đọc/s và ≥ 10 lượt giữ ghế/s. Mùa lễ đạt ≥ 500 lượt đọc/s và ≥ 10 lượt giữ ghế thành công/s. Khi đỉnh mở bán gấp 3–5 lần tải mùa lễ, hệ thống phản hồi quá tải có kiểm soát.
- Số ghế hiển thị được trễ tối đa 30 giây ở tải thường và 60 giây ở tải cao. Giá và thống kê `ADMIN` trễ tối đa 60 giây. Trạng thái chuyến đã hủy trễ tối đa 30 giây.

| Thao tác | P95 | P99 |
| --- | ---: | ---: |
| Tìm chuyến, xem chi tiết chuyến, xem địa điểm | ≤ 300 ms | ≤ 800 ms |
| Giữ ghế chuyến thường, xác nhận, hủy, đăng nhập | ≤ 500 ms | ≤ 1 giây |
| Giữ ghế chuyến nóng | theo ASR-03 | ≤ 2 giây |

#### ASR-05 · Khả năng mở rộng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-12, FR-14, FR-15, AC-03, AC-05 |
| Tình huống | [Nhu cầu ngày thường dự kiến](01-overview-and-requirements.md#141-điều-kiện-vận-hành) là 20–50 lượt đọc/s và 1 lượt giữ ghế/s. Khi mở bán, kịch bản kiểm thử tăng tải gấp 10 lần. |
| Phản hồi mong đợi | Tăng năng lực bằng cách thêm tài nguyên. Yêu cầu có thể đến bất kỳ instance nào mà không phải đổi logic nghiệp vụ. |
| Cách kiểm chứng | Giữ cố định dữ liệu, tài nguyên mỗi instance, cơ sở dữ liệu và tỷ lệ đọc/ghi. So sánh thông lượng duy trì đạt SLO ở 1 và 3 instance, theo dõi mức bão hòa DB và đo thêm ASR-03. |

**Tiêu chí nghiệm thu**

- Khi cơ sở dữ liệu chưa bão hòa, tăng từ 1 lên 3 instance API phải tăng thông lượng đạt SLO ≥ 2,1 lần, tương đương hiệu suất mở rộng ≥ 70%.
- Tải gấp 10 lần vẫn đạt SLO mùa lễ. Thêm instance không làm kết quả chuyến nóng xấu đi.

#### ASR-06 · An ninh và kiểm soát truy cập

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-01–10, FR-17, FR-18, FR-24, FR-25, BR-01–05, BR-19 |
| Tình huống | Người dùng đăng nhập, đổi thiết bị, thu hồi phiên hoặc truy cập tài nguyên được bảo vệ qua nhiều instance. |
| Phản hồi mong đợi | Mọi instance kiểm tra nhất quán danh tính, quyền trên bản ghi, hiệu lực phiên và giới hạn tần suất. |
| Cách kiểm chứng | Kiểm thử ma trận quyền, xác minh email, TOTP, đổi và thu hồi phiên giữa các instance. Đo chi phí xác thực và đối chiếu OWASP ASVS Level 2 trong phạm vi dự án. |

**Tiêu chí nghiệm thu**

- Mục tiêu là 0 truy cập trái phép. `USER` chỉ thao tác trên vé của mình. `ADMIN` phải qua 2FA khi quản trị và xác thực lại cho thao tác nhạy cảm. Chỉ thay hoặc khôi phục thiết bị theo quy trình được cấp quyền.
- Phải xác minh email trước khi đăng nhập. OTP dùng một lần, mặc định có hiệu lực 10 phút, tối đa 5 lần sai, hai lần gửi cách nhau ít nhất 60 giây. Giới hạn theo IP và tài khoản phải áp dụng xuyên instance.
- Access token có thời hạn ≤ 15 phút. Xoay vòng refresh token và cho phép thu hồi phiên. Thu hồi có hiệu lực trong vài giây, với `USER` chấp nhận tối đa 1 phút. Phiên `USER` kéo dài tối đa 7 ngày. Phiên `ADMIN` kéo dài tối đa 12 giờ và kết thúc sau 30 phút không hoạt động. Giới hạn 5 phiên cho `USER` và 2 phiên cho `ADMIN` là mục tiêu **đang đề xuất**.
- Lưu dạng băm đối với mật khẩu, giá trị đối chiếu OTP và refresh token. Mã hóa nội dung OTP chờ gửi. Ngân sách P95 kiểm tra xác thực mỗi yêu cầu nằm trong khoảng 30–50 ms.

#### ASR-07 · Tính sẵn sàng và chịu lỗi

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-12, FR-14–16, FR-23, BR-10, BR-18 |
| Tình huống | Một instance hoặc dịch vụ phụ trợ dừng hoạt động, nguồn dữ liệu chuẩn gặp lỗi hoặc hệ thống quá tải. |
| Phản hồi mong đợi | Tiếp tục các chức năng còn đủ dữ liệu để xử lý an toàn. Dừng ghi bị ảnh hưởng khi mất nguồn dữ liệu chuẩn và từ chối đặt vé nếu không xác minh được số ghế. |
| Cách kiểm chứng | Đo độ sẵn sàng riêng cho từng chức năng. Mô phỏng mất instance, gián đoạn phụ trợ và dừng tác vụ thu hồi. Ghi thời gian phát hiện, chuyển hướng và xử lý tồn đọng. |

**Tiêu chí nghiệm thu**

- Mục tiêu production cho tìm chuyến và đặt vé là ≥ 99,9% với từng chức năng, mùa lễ ≥ 99,95%. Chức năng `ADMIN` đạt ≥ 99,5%.
- Phát hiện instance hỏng trong ≤ 30 giây và loại khỏi luồng phục vụ trong ≤ 1 phút. Lỗi SMTP, giám sát hoặc cache không làm sai nghiệp vụ chính. Lỗi SMTP không hoàn tác giao dịch đã thành công.
- Khi quá tải, giới hạn thời gian chờ và hướng dẫn thử lại. Khi tác vụ thu hồi ngừng chạy, vẫn từ chối xác nhận vé quá hạn. Phát hiện và cảnh báo trong ≤ 5 phút, xử lý tồn đọng trong ≤ 5 phút sau khi chạy lại.

### 2.5.2. Yêu cầu thứ cấp (Secondary ASRs)

#### ASR-08 · Xử lý bất đồng bộ tin cậy

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-01–03, FR-06, FR-23, BR-03, BR-13 |
| Tình huống | SMTP gián đoạn hoặc backend khởi động lại sau khi đã ghi yêu cầu gửi thư. |
| Phản hồi mong đợi | Ghi bền công việc, tiếp tục sau khi phục hồi, loại OTP hết hạn và cho phép đối soát thư hủy chuyến chưa gửi được. |
| Cách kiểm chứng | Ngắt và khôi phục SMTP, khởi động lại worker, đo tuổi OTP và đối chiếu lịch sử bàn giao theo người nhận. Kiểm tra cả cảnh báo và [gửi bù thủ công](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). |

**Tiêu chí nghiệm thu**

- P95 từ lúc yêu cầu OTP đến lúc bàn giao cho dịch vụ email ≤ 1 phút. Không gửi OTP hết hiệu lực.
- Với thư hủy chuyến, bàn giao ít nhất một lần cho mỗi người nhận. Tỷ lệ trùng ≤ 1%, mỗi người nhận tối đa 2 email cho cùng sự kiện.
- Giữ công việc gửi thư hủy chuyến ít nhất 7 ngày khi SMTP gián đoạn. Phát hiện, cảnh báo và cho phép xử lý thủ công công việc thất bại hẳn.

#### ASR-09 · Khả năng thay đổi và tích hợp

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-18, FR-23, BR-09, BR-12, BR-18 |
| Tình huống | Nhóm thay đổi hạn giữ chỗ, giới hạn ghế, điều kiện hủy hoặc nhà cung cấp thông báo. |
| Phản hồi mong đợi | Giới hạn phạm vi thay đổi, giữ điều kiện đã chốt trên vé cũ và bảo toàn hợp đồng API cho tới khi có kế hoạch chuyển đổi. |
| Cách kiểm chứng | Kiểm tra phụ thuộc module và hợp đồng API, đối chiếu vé cũ và mới trên cùng chuyến. Ghi thời gian và danh sách module bị ảnh hưởng trong một lần thay đổi thực tế. |

**Tiêu chí nghiệm thu**

- Đổi hạn giữ bằng cấu hình. Đổi giới hạn ghế chỉ ảnh hưởng phạm vi nghiệp vụ liên quan. Khi đổi điều kiện hủy, vé cũ giữ nguyên chính sách tại thời điểm giữ ghế.
- Thay nhà cung cấp email không yêu cầu sửa controller hoặc logic đặt vé. Dùng tình huống giả định thêm SMS để kiểm tra khả năng giới hạn thay đổi trong phần thông báo.
- Một thay đổi nhỏ ở một nghiệp vụ cần tối đa 1 ngày để sửa mã, kiểm thử, rà soát và phát hành.

#### ASR-10 · Vòng đời dữ liệu và quyền riêng tư

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-07, FR-17, FR-24–26, BR-05, BR-15, AC-04 |
| Tình huống | Lịch sử vé và nhật ký tăng theo thời gian. Đơn vị vận hành cần tra cứu, đối soát và giải quyết yêu cầu về dữ liệu cá nhân. |
| Phản hồi mong đợi | Duy trì truy cập dữ liệu còn hiệu lực, hạn chế dữ liệu thu thập và bảo vệ nhật ký trong thời hạn lưu. |
| Cách kiểm chứng | Đo truy vấn với dữ liệu giả lập, kiểm tra quyền đọc và xóa, mốc lưu nhật ký, dữ liệu trong log và quyền truy cập bản sao lưu. |

**Tiêu chí nghiệm thu**

- Đo tải với 5 triệu booking. Thiết kế hướng tới 15 triệu booking trong 3 năm mà vẫn đạt SLO cho dữ liệu đang hoạt động.
- Lịch sử vé cá nhân có thể tra cứu trực tuyến ít nhất 12 tháng. Thời hạn lưu booking 5 năm vẫn là đề xuất chưa xác nhận.
- Bảo vệ sự kiện trong [`audit.audit_log`](adr/ADR-006-isolate-audit-schema.md) ít nhất 90 ngày kể từ `occurred_at`. Tự dọn theo lô khi backend chạy. Khi tách role, ứng dụng không có quyền xóa trực tiếp trên bảng.
- Thu thập dữ liệu cá nhân tối thiểu. Không ghi dữ liệu cá nhân thô vào log hoặc công cụ giám sát. Mã hóa bản sao lưu và giới hạn quyền truy cập. Xử lý yêu cầu xóa tài khoản theo chính sách lưu trữ, khiếu nại và đối soát.

#### ASR-11 · Khả năng triển khai

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | AC-01, AC-03, AC-04, AC-05 |
| Tình huống | Nhóm phát hành phiên bản mới, có thể kèm migration, và cần quay lui nếu phát hành thất bại. |
| Phản hồi mong đợi | Đơn giản hóa khởi chạy, duy trì nghiệp vụ chính và cho phép quay lại phiên bản ứng dụng trước. |
| Cách kiểm chứng | Đo thời gian CI, phát hành và quay lui trên môi trường thử. Chạy thử nâng cấp, migration thất bại và phiên bản trước trên schema mới, đối soát dữ liệu và các tác vụ nền. |

**Tiêu chí nghiệm thu**

- Khởi chạy cục bộ bằng một lệnh. CI hoàn thành trong ≤ 15 phút.
- Phát hành thông thường không làm gián đoạn nghiệp vụ chính. Phát hiện lỗi triển khai trong ≤ 5 phút và quay lui trong ≤ 5 phút.
- Schema tương thích với phiên bản ứng dụng ngay trước đó. Migration thất bại không làm mất dữ liệu. Không phát hành theo kế hoạch trong mùa lễ. Thay đổi DB lớn có thể dùng cửa sổ gián đoạn ngắn ngoài cao điểm.

## 2.6. Đánh đổi kiến trúc (Architecture Trade-offs)

Hai quyết định khi mất kết nối cho thấy cách áp dụng thứ tự ưu tiên. Nếu mất kết nối với nơi quyết định số ghế, hệ thống phải dừng nhận đặt vé bị ảnh hưởng. Nếu mất kết nối SMTP, hệ thống vẫn có thể hủy chuyến khi lưu được cả thay đổi nghiệp vụ lẫn công việc gửi thư.

| Đặc tính cần cân bằng | Quyết định cho BusBooking | Chi phí hoặc giới hạn chấp nhận | ASR |
|---|---|---|---|
| Data integrity và Responsiveness | Kiểm tra tồn ghế và ghi vé trong cùng giao dịch. Giới hạn số yêu cầu đi vào giao dịch. | Có thể phải chờ hoặc thử lại khi nhiều người tranh ghế. | ASR-01, ASR-03 |
| Data integrity và Availability | Từ chối ghi khi không xác minh được ghế. | Tạm ngừng bán trên phần dữ liệu bị ảnh hưởng. | ASR-01, ASR-02, ASR-07 |
| Scalability và Simplicity | Tăng số bản sao của toàn backend trước khi cân nhắc tách dịch vụ. | Mỗi bản sao chạy đủ các module. Tăng số bản sao vẫn có thể làm tăng tranh chấp trên cùng chuyến. | ASR-03, ASR-05, ASR-11 |
| Security và Responsiveness | Kiểm tra quyền, phiên và điều kiện 2FA trên yêu cầu được bảo vệ. | Cần đo và kiểm soát chi phí xác thực trên đường xử lý yêu cầu. | ASR-04, ASR-06 |
| Modularity và Simplicity | Tách trách nhiệm bằng hợp đồng và kiểm thử phụ thuộc trong cùng một ứng dụng. | Nhóm phải duy trì các hợp đồng và phát hành chung. | ASR-09, ASR-11 |
| Fault tolerance và Simplicity | Ghi yêu cầu gửi thư trong giao dịch, chuyển thư qua SMTP sau khi giao dịch thành công. | Cần quản lý hàng đợi, phát hiện lỗi, đối soát và xử lý khả năng gửi trùng. | ASR-07, ASR-08 |

[ADR-001](adr/ADR-001-adopt-modular-monolith.md#các-phương-án) so sánh Modular Monolith, Service-Based và Space-Based trên cơ sở các ưu tiên này. [Chương 03](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture) mô tả cách triển khai phương án đã chọn.

## 2.7. Truy vết yêu cầu (Requirements Traceability)

Mỗi dòng nối [nhu cầu nghiệp vụ](01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements) với một ASR và các quyết định liên quan. Đặc tính đầu tiên là đặc tính chính theo [mục 1.3.3](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements). Các đặc tính tiếp theo giải thích tác động liên quan. Chọn mã ASR để xem tiêu chí và phương pháp đo.

| Nhu cầu nghiệp vụ | Đặc tính | ASR | Quyết định liên quan |
|---|---|---|---|
| BReq-02, BReq-03, BReq-05, BReq-06 | Data integrity | [ASR-01](#asr-01--tính-đúng-đắn-của-giao-dịch) | [ADR-004](adr/ADR-004-store-trip-seat-capacity.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) |
| BReq-03, BReq-06 | Data integrity, Fault tolerance | [ASR-02](#asr-02--độ-bền-và-khôi-phục-dữ-liệu) | [ADR-010](adr/ADR-010-use-module-owned-migrations.md) |
| BReq-04 | Responsiveness, Scalability | [ASR-03](#asr-03--xử-lý-chuyến-nóng) | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) |
| BReq-01, BReq-02, BReq-04, BReq-08 | Responsiveness | [ASR-04](#asr-04--hiệu-năng-và-độ-mới-dữ-liệu) | [ADR-002](adr/ADR-002-compose-trip-read-models.md), [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md) |
| BReq-04 | Scalability | [ASR-05](#asr-05--khả-năng-mở-rộng) | [ADR-001](adr/ADR-001-adopt-modular-monolith.md) |
| BReq-07, BReq-08 | Security | [ASR-06](#asr-06--an-ninh-và-kiểm-soát-truy-cập) | [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md), [ADR-009](adr/ADR-009-use-two-phase-authentication.md), [ADR-011](adr/ADR-011-secure-browser-sessions.md) |
| BReq-01, BReq-04, BReq-09 | Fault tolerance | [ASR-07](#asr-07--tính-sẵn-sàng-và-chịu-lỗi) | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |
| BReq-06, BReq-09 | Fault tolerance | [ASR-08](#asr-08--xử-lý-bất-đồng-bộ-tin-cậy) | [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |
| BReq-02, BReq-05, BReq-06, BReq-09 | Modularity, Simplicity | [ASR-09](#asr-09--khả-năng-thay-đổi-và-tích-hợp) | [ADR-001](adr/ADR-001-adopt-modular-monolith.md), [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md), [ADR-004](adr/ADR-004-store-trip-seat-capacity.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md) |
| BReq-07, BReq-08 | Security, Data integrity | [ASR-10](#asr-10--vòng-đời-dữ-liệu-và-quyền-riêng-tư) | [ADR-006](adr/ADR-006-isolate-audit-schema.md), [ADR-010](adr/ADR-010-use-module-owned-migrations.md) |
| BReq-04 | Simplicity, Fault tolerance | [ASR-11](#asr-11--khả-năng-triển-khai) | [ADR-010](adr/ADR-010-use-module-owned-migrations.md) |

**Ví dụ truy vết.** BReq-04 yêu cầu duy trì bán vé lúc cao điểm. [ASR-03](#asr-03--xử-lý-chuyến-nóng) quy định mức tăng P95 cho chuyến thường. LC-16 kiểm soát tải, LC-17 cấp ghế và LC-18 quản lý giữ chỗ. [Phép đo trên chuyến nóng](08-verification-and-validation.md#tranh-ghế-sau-khi-sửa-p1) kiểm tra cả tính đúng đắn lẫn độ trễ.

[Danh sách 27 Logical Components](03-system-architecture.md#321-thành-phần-logic-logical-components) ghi các ASR chi phối từng thành phần. ASR-11 áp dụng chung cho cả 9 module vì chúng được đóng gói và phát hành cùng nhau. [Ma trận kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi nhận kết quả và giới hạn của từng phép đo.

**Đọc tiếp** · [Mục lục](README.md) · [ADR-001 · Lựa chọn kiểu kiến trúc](adr/ADR-001-adopt-modular-monolith.md) · [Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture)
