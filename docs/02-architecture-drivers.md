# 2. Các yếu tố chi phối kiến trúc (Architecture Drivers)

- [2.1. Ba động lực thiết kế](#21-ba-động-lực-thiết-kế-design-drivers)
- [2.2. Đặc tính kiến trúc](#22-đặc-tính-kiến-trúc-architecture-characteristics)
- [2.3. Ràng buộc kiến trúc](#23-ràng-buộc-kiến-trúc-architecture-constraints)
- [2.4. Yêu cầu có ý nghĩa kiến trúc](#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements)
- [2.5. Đánh đổi kiến trúc](#25-đánh-đổi-kiến-trúc-architecture-trade-offs)

## 2.1. Ba động lực thiết kế (Design Drivers)

Từ [yêu cầu nghiệp vụ](01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements), nhóm xác định ba vấn đề chi phối thiết kế Phase 2.

| Động lực | Mục tiêu Phase 2 | ASR chính |
|---|---|---|
| Tranh ghế trên chuyến nóng (Hotspot Booking) | Không bán vượt ghế và vẫn phục vụ chuyến thường khi nhiều người tranh ghế cuối. | ASR-01, ASR-02 |
| Xử lý tải đỉnh (Peak Load Handling) | Kiểm soát độ trễ khi tải tăng và phục hồi sau đỉnh tải. | ASR-03, ASR-05 |
| Phát triển kiến trúc (Architecture Evolution) | Thay đổi từng miền nghiệp vụ trong một backend phát hành chung. | ASR-07 |

## 2.2. Đặc tính kiến trúc (Architecture Characteristics)

**Data integrity** là điều kiện bắt buộc. Nhóm dùng năm đặc tính còn lại để so sánh các phương án đáp ứng điều kiện này.

| Đặc tính | Ưu tiên | Phase 1 | Trọng tâm Phase 2 |
|---|---|:---:|---|
| Tính toàn vẹn dữ liệu (Data integrity) | Rất cao | 4/5 | Giữ giao dịch cục bộ, chống đặt trùng và trả ghế hết hạn đúng một lần. |
| Khả năng đáp ứng (Responsiveness) | Rất cao | 3/5 | Giữ độ trễ chuyến thường trong ngưỡng khi nhiều người tranh ghế trên chuyến khác. |
| Khả năng mở rộng (Scalability) | Rất cao | 1/5 | Tăng riêng số người dùng, tốc độ giao dịch và lượng dữ liệu trên cùng cấu hình. |
| Tính module (Modularity) | Rất cao | 1/5 | Phân chia theo miền nghiệp vụ và tự động kiểm tra ranh giới module. |
| Khả năng chịu lỗi (Fault tolerance) | Cao | 1/5 | Duy trì các chức năng an toàn khi mất một instance hoặc gián đoạn SMTP. |
| Tính đơn giản (Simplicity) | Cao | 5/5 | Duy trì một đơn vị triển khai backend. |

Điểm Phase 1 phản ánh mức hỗ trợ của Layered Monolith theo *Fundamentals of Software Architecture* (ấn bản 2, hình 10-6). Riêng Data integrity do nhóm đánh giá từ [luồng đặt vé gốc](https://github.com/BuiHuy16/Bus-booking-system/blob/fd6b5f3026412d2359d70bfad681fc0773c8bcae/docs/03-system-architecture.md#35-luồng-xử-lý-nghiệp-vụ-điển-hình).

[Security](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) là yêu cầu phi chức năng bắt buộc với mọi phương án, kiểm chứng qua ASR-04 và ASR-08.

## 2.3. Ràng buộc kiến trúc (Architecture Constraints)

| Mã | Phạm vi | Ràng buộc |
|---|---|---|
| AC-01 | Công nghệ | Java 21, Spring Boot, Maven, PostgreSQL, REST/JSON, OpenAPI và Docker. Redis tùy chọn. Dùng phần mềm miễn phí hoặc mã nguồn mở. |
| AC-02 | Nghiệp vụ | Đặt theo số lượng ghế, dùng VND và giờ `Asia/Ho_Chi_Minh`. Chỉ lưu vai trò `USER`, `ADMIN`. Cấp quyền ADMIN, thu tiền và hoàn tiền ngoài ứng dụng. |
| AC-03 | Hạ tầng | Kiểm tra chức năng trên gói miễn phí. Demo trên một máy, mục tiêu 1 vCPU, 2 GB RAM, 10 GB đĩa. Kiểm tải riêng trên cấu hình cố định. |
| AC-04 | Dữ liệu | PostgreSQL quyết định tồn ghế và vé. Cache chỉ để hiển thị. Quản lý schema bằng migration, lưu tiền chính xác và dùng dữ liệu thử nghiệm giả lập hoặc ẩn danh. |
| AC-05 | Ngoài phạm vi | Triển khai độc lập từng miền, đa vùng, tự động co giãn, đồng bộ ghế với quầy vé và FIFO tuyệt đối. |
| AC-06 | Nhiều instance | Thu hồi phiên, giới hạn tần suất và xử lý yêu cầu gửi lại phải nhất quán giữa các instance, không phụ thuộc định tuyến cố định. |

AC-06 kiểm tra tính nhất quán giữa các instance. [S8](../load-tests/RESULTS.md#s8--khả-năng-mở-rộng) đo khả năng mở rộng của ứng dụng trên một JVM.

## 2.4. Yêu cầu có ý nghĩa kiến trúc (Architecturally Significant Requirements)

Mỗi ASR liên kết với các [yêu cầu và quy tắc nghiệp vụ](01-overview-and-requirements.md) cùng ràng buộc áp dụng. [Chương 08](08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) trình bày 30 tiêu chí nghiệm thu và bằng chứng.

| Mã | Yêu cầu | Điều kiện cần đạt | Mã liên quan |
|---|---|---|---|
| <a id="asr-01--tính-toàn-vẹn-giao-dịch"></a>`ASR-01` | Tính toàn vẹn giao dịch | Ghi vé, tồn ghế và khóa chống trùng trong cùng giao dịch. Gửi lại cùng yêu cầu hợp lệ trong 24 giờ trả về vé gốc. Không bán vượt ghế, không mất vé đã ghi bền. Chỉ trả ghế một lần khi hủy hoặc hết hạn. | BReq-02, BReq-03, BReq-05, BReq-06<br>FR-14–18, FR-23–24, BR-09–13, BR-16–18<br>AC-04 |
| <a id="asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng"></a>`ASR-02` | Cô lập ảnh hưởng của chuyến nóng | Sau 30 giây tải Normal, cả 3 cặp đo phải giữ đủ 20/20 ghế thường và đạt SLO của ASR-03 khi chạy riêng và khi có 160 yêu cầu tranh 40 ghế. | BReq-04<br>FR-14, FR-15, BR-09, BR-10, BR-16 |
| <a id="asr-03--khả-năng-đáp-ứng-và-mở-rộng"></a>`ASR-03` | Khả năng đáp ứng và mở rộng | P95 tra cứu ≤ 300 ms. P95 giữ ghế chuyến thường, xác nhận, hủy vé và đăng nhập ≤ 500 ms. Lỗi ngoài dự kiến ≤ 0,1% theo từng thao tác. Dữ liệu và hợp đồng API phải đúng. | BReq-01, BReq-02, BReq-04, BReq-08<br>FR-04, FR-11–18, FR-26, BR-09, BR-11<br>AC-04 |
| <a id="asr-04--xác-thực-và-kiểm-soát-truy-cập"></a>`ASR-04` | Xác thực và kiểm soát truy cập | Kiểm tra trạng thái xác minh email, quyền trên từng bản ghi và 2FA của `ADMIN`. Từ chối phiên đã thu hồi, OTP đã dùng và refresh token đã xoay trên mọi instance. | BReq-07, BReq-08<br>FR-01–10, FR-17–18, FR-24–25, BR-01–05, BR-19<br>AC-06 |
| <a id="asr-05--khả-năng-chịu-lỗi-và-phục-hồi"></a>`ASR-05` | Khả năng chịu lỗi và phục hồi | Dừng bán khi không xác minh được tồn ghế. Đối soát trước khi mở lại. Từ lúc hạ tải, có tối đa 30 giây để đạt SLO liên tục 5 giây, sau đó duy trì P95 đạt chuẩn ở tải nền. | BReq-01, BReq-03, BReq-04, BReq-06, BReq-09<br>FR-12, FR-14–16, FR-23, BR-10, BR-13<br>AC-03–04 |
| <a id="asr-06--độ-tin-cậy-của-thông-báo"></a>`ASR-06` | Độ tin cậy của thông báo | Lưu tác vụ gửi thư cùng giao dịch. P95 từ yêu cầu OTP đến khi SMTP chấp nhận ≤ 1 phút khi SMTP hoạt động. Giữ tác vụ báo hủy chuyến ít nhất 7 ngày khi SMTP lỗi. | BReq-06, BReq-09<br>FR-01–03, FR-06, FR-23, BR-03, BR-13 |
| <a id="asr-07--khả-năng-thay-đổi-và-tích-hợp"></a>`ASR-07` | Khả năng thay đổi và tích hợp | Đổi hạn giữ qua cấu hình, thay nhà cung cấp email mà không sửa controller hay logic đặt vé. Bảo toàn điều kiện vé cũ, hợp đồng API và ranh giới module. | BReq-02, BReq-05, BReq-06, BReq-09<br>FR-14, FR-18, FR-23, BR-09, BR-12, BR-18<br>AC-01, AC-04–05 |
| <a id="asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu"></a>`ASR-08` | Khả năng kiểm toán và bảo vệ dữ liệu | Truy vết tác nhân, thời điểm và kết quả theo BR-15. Bảo vệ dữ liệu cá nhân và bản sao lưu. Không xóa nhật ký trước 90 ngày kể từ `occurred_at`. | BReq-07, BReq-08<br>FR-07, FR-17, FR-24–26, BR-05, BR-15<br>AC-04 |

**Phạm vi đo**

- P95 là phân vị thứ 95 của độ trễ. [Bộ kiểm tải](../load-tests/TEST-PLAN.md) quy định mức tải và cửa sổ đo cho từng kịch bản. Các [chỉ số đề xuất](08-verification-and-validation.md#85-giới-hạn-đánh-giá-evaluation-limitations) chỉ dùng để theo dõi.
- [So sánh Phase 1 và Phase 2](../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) đo đến khi xác nhận vé (`CONFIRMED`). [ASR-02](../load-tests/RESULTS.md#giữ-ghế-trên-chuyến-thường-asr-02) đo đến khi giữ ghế (`HELD`).

## 2.5. Đánh đổi kiến trúc (Architecture Trade-offs)

Nhóm chọn [Modular Monolith](03-system-architecture.md#31-tổng-quan-kiến-trúc-architecture-overview) để giữ giao dịch cục bộ và kiểm soát ranh giới nghiệp vụ trong một backend.

| Quyết định | Lợi ích | Chi phí hoặc giới hạn |
|---|---|---|
| Phát hành chung các module | Đơn giản hóa triển khai | Các module dùng chung tài nguyên và phải mở rộng cùng nhau. |
| Giới hạn giao dịch đặt vé đồng thời | Bảo vệ tài nguyên cho chuyến thường | Một số yêu cầu phải chờ hoặc thử lại. |
| Dừng bán khi chưa xác minh được ghế | Tránh bán vượt sức chứa | Tạm ngừng bán trên chuyến bị ảnh hưởng. |
| Kiểm tra phiên và quyền truy cập | Thu hồi quyền có hiệu lực trên mọi instance | Tăng chi phí xác thực. |
| Gửi thư sau khi giao dịch hoàn tất | Gián đoạn SMTP không chặn hủy chuyến nếu đã lưu tác vụ | Phải quản lý hàng đợi, thử lại và đối soát. |

---

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 03 · Kiến trúc logic](03-system-architecture.md#32-kiến-trúc-logic-logical-architecture)
