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
| Availability | Theo dõi theo chức năng. Các tỷ lệ sẵn sàng trong ASR-07 chỉ là đề xuất cho production. Fault tolerance mô tả cách hệ thống tiếp tục phục vụ khi có lỗi. |
| Reliability | Đối soát ghế và vé, diễn tập khôi phục và kiểm tra khả năng gửi bù theo ASR-01, ASR-02 và ASR-08. |
| Elasticity | AC-05 chưa yêu cầu tự động co giãn. ASR-05 đo mức tăng thông lượng khi bổ sung tài nguyên. |
| Maintainability | Dùng phạm vi thay đổi nghiệp vụ trong ASR-09 để đánh giá lợi ích của Modularity. |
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

| Phân loại | Căn cứ và cách đánh giá |
|---|---|
| Nghiệp vụ | Kết quả bắt buộc theo BReq, FR và BR ở chương 01. Một vi phạm toàn vẹn dữ liệu làm thất bại phép thử. |
| Kiến trúc | Điều kiện bắt buộc trong phạm vi Phase 2, kiểm tra bằng hợp đồng, ranh giới module và tình huống lỗi. |
| SLO | Mục tiêu kỹ thuật theo thao tác và mức tải. [Bộ kiểm tải](../load-tests/ACCEPTANCE.md#các-mức-tải-phase-2) dùng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và lỗi ngoài dự kiến ≤ 0,1%. Đây là ngưỡng nội bộ. |
| Giả định kiểm thử | [Tải, dữ liệu và môi trường](01-overview-and-requirements.md#141-điều-kiện-vận-hành) dùng để tái hiện phép đo. |
| Theo dõi và đề xuất | Chỉ số chẩn đoán, ngân sách kỹ thuật thử nghiệm và mục tiêu tương lai. Báo cáo riêng, không dùng để đánh trượt ASR. |

P95 và P99 lần lượt là phân vị 95 và 99 của thời gian phản hồi. Ghi riêng kết quả lần đầu và sau thử lại. Tách hết ghế, từ chối có kiểm soát và lỗi kỹ thuật. [Ma trận kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi phạm vi đã đo và phần còn thiếu.

### 2.5.1. Yêu cầu chính (Primary ASRs)

#### ASR-01 · Tính đúng đắn của giao dịch

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14–18, FR-23–24, BR-09–13, BR-16–18 |
| Tình huống | Chủ vé, `ADMIN` và tác vụ nền cùng thao tác trên một chuyến. Một yêu cầu có thể bị gửi lại hoặc gặp lỗi giữa giao dịch. |
| Phản hồi mong đợi | Kiểm tra điều kiện đặt trên dữ liệu chuẩn. Cập nhật vé, số ghế và khóa chống trùng trong cùng giao dịch. Chốt giá và điều kiện hủy trên từng vé. |
| Cách kiểm chứng | Cho nhiều tài khoản tranh ghế cuối, gửi lại yêu cầu, gây lỗi giữa giao dịch và chạy đồng thời xác nhận, hủy, thu hồi. Đối soát tồn ghế, khóa chống trùng, trạng thái vé và lịch xe sau từng đợt. |
| Nghiệp vụ | Chỉ giữ trên chuyến `SCHEDULED` chưa khởi hành. Giữ đủ số ghế hoặc từ chối toàn bộ. Tổng ghế `HELD` và `CONFIRMED` của mỗi tài khoản trên một chuyến mặc định tối đa 10. |
| Nghiệp vụ | Trong 24 giờ, cùng tài khoản, `Idempotency-Key` và nội dung đã chuẩn hóa trả về vé gốc. Từ chối cùng khóa với nội dung khác. Chốt giá và điều kiện hủy khi giữ ghế. |
| Nghiệp vụ | `HELD` chỉ chuyển sang `CONFIRMED`, `CANCELLED` hoặc `EXPIRED`. Hạn giữ mặc định 10 phút. Chỉ xác nhận trước hạn và trước giờ đi, kể cả khi tác vụ nền chưa chạy. Trả ghế hết hạn đúng một lần. |
| Nghiệp vụ | Khi hủy từng vé hợp lệ, `CONFIRMED` chuyển sang `CANCELLED`. USER chỉ tự hủy khi thời gian còn lại lớn hơn mốc đã chốt, mặc định 30 phút. ADMIN có thể bỏ qua mốc này. Cả hai phải tuân thủ BR-12. |
| Nghiệp vụ | Khi hủy chuyến, hủy các vé đang giữ, chuyển vé đã xác nhận sang `REFUND_PENDING` rồi sang `REFUNDED` khi ghi nhận hoàn tiền. Tuân thủ BR-17 về lịch, tuyến, giờ và sức chứa xe thay thế. |
| Kiến trúc | **0 vi phạm**. Ghế trống bằng sức chứa trừ tổng ghế `HELD` và `CONFIRMED`, luôn từ 0 đến sức chứa. Tạo vé, trừ ghế và ghi khóa chống trùng phải nguyên tử. Hủy chuyến, cập nhật các vé và trả ghế cùng thành công hoặc cùng hoàn tác. |
| Theo dõi | Đo từ lúc hết hạn đến khi trả ghế, mục tiêu kỹ thuật ≤ 1 phút khi tác vụ nền hoạt động. |

#### ASR-02 · Độ bền và khôi phục dữ liệu

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-16, FR-23, BR-10, BR-13 |
| Tình huống | Một instance API dừng, PostgreSQL khởi động lại hoặc mất toàn bộ máy chủ dữ liệu. |
| Phản hồi mong đợi | Ghi bền giao dịch trước khi báo thành công. Khôi phục về trạng thái nhất quán và tạm dừng bán nếu còn phải đối soát. |
| Cách kiểm chứng | Diễn tập từng loại sự cố trên môi trường riêng. So sánh các vé đã báo thành công với dữ liệu khôi phục, đo khoảng dữ liệu bị mất và thời gian đến khi hệ thống phục vụ lại. |
| Kiến trúc | Khi mất một instance API hoặc PostgreSQL khởi động lại với bộ lưu trữ còn nguyên, không mất giao dịch đã ghi bền (RPO = 0), không có giao dịch dở dang. Đối soát trước khi mở bán lại. |
| Đề xuất | Khi mất máy chủ DB, xem xét RPO ≤ 1 phút cho vé, ≤ 5 phút cho dữ liệu khác và RTO ≤ 1 giờ sau khi xây dựng và diễn tập phương án sao lưu, phục hồi. |

#### ASR-03 · Xử lý chuyến nóng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-15, BR-09, BR-10, BR-16 |
| Tình huống | Hàng trăm người tranh số ghế hữu hạn trên một chuyến trong khi người khác đặt các chuyến thường. |
| Phản hồi mong đợi | Giới hạn thời gian chờ, phân biệt hết ghế với tạm quá tải, hướng dẫn thử lại và duy trì khả năng đặt chuyến khác. |
| Cách kiểm chứng | Đo theo cặp, giữ cố định tải chuyến thường rồi thêm chuyến nóng. Tính mức tăng P95 bằng `(P95 chạy cùng / P95 chạy riêng − 1) × 100%`. Đối soát ghế và báo cáo riêng phản hồi đầu, kết quả sau thử lại và lỗi kỹ thuật. |
| Nghiệp vụ | Không vi phạm ASR-01. Phân biệt hết ghế với tạm quá tải, hướng dẫn thử lại và tiếp tục phục vụ chuyến khác. |
| Kiến trúc | Giới hạn thời gian chờ. Đối soát đủ phản hồi và khớp từng vé với tài khoản, chuyến, khóa chống trùng của yêu cầu gốc. Trong đợt chỉ giữ từng ghế, không hủy hay hết hạn, nếu có phản hồi hết ghế thì tồn cuối đợt phải bằng 0. |
| SLO | P95 giữ ghế chuyến thường ≤ 500 ms khi chạy riêng và khi chạy cùng chuyến nóng. Áp dụng SLO lỗi của ASR-04. |
| Giả định kiểm thử | 160 yêu cầu cho 40 ghế, 20 yêu cầu hợp lệ trên 20 chuyến khác còn chỗ. Các lượt thường phải giữ được ghế. Thử lại tối đa một lần theo hướng dẫn của API. |
| Theo dõi | Ghi mức tăng P95 theo cặp, P99 nóng gồm thời gian thử lại, thời gian giữ đủ ghế và tỷ lệ từ chối theo từng mức tải. Mốc tăng 20% và P99 nóng 2 giây chỉ dùng để so sánh. Ghi riêng đợt chưa giữ đủ ghế. |

#### ASR-04 · Hiệu năng và độ mới dữ liệu

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-04, FR-11–18, FR-26, BR-09, BR-11 |
| Tình huống | Người dùng tìm chuyến, đặt vé và xem lại vé ở các mức tải giả định. |
| Phản hồi mong đợi | Trả kết quả đúng hạn, giới hạn độ trễ hiển thị và cho phép đọc ngay vé vừa đặt. Khi giữ hoặc xác nhận ghế, luôn kiểm tra nguồn dữ liệu chuẩn. |
| Cách kiểm chứng | Đo riêng từng thao tác ở từng mức tải. So sánh thời điểm ghi thành công với thời điểm dữ liệu mới xuất hiện trên API tra cứu, lịch sử và dashboard. |
| Nghiệp vụ | Đọc được vé vừa ghi. Khi giữ và xác nhận vé, kiểm tra trạng thái trên nguồn dữ liệu chuẩn. |
| SLO | P95 tìm chuyến, xem chi tiết và địa điểm ≤ 300 ms. P95 giữ chỗ chuyến thường, xác nhận, hủy và đăng nhập ≤ 500 ms. Lỗi ngoài dự kiến ≤ 0,1%. Vi phạm hợp đồng hoặc dữ liệu làm phép thử thất bại. |
| Giả định kiểm thử | Normal, High và Peak lần lượt ở 50/1, 200/10 và 500/10 lượt đọc/giữ ghế mỗi giây. Báo cáo tải gửi, số lượt hoàn tất và độ trễ riêng cho từng cửa sổ khởi động và ổn định. Tăng dần tải trong Stress Test. |
| Theo dõi | P99 từng thao tác. Ngân sách độ trễ hiển thị dự kiến cho tồn ghế là 30 giây ở Normal và 60 giây ở High, Peak. Giá và thống kê ADMIN tối đa 60 giây, trạng thái chuyến hủy tối đa 30 giây. |

#### ASR-05 · Khả năng mở rộng

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-12, FR-14, FR-15, AC-03, AC-05 |
| Tình huống | Tăng số instance API khi nhu cầu tra cứu và giữ chỗ tăng. |
| Phản hồi mong đợi | Tăng năng lực bằng cách thêm tài nguyên. Yêu cầu có thể đến bất kỳ instance nào mà không phải đổi logic nghiệp vụ. |
| Cách kiểm chứng | Giữ cố định dữ liệu, tài nguyên mỗi instance, cơ sở dữ liệu và tỷ lệ đọc/ghi. So sánh thông lượng duy trì đạt SLO ở 1, 2 và 3 instance, theo dõi mức bão hòa DB và đo thêm ASR-03. |
| Kiến trúc | Các instance xử lý nhất quán cùng một phiên và cùng một yêu cầu gửi lại. Không phụ thuộc vào trạng thái phiên cục bộ hay định tuyến cố định theo người dùng. |
| Giả định kiểm thử | So sánh 1, 2 và 3 JVM với tải rải đều. Tìm thông lượng duy trì cao nhất còn đạt ASR-04 cho từng cấu hình. Kiểm tra riêng tranh ghế theo ASR-03. |
| Theo dõi | Báo cáo thông lượng, P95, CPU, bộ nhớ, mức bão hòa DB và hiệu suất mở rộng `T(n) / (n × T(1))` với `T` là thông lượng đạt SLO. Không ấn định hệ số tăng tối thiểu. |

#### ASR-06 · An ninh và kiểm soát truy cập

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-01–10, FR-17, FR-18, FR-24, FR-25, BR-01–05, BR-19 |
| Tình huống | Người dùng đăng nhập, đổi thiết bị, thu hồi phiên hoặc truy cập tài nguyên được bảo vệ qua nhiều instance. |
| Phản hồi mong đợi | Mọi instance kiểm tra nhất quán danh tính, quyền trên bản ghi, hiệu lực phiên và giới hạn tần suất. |
| Cách kiểm chứng | Kiểm thử ma trận quyền, xác minh email, TOTP, đổi và thu hồi phiên giữa các instance. Đo chi phí xác thực và đối chiếu OWASP ASVS Level 2 trong phạm vi dự án. |
| Nghiệp vụ | Chỉ tài khoản hợp lệ đã xác minh email mới được đăng nhập. Kiểm tra quyền trên từng vé. ADMIN phải hoàn tất 2FA, xác thực lại khi cần và đổi hoặc khôi phục thiết bị theo FR-10. Thu hồi mọi phiên theo BR-19. |
| Nghiệp vụ | OTP dùng một lần theo BR-03, mặc định 10 phút, tối đa 5 lần sai, gửi lại cách nhau ít nhất 60 giây. |
| Kiến trúc | Băm mật khẩu, giá trị đối chiếu OTP và refresh token. Mã hóa OTP chờ gửi. Xoay refresh token và kiểm tra hiệu lực phiên trên mọi instance. Access token mặc định 15 phút. Phiên `USER` tối đa 7 ngày; phiên `ADMIN` tối đa 12 giờ và kết thúc sau 30 phút không làm mới. Chia sẻ bộ đếm giới hạn IP và tài khoản khi chạy nhiều instance theo [cấu hình Redis](07-deployment-and-operations.md). |
| Theo dõi | Đo P95 xác thực để phân tích độ trễ toàn luồng. Phạm vi hiện tại không giới hạn số phiên đồng thời theo vai trò. |

#### ASR-07 · Tính sẵn sàng và chịu lỗi

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-12, FR-14–16, FR-23, BR-10, BR-18 |
| Tình huống | Một instance hoặc dịch vụ phụ trợ dừng hoạt động, nguồn dữ liệu chuẩn gặp lỗi hoặc hệ thống quá tải. |
| Phản hồi mong đợi | Tiếp tục các chức năng còn đủ dữ liệu để xử lý an toàn. Dừng ghi bị ảnh hưởng khi mất nguồn dữ liệu chuẩn và từ chối đặt vé nếu không xác minh được số ghế. |
| Cách kiểm chứng | Đo độ sẵn sàng riêng cho từng chức năng. Mô phỏng mất instance, gián đoạn phụ trợ và dừng tác vụ thu hồi. Ghi thời gian phát hiện, chuyển hướng và xử lý tồn đọng. |
| Nghiệp vụ | Từ chối xác nhận khi vé đã hết hạn dù tác vụ thu hồi dừng. Tạm dừng bán khi không xác minh được tồn ghế. |
| Kiến trúc | Lỗi SMTP, giám sát hoặc cache không làm sai giao dịch. Tiếp tục phục vụ phần còn đủ dữ liệu an toàn. Giới hạn chờ, hướng dẫn thử lại và xử lý tồn đọng khi phục hồi. |
| Theo dõi | Đo thời gian phát hiện instance hỏng, loại khỏi luồng phục vụ, cảnh báo tác vụ dừng và giải phóng tồn đọng. |
| Đề xuất | Sau khi xác định cửa sổ quan sát và cách tính ở production, xem xét mức sẵn sàng của từng chức năng tìm chuyến và đặt vé 99,9%, mùa lễ 99,95%, ADMIN 99,5%. |

### 2.5.2. Yêu cầu thứ cấp (Secondary ASRs)

#### ASR-08 · Xử lý bất đồng bộ tin cậy

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-01–03, FR-06, FR-23, BR-03, BR-13 |
| Tình huống | SMTP gián đoạn hoặc backend khởi động lại sau khi đã ghi yêu cầu gửi thư. |
| Phản hồi mong đợi | Ghi bền công việc, tiếp tục sau khi phục hồi, loại OTP hết hạn và cho phép đối soát thư hủy chuyến chưa gửi được. |
| Cách kiểm chứng | Ngắt và khôi phục SMTP, khởi động lại worker, đo tuổi OTP và đối chiếu lịch sử bàn giao theo người nhận. Kiểm tra cả cảnh báo và [gửi bù thủ công](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). |
| Nghiệp vụ | Loại OTP hết hạn hoặc bị thay thế. Xếp thông báo hủy chuyến cho từng vé chờ hoàn tiền. |
| Kiến trúc | [Transactional Outbox](adr/ADR-005-use-transactional-email-outbox.md) ghi cùng giao dịch, tiếp tục sau restart và thử lại khi có thể. Giữ công việc gửi thư hủy chuyến ít nhất 7 ngày khi SMTP gián đoạn. Cảnh báo, đối soát và gửi bù nếu cần. Khi mất xác nhận SMTP, dừng gửi tự động để kiểm tra. |
| SLO | Khi SMTP hoạt động, P95 từ yêu cầu OTP đến lúc SMTP chấp nhận ≤ 1 phút. Đo riêng thời gian phục hồi và thời gian tới hộp thư nếu có. |
| Theo dõi | Tỷ lệ gửi trùng, tác vụ chờ xử lý và tác vụ chưa rõ kết quả. Phân biệt thư được SMTP chấp nhận với thư đã tới hộp thư. |

#### ASR-09 · Khả năng thay đổi và tích hợp

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-14, FR-18, FR-23, BR-09, BR-12, BR-18 |
| Tình huống | Nhóm thay đổi hạn giữ chỗ, giới hạn ghế, điều kiện hủy hoặc nhà cung cấp thông báo. |
| Phản hồi mong đợi | Giới hạn phạm vi thay đổi, giữ điều kiện đã chốt trên vé cũ và bảo toàn hợp đồng API cho tới khi có kế hoạch chuyển đổi. |
| Cách kiểm chứng | Kiểm tra phụ thuộc module và hợp đồng API, đối chiếu vé cũ và mới trên cùng chuyến. Ghi thời gian và danh sách module bị ảnh hưởng trong một lần thay đổi thực tế. |
| Nghiệp vụ | Khi đổi chính sách hủy, vé cũ giữ nguyên điều kiện đã chốt. |
| Kiến trúc | Đổi hạn giữ qua cấu hình. Thay đổi giới hạn ghế trong phạm vi nghiệp vụ liên quan. Đổi nhà cung cấp email không sửa controller hay logic đặt vé. Kiểm tra tương thích API và ranh giới module. |
| Giả định kiểm thử | Dùng tình huống thêm SMS để đánh giá mức độ phụ thuộc. |
| Theo dõi | Ghi module, hợp đồng và kiểm thử phải thay đổi. Thời gian phát hành dùng để tham khảo. |

#### ASR-10 · Vòng đời dữ liệu và quyền riêng tư

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | FR-07, FR-17, FR-24–26, BR-05, BR-15, AC-04 |
| Tình huống | Lịch sử vé và nhật ký tăng theo thời gian. Đơn vị vận hành cần tra cứu, đối soát và giải quyết yêu cầu về dữ liệu cá nhân. |
| Phản hồi mong đợi | Duy trì truy cập dữ liệu còn hiệu lực, hạn chế dữ liệu thu thập và bảo vệ nhật ký trong thời hạn lưu. |
| Cách kiểm chứng | Đo truy vấn với dữ liệu giả lập, kiểm tra quyền đọc và xóa, mốc lưu nhật ký, dữ liệu trong log và quyền truy cập bản sao lưu. |
| Nghiệp vụ | Cho phép tra cứu lịch sử vé đúng quyền và ghi nhật ký theo BR-15. |
| Kiến trúc | Bảo vệ [nhật ký kiểm toán](adr/ADR-006-isolate-audit-schema.md) ít nhất 90 ngày từ `occurred_at`. Dọn theo lô và giới hạn quyền xóa. Giảm dữ liệu cá nhân thu thập, loại dữ liệu thô khỏi log kỹ thuật và giám sát. Mã hóa và kiểm soát truy cập bản sao lưu. |
| Giả định kiểm thử | 5 triệu booking là bộ dữ liệu thử quy mô lớn tùy chọn. |
| Đề xuất | Cần xác nhận thời gian tra cứu trực tuyến 12 tháng, lưu booking 5 năm và chính sách xóa dữ liệu tài khoản trước khi áp dụng. |

#### ASR-11 · Khả năng triển khai

| Thuộc tính | Nội dung |
|---|---|
| Yêu cầu liên quan | AC-01, AC-03, AC-04, AC-05 |
| Tình huống | Nhóm phát hành phiên bản mới, có thể kèm migration, và cần quay lui nếu phát hành thất bại. |
| Phản hồi mong đợi | Đơn giản hóa khởi chạy, duy trì nghiệp vụ chính và cho phép quay lại phiên bản ứng dụng trước. |
| Cách kiểm chứng | Đo thời gian CI, phát hành và quay lui trên môi trường thử. Chạy thử nâng cấp, migration thất bại và phiên bản trước trên schema mới, đối soát dữ liệu và các tác vụ nền. |
| Kiến trúc | Sau khi cấu hình, khởi chạy local bằng một lệnh Docker Compose. Chạy CI tự động và chỉ tự triển khai từ `dev` khi CI thành công. Kiểm tra kết nối và quyền DB trước Flyway. Migration lỗi không làm mất dữ liệu. |
| Kiến trúc | Chuẩn bị và thử phương án quay lui gồm phiên bản ứng dụng, tính tương thích schema, dữ liệu và tác vụ nền. |
| Theo dõi | Đo thời gian CI, phát hiện lỗi và quay lui. Các mốc tham khảo lần lượt là 15, 5 và 5 phút. |
| Đề xuất | Triển khai không gián đoạn cần được kiểm chứng riêng. Lịch tránh phát hành vào mùa lễ thuộc chính sách vận hành. |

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

**Ví dụ truy vết** · BReq-04 yêu cầu duy trì bán vé lúc cao điểm. [ASR-03](#asr-03--xử-lý-chuyến-nóng) giữ giới hạn P95 chuyến thường ở 500 ms và theo dõi mức tăng so với đối chứng. LC-16 kiểm soát tải, LC-17 cấp ghế và LC-18 quản lý giữ chỗ. [Phép đo trên chuyến nóng](08-verification-and-validation.md#kiểm-tải-ab-sau-khi-sửa-bộ-chấm-asr-03) kiểm tra cả tính đúng đắn lẫn độ trễ.

[Danh sách 27 Logical Components](03-system-architecture.md#321-thành-phần-logic-logical-components) ghi các ASR chi phối từng thành phần. ASR-11 áp dụng chung cho cả 9 module vì chúng được đóng gói và phát hành cùng nhau. [Ma trận kiểm chứng](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi nhận kết quả và giới hạn của từng phép đo.

**Đọc tiếp** · [Mục lục](README.md) · [ADR-001 · Lựa chọn kiểu kiến trúc](adr/ADR-001-adopt-modular-monolith.md) · [Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture)
