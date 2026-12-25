# Kế hoạch kiểm thử hiệu năng BusBooking (Performance Test Plan)

| Thuộc tính | Giá trị |
|---|---|
| Phạm vi | Đối chứng Phase 1–2 và nghiệm thu Phase 2 · Local Deployment trên Kaggle CPU · 1 JVM backend tại một thời điểm |
| Mục đích đối chiếu | **Comparative Performance Testing** · So sánh hiệu năng Phase 2 với mốc Phase 1 ở cùng mức tải. |
| Phương pháp | **Paired Comparison** · Ghép hai lượt cùng kịch bản, cấu hình và vòng đo. Chỉ tính mức thay đổi khi cả hai lượt hợp lệ và lịch tải khớp. |
| Trạng thái | Thiết kế thí nghiệm theo [8 kịch bản kiến trúc](#ma-trận-kịch-bản-kiến-trúc). Kết quả công bố riêng theo phiên bản. |
| Quản lý phiên bản | Git lưu lịch sử tài liệu. Ghi commit ứng dụng, SHA-256 của JAR và phiên bản bộ kiểm tải cho mỗi đợt. |
| Thực thi | [Hướng dẫn chạy trên Kaggle](README.md#2-chạy-trên-kaggle) · [Notebook](notebook/busbooking-architecture-acceptance.ipynb) |
| Bằng chứng | [Baseline Phase 1](results/baseline/README.md) · [Báo cáo S1–S8](RESULTS.md) |

- [1. Tổng quan](#1-tổng-quan)
- [2. Bối cảnh kiểm thử](#2-bối-cảnh-kiểm-thử)
- [3. Giả định và ràng buộc](#3-giả-định-và-ràng-buộc)
- [4. Các bên liên quan](#4-các-bên-liên-quan)
- [5. Trao đổi và báo cáo](#5-trao-đổi-và-báo-cáo)
- [6. Danh mục rủi ro](#6-danh-mục-rủi-ro)
- [7. Chiến lược kiểm thử](#7-chiến-lược-kiểm-thử)
- [8. Hoạt động và dự toán](#8-hoạt-động-và-dự-toán)
- [9. Phân công trách nhiệm](#9-phân-công-trách-nhiệm)
- [10. Lịch thực hiện](#10-lịch-thực-hiện)

## 1. Tổng quan

**Quyết định cần đưa ra** — Ở mức tải nào BusBooking vẫn trả kết quả đúng hạn, bảo toàn số ghế và phục vụ được các chuyến khác khi một chuyến quá tải? Chỉ kết luận mức cải thiện so với Phase 1 khi có phép đo đối chứng tương đương.

| Nguồn tham chiếu | Cách áp dụng |
|---|---|
| [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) §7.2 | Xác định mục tiêu, rủi ro, chiến lược và nguồn lực trước khi chạy. |
| [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) §7.2, §7.3–7.4 | Tổ chức kế hoạch, báo cáo tiến độ và báo cáo kết thúc. [Phụ lục E](https://assets.vde-verlag.de/iec-normen/preview-pdf/info_isoiecieee29119-3%7Bed2.0%7Den.pdf) là ví dụ tham khảo. |
| [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) và [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) | Chọn đặc tính hiệu năng và phép đo thời gian, tài nguyên, năng lực phục vụ. |
| [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33) §1.2, §4.1.2, §4.2–4.4 | Chọn loại kiểm thử, mô hình hóa hành vi, tạo tải và phân tích kết quả. |
| [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html) | Tham khảo khi so sánh hiệu năng theo tác vụ của người dùng. |

Các mục 7.1–7.10 dưới đây do dự án cụ thể hóa. Nhóm sử dụng các nguồn trên để thiết kế phép thử, chưa đánh giá sự phù hợp đầy đủ với ISO.

## 2. Bối cảnh kiểm thử

**Hệ thống được kiểm thử (SUT)** — [Backend BusBooking](../docs-improvement/03-system-architecture.md) và PostgreSQL trên cùng máy Kaggle. Client gửi HTTP trực tiếp qua loopback. Mailpit nhận thư thử nghiệm trong notebook.

| Phạm vi | Nội dung |
|---|---|
| Bao gồm | Tìm chuyến, xem chi tiết, địa điểm, giữ ghế, xác nhận, lịch sử, hủy vé, tranh ghế và phục hồi sau quá tải. |
| Đo riêng | Đăng nhập, độ mới dữ liệu, độ trễ khi khởi động và tác động của tác vụ nền. Phạm vi tự động hóa ghi tại mục 7.4. |
| Loại trừ | Trình duyệt, Nginx, chi phí container của [Docker Compose](../docs-improvement/07-deployment-and-operations.md#73-local-deployment), SMTP thực, Render, Neon, nhiều JVM và tự động mở rộng. |
| Giới hạn kết luận | Năng lực của cấu hình cùng máy đã đo. AC-06 và tính sẵn sàng dài hạn ở production nằm ngoài đợt này. |

### Cơ sở kiểm thử

| Nguồn | Quyết định được hỗ trợ |
|---|---|
| [Yêu cầu gốc](../docs-upstream/01-overview-and-requirements.md) · FR-12, BR-10 | Khi đặt đồng thời, số ghế và giao dịch đặt vé phải nhất quán. |
| [Yêu cầu Phase 2](../docs-improvement/01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements) · BReq-01–04, BReq-06 | Chọn hành trình người dùng, trường hợp tranh chấp và kết quả nghiệp vụ cần kiểm tra. |
| [Yêu cầu kiến trúc](../docs-improvement/02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) · ASR-01, ASR-02, ASR-03, ASR-05 | Xác định quy tắc bắt buộc, SLO nội bộ và chỉ số theo dõi. |
| [Hợp đồng API](../docs-improvement/05-api-design.md) và [thiết kế dữ liệu](../docs-improvement/04-database-design.md) | Kiểm tra phản hồi, danh tính chủ vé, chuyển trạng thái, số tiền và tồn ghế trong DB. |
| [So sánh theo cặp](RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | Chọn bài đối chứng và nhận diện sai khác về dữ liệu, môi trường, phiên bản và cách đặt vé. |

## 3. Giả định và ràng buộc

- **Bắt buộc** — Không bán vượt sức chứa, tạo vé trùng, sai tiền hoặc hoàn ghế hai lần. Mọi mức tải đều phải giữ các quy tắc này.
- **Mục tiêu nội bộ** — P95 và tỷ lệ lỗi theo ASR-03 áp dụng cho từng thao tác đã đo. Các ngưỡng này chưa phải cam kết SLA.
- **Giả định thực nghiệm** — Chưa có lưu lượng production. [Các mức tải](#các-mức-tải-phase-2), tỷ lệ thao tác, lượng dữ liệu, số lần lặp và thời lượng do nhóm chọn để tái lập thí nghiệm.
- **Tài nguyên** — Ghi CPU khả dụng, quota, RAM, đĩa và cách đặt CPU affinity. Dù chia CPU, client và backend vẫn dùng chung bộ nhớ, cache và I/O.
- **Tính so sánh** — Khóa phiên bản trước khi đo. Đổi JAR, cấu hình JVM, fixture, CPU, công cụ hoặc cách tính chỉ số phải ghi thành nhóm thí nghiệm riêng.

## 4. Các bên liên quan

| Bên liên quan | Câu hỏi cần trả lời |
|---|---|
| GUEST | Tìm và xem chuyến có nhanh, đúng tuyến, đúng ngày và đúng trang? |
| USER | Khi tranh ghế, có giữ được vé hợp lệ, đọc lại được ngay và nhận hướng dẫn đúng khi hết chỗ hoặc quá tải? |
| ADMIN và đơn vị vận hành | Thay đổi giá, trạng thái chuyến và thống kê xuất hiện sau bao lâu? Có đối soát được vé và tồn ghế? |
| Nhóm phát triển và người đánh giá | Mức nào đạt SLO lặp lại được? Giới hạn đến từ bộ phát tải, ứng dụng hay DB? So sánh nào có đủ bằng chứng? |

## 5. Trao đổi và báo cáo

| Thời điểm | Thông tin cần ghi | Nơi lưu |
|---|---|---|
| Trước thử nghiệm | Mục tiêu, phạm vi, commit, SHA-256, môi trường, cấu hình, lịch tải và tiêu chí đã chọn | Hồ sơ của đợt chạy |
| Sau mỗi lượt | Mã lượt, trạng thái, số liệu từng cửa sổ, đối soát, sai lệch so với kế hoạch và đường dẫn bằng chứng | Thư mục riêng trong `/kaggle/working/` |
| Khi phát hiện sai dữ liệu | Dừng tăng tải, giữ bằng chứng, ghi thao tác gây lỗi và bước tái hiện, báo nhóm phát triển | Nhật ký sự cố của đợt chạy |
| Khi kết thúc | Mức đạt từng ASR, giới hạn so sánh, rủi ro còn lại và quyết định | [Chương 08](../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) sau khi duyệt |

Giữ riêng kết quả thô và báo cáo tổng hợp. Chỉ chia sẻ dữ liệu giả lập đã rà soát. Loại mật khẩu, token, OTP, DB dump và thông tin cá nhân khỏi bản công bố.

## 6. Danh mục rủi ro

| Rủi ro | Dấu hiệu | Biện pháp |
|---|---|---|
| Bán vượt ghế hoặc mất giao dịch | Tồn âm, lệch tổng, thiếu vé đã trả thành công | Đối soát sau khi chờ các yêu cầu đang xử lý kết thúc. Sai dữ liệu ưu tiên cao nhất. |
| Bộ phát tải bão hòa | CPU cao, trễ lịch, thiếu người dùng ảo (VU) | Ghi lượt không hợp lệ, kiểm tra phân bổ CPU và worker trước khi đo lại. |
| Sai số ở biên cửa sổ | Chênh giữa số hoàn tất đúng hạn và số phản hồi hợp lệ cuối lượt | Báo cáo cả hai theo mục 7.8. Giữ nguyên kết quả gốc. |
| Từ chối nhanh làm đẹp P95 | Nhiều HTTP 409/503 nhưng ít vé được giữ | Báo riêng giao dịch thành công, hết chỗ, quá tải và lỗi kỹ thuật. |
| Hết dữ liệu hoặc thời gian | `FIXTURE_EXHAUSTED`, `BUDGET_EXHAUSTED`, kernel dừng | Lưu checkpoint, ghi phần thiếu. Thay đổi fixture phải bắt đầu thí nghiệm mới. |
| Sai lệch do thứ tự hoặc khởi động | Lượt đầu chậm, P95 thay đổi theo thứ tự chạy | Tách lần đầu, chạy lặp trên JVM mới, đảo thứ tự chạy hai phiên bản khi có đối chứng. |
| Mẫu ít hoặc dao động lớn | P95 trùng giá trị tối đa, thông lượng thiếu ổn định | Báo số mẫu và khoảng dao động. Chưa xác nhận mức ổn định khi thiếu bằng chứng. |

## 7. Chiến lược kiểm thử

### 7.1. Mục tiêu kiểm thử

| Mục tiêu | Truy vết | Bằng chứng cần có |
|---|---|---|
| Phục vụ tra cứu và đặt vé đúng hạn | BReq-01, 02 · ASR-03 | Độ trễ theo thao tác, số mẫu, lỗi và thông lượng từng mức tải. |
| Bảo toàn giao dịch | BReq-02, 03, 06 · ASR-01 | Kiểm tra trạng thái vé, số tiền, ghế, khóa chống trùng và dữ liệu đã ghi. |
| Duy trì đặt vé trên chuyến thường | BReq-04 · ASR-02 | So sánh từng cặp chuyến thường chạy riêng và chạy cùng chuyến nóng. |
| Xác định giới hạn và khả năng phục hồi | BReq-04 · ASR-03, ASR-05 | Khoảng tải đạt/trượt, số liệu tài nguyên và thời gian phục hồi. |
| Đánh giá cải tiến so với Phase 1 | [Baseline](results/baseline/README.md) | Cùng tác vụ, dữ liệu và điều kiện đo. Nếu thiếu, chỉ mô tả từng kết quả. |

### 7.2. Các loại kiểm thử

[ISTQB CT-PT §1.2](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=12) phân loại theo mục tiêu. [§4.2.3–4.2.4](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=40) hướng dẫn mô tả hành vi rồi xác định số lượng và thời điểm phát tải. BusBooking ghép hai yếu tố đó với tiêu chí đánh giá trong [ma trận kịch bản](#ma-trận-kịch-bản-kiến-trúc).

| Test Type | Câu hỏi kiến trúc | Kịch bản |
|---|---|---|
| Load Testing | Luồng đọc, ghi và hành trình USER có đáp ứng mục tiêu ở tải dự kiến? | S1, S3, S4 |
| Concurrency Testing | Truy cập đồng thời vào cùng dữ liệu có làm sai giao dịch hoặc chậm chuyến khác? | S2, S3 |
| Endurance Testing | Độ trễ, lỗi hoặc mức sử dụng tài nguyên có tăng theo thời gian? | S5 |
| Capacity Testing | Mức tải cao nhất đã xác nhận còn đạt SLO trên cấu hình này là bao nhiêu? | S6 |
| Stress Testing | Khi vượt ngưỡng, hệ thống từ chối hoặc suy giảm thế nào? | S6, giai đoạn vượt ngưỡng |
| Spike Testing | Sau đỉnh tải đột ngột, hệ thống có tự trở lại trạng thái ổn định? | S7 |
| Scalability Testing | Khi tăng số USER đồng thời, tốc độ giao dịch hoặc số vé lịch sử, hệ thống còn đáp ứng SLO trên cùng cấu hình không? | S8 |

Smoke xác minh môi trường và luồng thực thi. Đo phục hồi nằm trong S6 và S7. [Ranh giới module](../docs-improvement/08-verification-and-validation.md#82-kiểm-chứng-kiến-trúc-architecture-verification) được kiểm tra riêng.

### 7.3. Hành vi sử dụng (Operational Profiles)

| Mã | Ai thực hiện thao tác nào? | Dữ liệu và kết quả cần kiểm tra |
|---|---|---|
| OP1 | GUEST tra cứu địa điểm, tìm chuyến, xem chi tiết | Bộ kiểm thử so sánh phân bổ 20% địa điểm, 60% tìm có lọc và 20% chi tiết. Kiểm tra đúng chuyến và dữ liệu trả về. |
| OP2 | USER đặt một ghế | Phase 1 đặt trực tiếp. Phase 2 giữ rồi xác nhận. Phép so sánh đo đến `CONFIRMED`. Phép đo riêng đến `HELD` chỉ áp dụng cho Phase 2. |
| OP3 | Nhiều USER tranh ghế trên cùng chuyến | Kiểm tra sức chứa, vé và lý do từ chối. S2 có thêm nhóm USER đặt các chuyến riêng để đo ảnh hưởng. |
| OP4 | GUEST xem chuyến đang được USER đặt, sau đó đọc lại | Mỗi chuyến có một lượt đặt. Đọc lại qua tìm kiếm và chi tiết sau xác nhận. Kiểm tra số ghế từ 40 xuống 39. |
| OP5 | USER đăng nhập, tìm chuyến, xem chi tiết, đặt, kiểm tra lịch sử và hủy | Kiểm tra chủ vé, trạng thái sau từng lần ghi và tồn ghế từ 40 xuống 39 rồi về 40. |
| OP6 | USER đọc, giữ ghế, xác nhận, xem lịch sử và hủy vé trong cùng phiên | Tải hỗn hợp theo [phân bố Locust](#phân-bố-thao-tác-locust). Ghi tỷ lệ thực tế và thời gian nghỉ. |

Hành vi dựa trên [yêu cầu nghiệp vụ](#cơ-sở-kiểm-thử). Chưa có thống kê production để xác nhận tỷ lệ thao tác.

### 7.4. Mô hình tải (Load Profiles)

| Mã | Cách phát tải | Số lượng và thời gian khi đo đầy đủ |
|---|---|---|
| LP1 | Tốc độ cố định, mỗi mức dùng JVM riêng | Normal 50/1, High 200/10, Peak 500/10 lượt đọc/ghi mỗi giây. Chuẩn bị 30 giây, đo 120 giây. Chẩn đoán tùy chọn ở 50/0 và 0/10. |
| LP2 | Đợt tranh ghế có đối chứng | 20 yêu cầu thường trên 20 chuyến trong một giây. Lặp lại cùng lịch và thêm 160 yêu cầu đồng thời trên một chuyến 40 ghế. |
| LP3 | Đọc và ghi trên cùng chuyến | 200 đọc và 10 đặt/s, thêm 2 lượt kiểm chứng mỗi lần đặt thành công. Chuẩn bị 30 giây, đo 120 giây. |
| LP4 | Hành trình trên nền LP1 | Mặc định High, tùy chọn Normal và Peak. Mỗi mức có 10 hành trình riêng trong 120 giây, bắt đầu từ giây 6, cách nhau 12 giây. |
| LP5 | Tải kéo dài | Khi so sánh hai phiên bản, duy trì 50 đọc và 10 đặt/s trong 60 phút. Phase 2 có phép đo riêng ở 65% số người dùng ảo (VU) tại mức đã xác nhận trong 60 phút. |
| LP6 | Tăng tải theo bậc và thu hẹp khoảng | Mặc định bắt đầu ở 20 VU, tăng khoảng 1,6 lần mỗi bậc. Mixed có thể dùng dữ liệu cũ để chọn mức bắt đầu. [Xác nhận hai đầu khoảng](#cách-tìm-ngưỡng-và-đo-tải-dài) theo từng hành vi. |
| LP7 | Tăng đột ngột rồi trở lại tải thấp | Trên cùng JVM, chạy 20% → 200% → 20% mức VU đã xác nhận, lần lượt 60 → 60 → 120 giây. |
| LP8 | Tăng một biến qua ba mức | Giữ cấu hình máy và một JVM. Thay đổi riêng số VU, số lượt giữ ghế/s hoặc số vé lịch sử. |

#### Ma trận kịch bản kiến trúc

Ba nhóm dưới đây phân loại theo mục đích kiểm chứng của BusBooking. Mỗi mã S giữ nguyên loại kiểm thử, hành vi OP và mô hình tải LP.

| Nhóm | Phạm vi | Kế hoạch |
|---|---|---|
| Core Architecture Verification | S1, S2, S3, S4 | [18 cặp đo](comparison/README.md) gồm 6 cấu hình × 3 vòng. Chạy thêm `fixed` trên Phase 2 cho S1 và S2. |
| Scalability Evaluation | S8 | `scalability` chạy 24 lượt Phase 2 trên một JVM, thay đổi riêng User, Transaction và Data. |
| Supplementary Testing | S6, S5, S7 | `acceptance` chạy S6 rồi S5. S7 tùy chọn sau S6. Chỉ chạy Soak theo cặp khi cần so sánh độ ổn định giữa hai phiên bản. |

ASR-01 áp dụng cho mọi thao tác ghi. ASR-02 chấm riêng khả năng cô lập chuyến nóng. ASR-03 quy định SLO chung và theo dõi độ mới dữ liệu cùng xu hướng theo tải. S7 chỉ kiểm chứng phục hồi sau quá tải trong ASR-05. Các bằng chứng còn lại theo [ma trận ASR](../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix).

| Kịch bản | Hành vi × tải | Phép đo hiện có | Căn cứ kết luận | ADR liên quan |
|---|---|---|---|---|
| S1 · Phục vụ đọc và đặt vé trên dữ liệu tách biệt | (OP1 + OP2) × LP1 | So sánh theo cặp với `normal`, `high`, `peak`. Thêm `--diagnostics` khi cần đo riêng `read`, `write`. Phase 2 dùng thêm `fixed`. | ASR-03 · P95 từng thao tác, lỗi và giao dịch thành công/s. Tách 30 giây đầu khỏi 120 giây ổn định. | ADR-002, ADR-004, ADR-008, ADR-012 |
| S2 · Cô lập chuyến nóng | OP3 × LP2 | So sánh theo cặp với `hotspot` đến xác nhận. Chỉ `fixed` trên Phase 2 đo hai nhóm trên cùng JVM để chấm ASR-02. | ASR-01, ASR-02 · Đối soát tồn và vé. Chấm P95 đến giữ ghế ở hai nhóm thường theo mục 7.9. | ADR-004, ADR-012 |
| S3 · Độ mới dữ liệu sau đặt vé | OP4 × LP3 | So sánh theo cặp với `mixed` trong [extended.py](comparison/extended.py) | ASR-01, ASR-03 · Lượt đọc cũ sau xác nhận, lỗi kiểm chứng và thời gian tới phản hồi mới đầu tiên. | ADR-002, ADR-004, ADR-012 |
| S4 · Phối hợp Identity, Discovery và Reservation | OP5 trên nền OP1 + OP2, tải LP4 | So sánh theo cặp với `journey-high`. Thêm Normal, Peak qua `--journey-levels` khi cần. | ASR-01, ASR-03 · Hành trình hoàn tất, độ trễ từng bước và toàn luồng, lịch sử vé và số ghế được trả. | ADR-002, ADR-004, ADR-009, ADR-012 |
| S5 · Ổn định khi vận hành liên tục | (OP1 + OP2) hoặc OP6, tải LP5 | Endurance Phase 2 ở 65% ngưỡng Mixed. Có thể so sánh hai phiên bản bằng `soak`. | ASR-01, ASR-03 · Đủ 60 phút, SLO, đối soát và xu hướng 10 phút đầu/cuối nếu có chuỗi số liệu. | ADR-004, ADR-012 |
| S6 · Giới hạn xử lý và hành vi khi quá tải | OP1, OP2, OP3 hoặc OP6 × LP6 | Phase 2 · `acceptance` tìm ngưỡng và thăm dò vượt ngưỡng trên Mixed. Write, Read và Hotspot tùy chọn. | ASR-01, ASR-03 · Khoảng đạt/trượt, thông lượng, lỗi, từ chối và toàn vẹn dữ liệu khi quá tải. | ADR-004, ADR-012 |
| S7 · Phục hồi sau đỉnh tải | OP6 × LP7 | Phase 2 · `acceptance` trên cùng JVM | ASR-03, ASR-05 · Kiểm tra SLO trước/sau đỉnh và khả năng phục hồi theo mục 7.9. Chỉ đánh giá sự cố quá tải. | ADR-012 |
| S8 · Scalability | OP6 hoặc OP1 + OP2 và phần lịch sử của OP5 × LP8 | Phase 2 · [User, Transaction, Data](runner/bbtest/scalability.py) | ASR-01, ASR-03 · P95, thông lượng, lỗi và đối soát qua từng mức trên cùng cấu hình. | ADR-002, ADR-004, ADR-012 |

Bộ chạy xuất trường `phase2_adrs` trong `scenarios` theo phạm vi kịch bản. Đánh giá riêng từng quyết định cần đối chứng kiểm soát hoặc kiểm thử tương ứng.

#### Giới hạn diễn giải

- **S1 và S2** · Một lượt đặt vé hoàn tất khi vé được xác nhận, dù mỗi phiên bản cần số yêu cầu HTTP khác nhau. Trong `fixed`, thao tác ghi dừng ở giữ ghế. Cold Start thuộc ASR-03. Các biến thể `cold-*` và `steady-*` của `extended.py` chỉ dùng để chẩn đoán. ASR-02 cần ba cặp riêng sau 30 giây Normal, mỗi nhóm thường đạt 20/20 và P95 đến `HELD` ≤ 500 ms.
- **S3 và S4** · [Hai lượt đọc kiểm chứng](TEST-PLAN.md#biến-thể-trên-cùng-cặp-jar) cho biết dữ liệu tại thời điểm quan sát. Chưa xác định được thời điểm cập nhật chính xác. Với 10 hành trình mỗi mức mỗi vòng, P95 là mẫu lớn nhất. Báo số mẫu và từng vòng, chưa kết luận phân vị ổn định cho đăng nhập hay hủy vé.
- **S5–S7** · Giữ riêng kết quả theo mô hình tải và cấu hình JVM. Thiếu ngưỡng VU đã xác nhận thì chưa đủ cơ sở chạy theo tỷ lệ của ngưỡng đó. Chưa có đối chứng Phase 1 cho S6 và S7.
- **Đo riêng khi cần** · Để kiểm tra độ mới của giá, trạng thái chuyến và thống kê ADMIN, đọc lại mỗi giây sau khi ghi trong tối đa 60 giây. Ghi riêng các mẫu chưa cập nhật. Phép đo này chưa có trong S3.

#### S8 · Scalability Testing

Ba trục dưới đây là cách BusBooking thiết kế phép đo. Các mức là giả định thí nghiệm. Giữ nguyên JAR, một JVM tại mỗi thời điểm, CPU, RAM, 10.000 USER, 50.000 chuyến đang bán và 125.000 chuyến đã hoàn thành.

| Trục | Biến thay đổi | Điều kiện cố định | Chỉ số chính |
|---|---|---|---|
| User Scalability | 50 → 100 → 200 VU | Locust Mixed, hai worker, nghỉ 0,2–0,6 giây, 100.000 vé lịch sử | P95 đọc/ghi, request thành công/s, lỗi và VU thực đạt |
| Transaction Scalability | 5 → 10 → 20 lượt giữ ghế/s | 200 lượt đọc/s, 100.000 vé lịch sử | P95 giữ ghế, tìm chuyến, lịch sử và số lượt giữ thành công/s |
| Data Scalability | 100.000 → 1.000.000 → 5.000.000 vé lịch sử | 200 lượt đọc/s, 10 lượt giữ ghế/s | P95 lịch sử, tìm chuyến và giữ ghế khi dữ liệu tăng |

- **User** dùng tải đóng. Tách 180 giây làm nóng và 30 giây ổn định khỏi 120 giây đo.
- **Transaction và Data** dùng tải mở, báo riêng 30 giây đầu và chấm 120 giây ổn định. Mỗi giây gồm 120 tìm chuyến, 40 chi tiết, 30 địa điểm và 10 lịch sử. Nhóm xem lịch sử tách khỏi nhóm giữ ghế. Một giao dịch ghi đo tới HELD.
- **Dữ liệu** phân đều 10, 100 hoặc 500 vé đã xác nhận trên mỗi USER. Tạo dữ liệu trước khi đo. Kiểm tra tổng vé, chủ vé, khóa chống trùng và tồn ghế. Không so trực tiếp RPS giữa tải đóng và tải mở.
**Cách đánh giá S8**

| Nội dung | Cách kiểm tra | Kết quả |
|---|---|---|
| Toàn vẹn dữ liệu và hợp đồng | Đối soát DB, chủ vé, tồn ghế và nội dung phản hồi, kể cả lúc khởi động | Sai lệch đã xác minh luôn làm lượt đo thất bại. |
| Hiệu lực phép đo | Kiểm tra bộ phát, thời lượng và số VU thực đạt. Tải mở phải phát đủ số yêu cầu đã lên lịch và ghi nhận đủ kết quả thành công hoặc lỗi cho từng thao tác. | Thiếu tải, mất mẫu hoặc chưa đối soát thì chưa đủ bằng chứng. Loại lượt đó khỏi thống kê và ghi rõ lý do. |
| SLO ổn định | Trong 120 giây, chấm P95 đọc ≤ 300 ms, ghi ≤ 500 ms và tỷ lệ lỗi ngoài dự kiến ≤ 0,1% cho mỗi thao tác trong từng lượt. | `status` phản ánh SLO sau khi kiểm tra hiệu lực và toàn vẹn. Không lấy trung bình giữa các lượt để bù lỗi. |
| Đối chiếu cách chấm gốc | Tải mở yêu cầu thành công đủ số lượt đọc và giữ ghế theo lịch, không có lỗi. User giữ kết quả gốc của Locust. | `strict_status` giữ kết quả để so sánh. Chế độ `fixed` của S1 và S2 vẫn có tiêu chí nghiệm thu riêng. |
| Xu hướng | Đối chiếu P95 và thông lượng thành công (Mean ± Std), tỷ lệ lỗi cao nhất và P99 cao nhất theo từng mức. Báo riêng lỗi khởi động. | Không đặt ngưỡng P99 hoặc hệ số tăng thông lượng. S6 mới dùng để xác định ngưỡng tải. |

Tỷ lệ lỗi tính theo số lỗi chia cho số yêu cầu đã bắt đầu của cùng thao tác. User dùng từng endpoint của Locust. Tải mở tách từng kiểu tìm chuyến, chi tiết, địa điểm, lịch sử và giữ ghế. P95/P99 tải mở tính trên phản hồi hợp lệ. Locust tính cả yêu cầu lỗi và timeout đã hoàn tất. Không gộp hai phân bố.

Ví dụ, phát đủ 24.000 lượt đọc trong 120 giây và có 4 phản hồi 503 thì tải phát là 200 lượt/s, thông lượng thành công là 199,967 lượt/s. Kiểm tra tỷ lệ lỗi riêng theo từng thao tác trước khi kết luận về SLO. Điều kiện thành công đủ 24.000 lượt vẫn trượt.

- **HTTP 500 và 503 trước cửa sổ đo** được ghi riêng trong `early_500` và `early_503`. User tính ramp và warm-up. Transaction/Data tính 30 giây đầu. Đọc cả số này khi kết quả là `PASS`.
- **Chẩn đoán** dùng `jvm_metrics` lấy từ Micrometer sau khi xử lý xong request, cộng dồn từ khi khởi động JVM, gồm cả warm-up. Đối chiếu bộ đếm `trip_read_coalescing_timeouts`, `trip_read_queue_timeouts`, `hikaricp_connections_timeout` và thời gian giữ kết nối. `http_db_connection_timeouts_total` tách lỗi chờ lấy kết nối theo bước xác thực JWT (`phase="authentication"`) và xử lý trong MVC (`phase="business"`). HikariCP còn tính cả tác vụ nền. Một truy vấn dùng chung có thể ảnh hưởng nhiều request. Thiếu metric không tương đương giá trị 0.
- **Chạy riêng Transaction 20** · Chọn `MODE = "scalability"`, `OVERRIDES = {"runtime": {"s8_transaction20": True}}`. Ba JVM chạy lần lượt, mỗi JVM phát 200 lượt đọc/s và 20 lượt giữ ghế/s với 100.000 vé lịch sử. Giữ nguyên SLO, bỏ lượt JFR. Kết quả `transaction20_status` chỉ áp dụng cho mức này. Giữ `S8.status = PARTIAL_SCOPE` và lưu phiên gốc riêng.
- **JFR** tùy chọn qua `OVERRIDES = {"runtime": {"profile_s8": True}}`. Chạy thêm 200 VU sau 24 lượt. Bật JFR trước khi phát tải để ghi 100 giây đầu. Ghi riêng `s8-diagnostic.json` và thư mục `diagnostic` trong stage tương ứng. Không đưa lượt profiling vào kết quả nghiệm thu.
- **Số lượt** gồm 8 cấu hình × 3 vòng = 24 lượt. Transaction và Data dùng chung mốc 200 đọc/s, 10 giữ/s, 100.000 vé. S1 High có cùng tốc độ phát nhưng dùng dữ liệu lịch sử khác nên cần đo riêng. Đảo thứ tự ở vòng hai. Chỉ báo cáo Mean ± Std khi đủ ba lượt hợp lệ cùng mức. Báo riêng khi bộ phát quá tải. Không ngoại suy ra ngưỡng tối đa.

#### Kiểm chứng quyết định kiến trúc

So sánh hai phiên bản cho thấy tác động tổng hợp. Để giải thích nguyên nhân, giữ cố định JAR Phase 2, dữ liệu, lịch phát và tài nguyên, chỉ thay đổi một yếu tố. [Bộ đối chứng ADR](comparison/README.md#kiểm-chứng-adr-trên-phase-2) chạy riêng với `--experiment cache` hoặc `--experiment login`. Các phép đo sau không tăng số kịch bản hay số cặp đo mặc định.

| Quyết định | Đối chứng trên cùng phiên bản | Bằng chứng cần có |
|---|---|---|
| Ghép dữ liệu chuyến và Catalogue Snapshot | `adr.py --experiment cache` chạy S1 ở High với `CATALOGUE_SNAPSHOT_TTL` lần lượt là `0` và `30s`. Xác minh cấu hình có hiệu lực và cùng kết quả tra cứu. | So sánh P95 tìm kiếm, số cache hit, thời gian chờ connection và tổng số lệnh SQL nếu có `pg_stat_statements`. S3 đo độ mới tồn ghế, chưa kiểm tra làm mới danh mục. |
| Xác thực hai giai đoạn | `adr.py --experiment login` so sánh nền High khi có và khi không có thêm 2 đăng nhập/s. | 240 mẫu đăng nhập mỗi lượt có tải, P95 so với 500 ms, lỗi 429 và tác động lên pool, tìm chuyến, đặt vé. S4 chỉ có 10 hành trình mỗi mức. Chưa tách riêng tác động của hai giai đoạn. |
| Tồn ghế và vòng đời vé và Đồng thời và tiếp nhận | Thí nghiệm đề xuất, chưa tự động hóa. Lặp S1 ở High khi không có việc tồn và khi worker thu hồi một lô giữ chỗ hết hạn trên nhóm chuyến khác. | Đo P95 giữ ghế, tỷ lệ từ chối, thời gian chờ khóa và thời gian xử lý hết lô. Đối soát cả hai nhóm. Qua đó đánh giá cạnh tranh tài nguyên giữa API và worker. |
| Cô lập chuyến nóng | S2 trong `fixed` đo chuyến thường chạy riêng và cùng đợt tranh ghế sau tải Normal. | Đối soát tồn ghế theo ADR-004. So P95, số lượt thành công, từ chối và lỗi; chấm ASR-02 theo mục 7.9. |

Đánh giá hiệu năng và tính đúng đắn cùng nhau. Thiếu số liệu SQL, khóa hoặc tài nguyên thì ghi rõ phần chưa đo. Chỉ kết luận về tác động của yếu tố đã thay đổi.

#### Các mức tải Phase 2

Ba mức tải mô phỏng [bối cảnh vận hành của Phase 2](../docs-improvement/01-overview-and-requirements.md#141-bối-cảnh-vận-hành-operational-context). Mỗi mức chạy 3 lượt độc lập. Mỗi lượt khởi động một JVM mới. Hai cửa sổ bắt đầu sau khi `/readyz` trả 200. Đo thời gian tới readiness riêng.

| Mức tải | Tốc độ đọc / giữ ghế mỗi giây | 30 giây đầu · đọc / giữ | 120 giây tiếp · đọc / giữ |
|---|---:|---:|---:|
| Normal | 50 / 1 | 1.500 / 30 | 6.000 / 120 |
| High | 200 / 10 | 6.000 / 300 | 24.000 / 1.200 |
| Peak | 500 / 10 | 15.000 / 300 | 60.000 / 1.200 |

- **Tải mở** — [run_read_mix.py](tools/diagnostics/run_read_mix.py) gửi theo lịch độc lập với phản hồi trước. Trong phần đọc, 60% tìm chuyến, 20% xem chi tiết, 20% lấy địa điểm. Chia đều tìm kiếm theo cặp điểm, điểm đi, điểm đến, ngày, không lọc và trang sâu. Mỗi lượt giữ dùng một chuyến riêng.
- **Tranh ghế** — Mỗi lượt `fixed` gọi [run_hotspot_scaling.py](tools/diagnostics/run_hotspot_scaling.py) với `--steady-state` trên một JVM mới. Chạy tải Normal 30 giây (50 lượt đọc và 1 lượt giữ ghế mỗi giây) trên các chuyến riêng. Chờ đủ phản hồi và đối soát trước khi đo. Không tính độ trễ khởi động vào ASR-02.
- **Đo theo cặp** — Đo 20 yêu cầu thường trên 20 chuyến, sau đó đo 20 yêu cầu tương đương cùng 160 yêu cầu tranh 40 ghế. Giữ cùng nội dung và khóa khi thử lại. Thứ tự cố định có thể làm nhóm sau hưởng lợi từ lượt chạy riêng.
- **Tải đóng** — [Locust](runner/locust_workloads.py) chờ phản hồi rồi nghỉ 0,2–0,6 giây. Khi hệ thống chậm, tốc độ gửi giảm. Số VU mô tả người dùng mô phỏng, không quy đổi trực tiếp thành số tài khoản hay RPS cố định.

#### Phân bố thao tác Locust

| Nhóm Locust | Phân bố thao tác dự kiến |
|---|---|
| `read` | 55% tìm có lọc, 35% chi tiết, 5% danh sách không lọc, 5% địa điểm. |
| `write` | Giữ một ghế trên dữ liệu phân vùng giữa các worker. |
| `mixed` | 65% đọc, 20% đặt vé (giữ ghế rồi xác nhận), 10% lịch sử, 5% hủy một vé đã xác nhận của chính VU. Nếu chưa có vé phù hợp, VU chuyển sang đọc. |
| `hotspot` | Cùng tranh ghế trên các chuyến chung. Bài này tìm giới hạn tải. ASR-02 dùng bài đo cặp riêng. |
| `open-write` | Sau khi xác nhận ngưỡng ghi, lập lịch ở 50%, 80%, 100%, 120% trung vị thông lượng ghi thành công tại mức đạt. Nhịp 2 giây/VU, báo cáo cả lượt trễ lịch. |

Tỷ lệ `mixed` tính theo lần chọn tác vụ. Một lần đặt vé thành công gồm hai request HTTP. Báo cáo riêng số lượt và P95 của từng API. Không so trực tiếp RPS với phiên cũ chỉ giữ ghế. [Kiểm thử vòng đời vé](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) kiểm tra riêng việc hết hạn và hoàn ghế.

### 7.5. Môi trường kiểm thử

| Thuộc tính | Tải cố định và tranh ghế | Notebook smoke và acceptance |
|---|---|---|
| Nền tảng | Kaggle CPU, JDK 21, PostgreSQL 16 ở loopback | Cùng mục tiêu. Xác minh phiên bản DB thực tế trong `environment.json`. |
| JVM | `-Xmx512m`, `Asia/Ho_Chi_Minh` | Mặc định `-Xms256m -Xmx1024m`, UTC |
| CPU | Mặc định dùng chung. Ghi rõ nếu đặt `--client-cpus` hoặc `--isolate`. | `cpu_split` mặc định bật khi có ít nhất 2 CPU khả dụng trên Linux. |
| Cô lập | Script tạo DB tạm trong cluster thử nghiệm và dừng JVM sau mỗi lượt. | [Runtime](runner/bbtest/runtime.py) tạo cluster và Mailpit riêng, phục hồi snapshot và khởi động lại JVM giữa các lượt độc lập. |

So sánh trong từng cột. Nếu cần đối chứng giữa hai nhóm, phải đồng nhất cấu hình và tải trước khi đo lại. Các đoạn của một spike giữ nguyên tiến trình và dữ liệu.

### 7.6. Dữ liệu kiểm thử

| Bài | Dữ liệu đầu vào |
|---|---|
| Smoke | 5 USER tạo tải, 100 chuyến. |
| Load | 10.000 USER, 50.000 chuyến × 40 ghế, 100 tuyến từ 10 điểm đi và 10 điểm đến. Chạy `ANALYZE` sau khi nạp. |
| Tranh ghế 1 đợt | 180 USER, 100 chuyến được tạo. Mỗi cặp sử dụng 1 chuyến nóng và 40 chuyến thường riêng biệt. |
| Acceptance | 10.000 USER, 50.000 chuyến × 40 ghế, 100 tuyến theo [fixture mặc định](runner/bbtest/fixtures.py). |

- Khởi tạo DB trống bằng Flyway của từng JAR (Phase 2 hiện dùng V1–V5). Không trộn seed demo hoặc dữ liệu production. Tạo dữ liệu ngoài khoảng đo.
- Dự trù tài khoản và ghế cho cả giai đoạn tăng tải, làm nóng, ổn định và đo. Không bổ sung ghế giữa lượt.
- Tải dùng tài khoản mô phỏng đã chuẩn bị trước. Chỉ tính độ trễ đăng nhập khi thực sự gọi API đăng nhập.

### 7.7. Công cụ kiểm thử

| Công cụ | Trách nhiệm |
|---|---|
| [Notebook](notebook/busbooking-architecture-acceptance.ipynb) và [runner](runner/run_acceptance.py) | Khởi tạo môi trường, kiểm tra chức năng, điều phối Locust và đóng gói bằng chứng. |
| [Cấu hình](config/acceptance.yaml) và [smoke](config/smoke.yaml) | Lưu SLO, thời lượng, tải, fixture, ngân sách và số lần xác nhận. Lưu cấu hình đã hợp nhất theo lượt. |
| aiohttp, Locust, Requests | Phát tải cố định, mô phỏng VU và tạo đợt tranh ghế. Xem [phiên bản](requirements.txt). |
| [psutil và PostgreSQL](runner/bbtest/telemetry.py) | Theo dõi CPU, RSS, luồng, I/O, hoạt động DB và chờ khóa trong notebook. |
| [Đối soát](runner/bbtest/fixtures.py), [chấm ASR-02](tools/diagnostics/assess_hotspot.py) | Xác minh giao dịch và tiêu chí từng cặp. |
| JFR và thread dump | Chẩn đoán ở lượt riêng. Loại lượt có profiler khỏi số liệu chốt năng lực. |

### 7.8. Chỉ số hiệu năng

| Nhóm | Phép đo | Quy tắc đọc |
|---|---|---|
| Thời gian phản hồi | P95, P99, số mẫu theo thao tác và cửa sổ | Tải cố định tính từ lịch gửi tới khi kiểm tra xong phản hồi hợp lệ. Locust đo từng HTTP request. Bài nóng ghi cả lần đầu và tổng thời gian gồm thử lại. |
| Tải mục tiêu | Số yêu cầu theo lịch / số giây | So sánh với số đã bắt đầu và độ trễ lịch nếu công cụ có ghi. |
| Thông lượng hoàn tất | Số phản hồi hoàn tất trong cửa sổ / số giây | Locust tính trên yêu cầu bắt đầu trong khoảng đo. Bài cố định đếm phản hồi hợp lệ theo thời điểm hoàn tất, kể cả yêu cầu từ cửa sổ trước. |
| Thông lượng thành công | Số giao dịch thành công đúng nghiệp vụ / số giây | Tách lượt đọc, giữ ghế và xác nhận vé. Loại phản hồi từ chối ra khỏi số giao dịch thành công. |
| Lỗi | Số lỗi ngoài dự kiến / số yêu cầu đã ghi nhận kết quả | Báo riêng timeout, thiếu phản hồi, sai hợp đồng, hết ghế, quá tải và yêu cầu còn chờ. |
| Tài nguyên | CPU, RSS, I/O, số luồng, chờ DB | Ghi đơn vị và nguồn. RSS khác heap. Không suy ra mức sử dụng pool khi thiếu dữ liệu. |
| Năng lực | VU và thông lượng thành công tại hai đầu khoảng tải | Báo Mean ± Std, trung vị, min–max và độ lệch chuẩn tương đối (RSD) giữa các lần lặp. Không lấy trung bình P95 của worker. |

**Biên cửa sổ** — Ở 500 lượt đọc/s, lượt cuối chỉ còn 2 ms trước mốc 30 giây. Nếu mọi phản hồi mất đúng 5 ms, 14.998 lượt sẽ hoàn tất trong cửa sổ và 2 lượt sau đó. Đây là ví dụ tính toán. Ghi riêng số hoàn tất đúng cửa sổ và số mẫu hợp lệ sau khi chờ phản hồi (drain). Không cộng ngược mẫu trễ vào thông lượng đã công bố.

### 7.9. Tiêu chí nghiệm thu

Chấm từng lượt theo thứ tự dưới đây. Giữ nguyên mã thoát, trạng thái và số liệu thô của công cụ bên cạnh nhận định của nhóm.

| Thứ tự | Tiêu chí | Điều kiện kết luận |
|---|---|---|
| 1 | ASR-01 · Toàn vẹn | Đối soát vé đã trả thành công, chủ vé, tiền và tồn ghế. Locust đối chiếu từng Booking ID với USER và Idempotency Key. Với bài đo cặp, đối chiếu cả chuyến và khóa chống trùng khi có hỗ trợ. Bất kỳ sai lệch đã xác minh nào đều làm bài thất bại. |
| 2 | Hiệu lực phép đo | Đủ mẫu, đúng cấu hình, không hết fixture, không bão hòa bộ phát tải, đối soát có kết quả. Thiếu bằng chứng thì chưa kết luận về backend. Cleanup cần trạng thái PASS ghi sau khi dừng tiến trình. |
| 3 | ASR-03 · Độ trễ và lỗi | P95 từng nhóm tìm chuyến, chi tiết, địa điểm ≤ 300 ms. P95 giữ ghế thường, xác nhận, hủy và đăng nhập ≤ 500 ms. Lỗi ngoài dự kiến ≤ 0,1%. Vi phạm hợp đồng luôn thất bại. |
| 4 | Nghiệm thu tải cố định S1 trong `fixed` | Kiểm tra riêng `latency_pass`, `throughput_pass`, `accounted`, `generator_valid` và `reconciled`. Chấm tốc độ theo số phản hồi hợp lệ cuối lượt của từng nhóm được lên lịch. Yêu cầu đủ mẫu và không có lỗi. Ghi riêng `wall_clock_throughput_pass` để đối chiếu số hoàn tất trong cửa sổ. Chốt mức tải khi 3/3 lượt đạt. |
| 5 | ASR-02 · Tranh ghế | Trong `summary.json` của `fixed`, kiểm tra `scenarios.S2.status=PASS`. Cả 3 cặp phải đạt `asr02_pair_pass`. Mỗi nhóm thường giữ được 20/20 ghế, P95 ≤ 500 ms. Thiếu tải chuẩn bị hợp lệ thì cặp chưa đủ điều kiện chấm (`null`). Kiểm tra đủ phản hồi và lý do từ chối. Nếu báo hết ghế trong bài mỗi yêu cầu một ghế, không hủy hay hết hạn, tồn cuối phải bằng 0. |
| 6 | Capacity | Hai đầu khoảng được xác nhận lặp lại. Khi `confirmed=true` nhưng `stable=false`, chỉ báo khoảng đã quan sát. Báo cáo tự động chỉ xác nhận năng lực khi RSD thông lượng thành công ở mức đạt ≤ 10%. |
| 7 | Spike và phục hồi | Đạt số VU và có đủ dữ liệu, gồm kết quả của mọi yêu cầu đã bắt đầu, ở cả ba giai đoạn. Đối soát đúng, tải nền trước đỉnh và Post-spike Steady State đạt SLO. Thời gian phục hồi ≤ 30 giây theo quy tắc S7 bên dưới. Sau chuỗi này, trong tối đa 120 giây cần 5 lần liên tiếp gọi `/api/users/me` trả 200 với độ trễ ≤ 300 ms mỗi lần. |
| 8 | Endurance | Đo đủ 60 phút, duy trì tải mục tiêu, đạt SLO và đối soát đúng. So sánh 10 phút đầu và cuối về CPU, RSS, chờ DB. Ghi tín hiệu suy giảm chưa giải thích được. |
| 9 | [S8 · Khả năng mở rộng](#s8--scalability-testing) | Đánh giá từng trục trên cùng cấu hình. Báo song song SLO ổn định, kết quả gốc, P99 và lỗi khởi động. |

**Kiểm tra toàn vẹn**

- Với từng chuyến, ghế còn lại + tổng số ghế của vé `HELD` và `CONFIRMED` bằng sức chứa. Tồn nằm trong khoảng từ 0 tới sức chứa.
- Chuyến đã hủy không còn vé giữ hoặc xác nhận. Tổng tiền mỗi vé bằng đơn giá nhân số lượng. Kiểm tra yêu cầu lặp theo cùng khóa khi bài có thử lại.
- Với chuyến nóng, tách `409 INSUFFICIENT_SEATS` và `503 SERVICE_UNAVAILABLE` có `Retry-After` hợp lệ. Báo riêng tỷ lệ từ chối lần đầu và sau thử lại. `503` trên chuyến thường là lỗi ngoài dự kiến.

#### Kiểm tra hợp đồng và lỗi giả lập

Bộ [kiểm tra Phase 2](runner/bbtest/acceptance.py) chạy riêng với các phép đo S1–S8. Chế độ `acceptance` yêu cầu đủ [20 ca](runner/bbtest/contracts.py). Mỗi ca khôi phục dữ liệu ban đầu và đối soát DB. Năm ca sau phân biệt kết quả nghiệp vụ với phản hồi khi quá tải hoặc mất kết nối.

| Ca kiểm tra | Điều kiện và kết quả bắt buộc |
|---|---|
| `fault.db_lock_timeout` | Khóa dòng chuyến, gửi yêu cầu giữ chỗ. API trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Số ghế không đổi, không có vé hoặc khóa chống trùng tồn dư. Nhả khóa, đợi 1 giây rồi thử lại để tạo vé. |
| `fault.timeout_retry` | Bộ chuyển tiếp HTTP trên loopback nhận `201` từ backend nhưng giữ phản hồi đến khi client hết hạn đọc 2 giây. Trước khi thử lại, kết nối DB độc lập phải thấy đúng vé và khóa. |
| `concurrency.cancel` | Hai yêu cầu hủy cùng vé trong hạn mức và một lần hủy lại đều trả `200` cho cùng vé `CANCELLED`. Ghế được trả đúng một lần. Kiểm tra thêm đặt và hủy đồng thời. |
| `concurrency.cancel_admission` | Giữ hai giao dịch hủy của một tài khoản chờ khóa trên một JVM. Cả 8 yêu cầu vượt hạn mức phải trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Nhả khóa, hai giao dịch hoàn tất, thử lại trả `200` và tồn ghế không tăng thêm. |
| `concurrency.otp` | Hai yêu cầu gửi lại mã xác minh cho cùng tài khoản đủ điều kiện, trong hạn mức IP, cùng trả `202`. Kiểm tra đúng một tác vụ và một thư trong Mailpit cho người nhận. Mã dùng được một lần. Dùng tài khoản khác để kiểm tra khóa sau 5 lần sai. |

- Cả hai ca timeout phải trả lại cùng vé khi gửi lại đúng khóa và nội dung. Đổi số lượng với khóa đó phải nhận `409 IDEMPOTENCY_CONFLICT`. Cuối cùng chỉ có một vé, trừ ghế một lần.
- Trong năm ca trên, chỉ chấp nhận `503` khi chủ động giữ khóa DB đến hết hạn hoặc chiếm đủ hai suất hủy của tài khoản. Các phép đo S1–S8 giữ nguyên SLO và cách phân loại lỗi.
- [Báo cáo Kaggle cũ](RESULTS.md#đối-chiếu-kiểm-tra-kaggle-và-local) gồm 18 ca. Giữ nguyên kết quả gốc, không suy ra hai ca bổ sung đã đạt.

#### Hiệu lực và giới hạn

- Tải cố định mất hiệu lực khi CPU client vượt 90%, có thời điểm gửi sớm hoặc hơn 5% lượt trễ lịch trên 100 ms. Với Locust, kiểm tra mẫu CPU, độ trễ vòng lặp và VU theo [bộ tổng hợp](runner/bbtest/runner.py). Với bài tranh ghế, ghi cách phân CPU và giới hạn quan sát client.
- P99 nóng 2 giây và mức tăng P95 thường 20% là mốc theo dõi. Tính mức tăng theo cặp bằng `(P95 cùng / P95 riêng − 1) × 100%`.
- Ngân sách theo dõi độ mới tồn ghế là 30 giây ở Normal, 60 giây ở High và Peak. Giá và thống kê ADMIN là 60 giây, trạng thái chuyến hủy là 30 giây. Yêu cầu đọc ngay vé vừa ghi vẫn bắt buộc.
- Nếu độ trễ đạt nhưng thông lượng thiếu, ghi rõ hai kết quả. Giữ nguyên các kết luận lịch sử đã chấm theo thời điểm hoàn tất. Bài phát thêm 510 lượt đọc/s chỉ kiểm tra dư địa tại mục tiêu 500. Giữ nguyên kết luận của bài 500.

### 7.10. Quy trình thực hiện

Thực hiện theo [hướng dẫn chạy trên Kaggle](README.md#2-chạy-trên-kaggle) và [lịch từng đợt](#10-lịch-thực-hiện). Runner có thể tiếp tục thu bằng chứng sau lỗi chức năng. Chỉ dùng các lượt đó để chẩn đoán.

#### Xác nhận độc lập S7

- Chốt mốc S6, JAR, số worker, cấu hình và tiêu chí trước khi chạy. Kiểm tra ba lượt riêng trên cùng cấu hình. Giữ mọi lượt, kể cả lượt trượt.
- Đối chiếu kết quả trực tiếp với nhật ký bằng [rescore_spike.py](tools/analysis/rescore_spike.py) và `--confirm`. Báo số lượt đạt, thời gian phục hồi, P95 sau hạ tải, lỗi và đối soát. Chỉ xác nhận 3/3 khi cả ba lượt đều đạt từng điều kiện. Tách các lượt chấm hồi cứu khỏi Mean ± Std của phiên xác nhận.

#### Chạy lại có chọn lọc trong S8

Phiên độc lập chỉ đo một mức là bằng chứng bổ sung. Không dùng để sửa kết quả 24 lượt, kể cả khi cùng JAR. Các quy tắc bên dưới áp dụng cho lần lặp trong phiên gốc.

- Giữ 24 vị trí đo theo lịch. Chạy lại tối đa một lần ngay tại vị trí có bằng chứng bộ phát quá tải hoặc lỗi môi trường có thể xác minh. Giữ cùng cấu hình, phiên CPU, dữ liệu, số worker và vòng đo. Khôi phục DB và khởi động JVM mới trước khi lặp.
- Chỉ lặp khi đã đối soát thành công, còn đủ CPU, không có lỗi API, vi phạm độ trễ hoặc sai dữ liệu. Không tự chạy lại vì HTTP 503, quá tải backend, dừng sớm chưa rõ nguyên nhân hoặc kết quả vượt SLO. Dừng S8 khi phát hiện sai dữ liệu.
- Lưu lần không hợp lệ trong `scalability/invalid-NN.json`, liên kết từ lần đo chính thức và báo riêng trong `summary.json`. Không chọn lần tốt hơn, không tính hai lần cho cùng vị trí. Nếu lần thứ hai vẫn không hợp lệ, nhóm đó chưa đủ bằng chứng.

#### Cách tìm ngưỡng và đo tải dài

| Giai đoạn | Thiết kế theo [cấu hình mặc định](config/acceptance.yaml) |
|---|---|
| Mốc khởi đầu S6 | Chỉ tham khảo mức thấp Mixed ổn định có đủ ba lần xác nhận đạt, mỗi lần 300 giây và đối soát đạt. So khớp JAR, JDK, JVM, CPU, bộ nhớ giới hạn, PostgreSQL, thư viện, dữ liệu và cấu hình tải. Không sử dụng mẫu cũ để chấm kết quả mới. |
| Hiệu chuẩn Mixed | Thử tại mức thấp đã chọn hoặc 250 VU khi thiếu mốc. Đo thử 30 giây sau làm nóng và ổn định. Bắt đầu với tối đa 2 worker theo CPU khả dụng của bộ phát. Chỉ tăng khi bị giới hạn bởi bộ phát và còn CPU. Không đưa lượt thử vào khoảng tải. Giữ số worker đã chọn cho S6 Mixed, S7 và S5, tối đa bằng số VU. |
| Thăm dò | Mặc định 20 VU, tăng 1,6 lần mỗi bậc. Nếu mốc phù hợp và hiệu chuẩn đạt, bắt đầu gần 80% mốc, làm tròn đến hàng chục, tăng 1,25 lần. Ví dụ 248 VU cho chuỗi 200 → 250 → 313. Giữ tốc độ tăng 50 VU/s. Giảm tải khi chưa tìm được mức đạt. Lỗi bộ phát chưa giải quyết chặn xác nhận. |
| Thu hẹp | Chia đôi đến khi độ rộng khoảng không vượt 5% cận dưới, với bước nhỏ nhất 1 VU. Thử thêm 2 mức cao hơn, mỗi lần tăng khoảng 10%. Nếu mức cao hơn lại đạt, ghi nhận mâu thuẫn. |
| Xác nhận | Đo luân phiên 3 lượt mỗi cận. Cận dưới phải đạt cả 3, cận trên phải vượt SLO hoặc quá tải cả 3. Kết quả trái chiều, thiếu lượt, bộ phát quá tải hoặc mâu thuẫn khi thăm dò đều chặn nghiệm thu. |
| Tìm lại ngưỡng | Nếu cả hai cận đạt 3/3 và không có mâu thuẫn khi thăm dò, lấy cận trên làm cận dưới mới và thử cao hơn 10%. Tìm lại tối đa một vòng, đo mới cả 6 lượt xác nhận. Lưu vòng trước trong `searches.json` tại `previous_brackets`. |
| Phục hồi | Sau lượt thăm dò quá tải, đo trước khi khởi động lại hoặc phục hồi snapshot. Kiểm tra một API hoạt động trở lại chưa đủ chứng minh đã xử lý hết hàng đợi. |
| Spike | Chỉ chạy khi chọn S7 và có ngưỡng `mixed` ổn định đã xác nhận. Chạy 20% trong 60 giây → 200% trong 60 giây → 20% trong 120 giây. Giữ nguyên trạng thái trong chuỗi. |
| Hạ tải S7 | VU hoàn tất tác vụ đang chạy, kể cả bước xác nhận sau khi giữ ghế, rồi dừng trước tác vụ mới. Ghi ID, thời điểm bắt đầu, trạng thái kết thúc và độ trễ. Request bị hủy hoặc chưa hoàn tất chặn nghiệm thu. Timeout được tính vào lỗi và độ trễ. |
| Time to Recovery | Từ lúc bắt đầu hạ tải đến hết giây thứ 5 liên tiếp có P95 đọc ≤ 300 ms, ghi ≤ 500 ms và tỷ lệ lỗi ≤ 0,1% trong từng giây. Thiếu mẫu đọc hoặc ghi làm đứt chuỗi. Giới hạn 30 giây do dự án đặt ra. |
| Ramp-down | Kết thúc khi tất cả worker đã ghi nhận số VU nền. Thời gian giảm VU và thời gian đạt lại SLO được đo độc lập. |
| Post-spike Steady State | Từ cuối Ramp-down đến hết cửa sổ 120 giây, cần ít nhất 5 giây dữ liệu. Chấm P95 đọc/ghi và từng API theo ngưỡng 300/500 ms. Tỷ lệ lỗi ≤ 0,1% cho cả đoạn ổn định và toàn cửa sổ. |
| Báo cáo S7 | Gộp histogram theo thời điểm gửi. P95 toàn cửa sổ 120 giây vẫn được công bố để đối chiếu. Không dùng riêng P95 này để kết luận. Thiếu nhật ký hoặc bộ phát quá tải không đủ điều kiện nghiệm thu. |
| Endurance | Chạy S5 ở 65% ngưỡng `mixed` ổn định đã xác nhận. S5 và S7 ghi `NOT_MEASURED` nếu thiếu ngưỡng này, `NOT_REQUESTED` nếu không chọn. |
| Ghi theo lịch | Chỉ chạy `open-write` khi chọn Write ở S6, còn ngân sách và có mức ghi đã xác nhận. Khi bỏ qua Write, `open_model.status` là `NOT_REQUESTED`. Ghi tốc độ đặt lịch, thực gửi, thành công và số lượt trễ. Mọi lỗi hợp đồng và toàn vẹn đã quan sát đều chặn kết quả đạt của suite. |

#### Đối chứng Phase 1 và Phase 2

1. Đóng gói [bộ kiểm thử so sánh dùng chung](comparison/README.md). Cố định SHA-256 hai JAR, công cụ, dữ liệu logic, tài nguyên và lịch phát. Mỗi pha dùng schema riêng. Kiểm tra `preflight.json` trước khi phân tích.
2. Chạy từng cấu hình S1–S4 theo thứ tự A → B, B → A, A → B. A là Phase 1, B là Phase 2. S5 có thể chạy một cặp 60 phút mỗi pha bằng `suite.py --group supplementary` với thư mục đầu ra riêng. Một cặp chỉ mô tả lượt quan sát.
3. Chỉ ghép cùng vòng, mức tải, nhóm đo và thao tác khi `schedule_match=true` và `comparable=true`. Báo cả số cặp hợp lệ, lý do loại, số mẫu và min–max từng pha. Nếu một pha dừng sớm, ghi mức tải chưa hoàn tất. Không so P95 trên hai tập tải khác nhau.
4. So cùng thao tác tới cùng trạng thái. Tính tỷ lệ giảm P95 từng cặp bằng `(P95 A − P95 B) / P95 A × 100%` khi P95 A dương. Xem Mean ± Std của các tỷ lệ tại `paired_p95` trong `suite.json` theo từng mức tải, nhóm đo và thao tác thành công. Loại warm-up, smoke và lượt hết ghế. Báo riêng vé xác nhận/s và HTTP request/s. Đủ điều kiện so sánh chưa chứng minh đã đạt SLO.

[Baseline lịch sử](results/baseline/README.md) dùng Locust 20 VU, 60 giây mỗi bài, 5 chuyến cho đọc và 1.000 chuyến cho đặt trực tiếp. Commit tạo JAR chưa xác minh. Khi tái lập, kiểm tra [manifest](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/phase1-baseline/results/busbooking_baseline/manifest.json) và tỷ lệ danh sách/chi tiết 3:1. Giữ riêng mốc này và [thí nghiệm `919bcef`](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/phase2-before-after.json) khỏi phép so sánh theo cặp hiện tại.

### Biến thể trên cùng cặp JAR

[Bộ kiểm thử so sánh](comparison/README.md) dùng [extended.py](comparison/extended.py) cho S3 Mixed Read-Write và S4 User Journey. Mặc định chạy `mixed` và `journey-high`. Có thể chạy riêng Peak tăng tải ghi và bốn biến thể Hotspot để chẩn đoán. Các mức tải là giả định thử nghiệm.

| Câu hỏi | Profile | Tải phát vào | Phạm vi |
|---|---|---|---|
| Peak còn ổn khi tỷ trọng ghi tăng? | `peak-write` | 500 đọc và 25 đặt vé mỗi giây. Giữ tỷ lệ đọc/ghi 20:1 của High. Peak gốc vẫn là 500/10. | So sánh theo cặp |
| Đọc lại đúng số ghế sau khi đặt? | `mixed` | 200 đọc và 10 đặt vé mỗi giây trên cùng nhóm chuyến. Thêm 2 lượt đọc kiểm chứng sau mỗi lần đặt thành công. | So sánh theo cặp |
| USER có hoàn tất vòng đời vé dưới tải? | `journey-high`, tùy chọn `journey-normal` và `journey-peak` | 10 hành trình trên nền High 200/10, Normal 50/1 hoặc Peak 500/10 | So sánh theo cặp |
| Khởi động và xác nhận ảnh hưởng thế nào đến giữ ghế? | `cold-hold`, `steady-hold`, `cold-confirm`, `steady-confirm` | 20 yêu cầu thường chạy riêng, sau đó 20 yêu cầu tương đương chạy cùng 160 yêu cầu tranh 40 ghế | Phase 2 |

#### Cách chạy

1. Tạo và giải nén [bộ kiểm thử so sánh](comparison/README.md) một lần. Dùng cùng thư mục cho cả hai lệnh dưới đây. Chuẩn bị JDK 21, Python 3.11+, PostgreSQL 16 tại `127.0.0.1:55433`, tài khoản thử nghiệm `busbooking_test` có quyền tạo database và biến `PGPASSWORD`.
2. Chạy trong thư mục đã giải nén. Manifest bao gồm cả hai bộ chạy và kiểm thử. Dùng môi trường Python riêng.

```powershell
$runner = "load-tests/comparison"
python -m pip install -r "$runner/requirements.txt"
python -B "$runner/build_kit.py" --verify
python -B -m unittest discover -s load-tests/tests/comparison
python -B "$runner/extended.py" --smoke --output load-tests/local-runs/extended-smoke
python -B "$runner/extended.py" --client-cpus 2 --output load-tests/local-runs/extended-full
```

3. Chọn một nhóm bằng `--profile peak-write mixed` hoặc danh sách profile tương ứng. Mỗi lệnh cần thư mục đầu ra mới. Chỉ dùng `--client-cpus 2` khi có ít nhất 3 CPU khả dụng. Trên Kaggle, chạy từng nhóm trong phiên riêng với cùng kit và cùng bản script.
4. Xác minh SHA-256 trong `environment.json`, dữ liệu mẫu và API trong `preflight.json`, từng lượt trong `summary.json`, kết luận theo cặp trong `comparison.json`. Đọc cả các lượt bị loại. Mã thoát 1 cũng có thể biểu thị chạy đủ nhưng có lượt không đạt.

#### Quy tắc đọc kết quả

- **Điều kiện chung** — 10.000 tài khoản, 50.000 chuyến, 40 ghế/chuyến. Mỗi lượt chạy trên JVM mới và bản sao database riêng. Hai phiên bản dùng cùng dữ liệu logic, luân phiên A → B, B → A, A → B. Kiểm tra SHA-256 trước mỗi JVM. Smoke dùng dữ liệu và thời lượng rút gọn.
- **Tải cố định** — Làm nóng 30 giây, đo 120 giây, lặp 3 lần. Phase 1 đặt trực tiếp, Phase 2 giữ rồi xác nhận. So sánh đến `CONFIRMED`. Chỉ so sánh cặp khớp lịch, đủ tải, hợp lệ cả hai cửa sổ và khớp DB.
- **Mixed Read-Write** — Mỗi 100 ms chọn một chuyến mới, đặt một ghế và phát 20 lượt đọc luân phiên chi tiết và tìm theo cặp điểm. Trước khi nhận xác nhận có thể thấy 40 hoặc 39 ghế. Sau xác nhận phải thấy 39. Đếm riêng lượt đọc cũ, lỗi kiểm chứng và thời gian tới phản hồi đầu tiên thấy dữ liệu mới. Hai lượt kiểm chứng chạy song song, ngoài tải nền và ngoài độ trễ đặt vé. Phản hồi đầu tiên chỉ cho biết giới hạn trên của thời gian cập nhật khi đã thấy dữ liệu mới.
- **User Journey** — Đăng nhập thật → tìm chuyến → xem chi tiết → đặt vé → hủy. Phase 1 đặt trực tiếp, các bước giữ ghế, xác nhận riêng và khóa chống trùng là N/A. Phase 2 giữ ghế rồi xác nhận. Đọc lịch sử ngay sau từng lần ghi, kiểm tra trạng thái và ID vé. Đối soát chủ vé, số tiền, tồn ghế 40 → 39 → 40 và khóa chống trùng nếu có. Đối chiếu lịch gửi của cả tải nền và hành trình. Tài khoản và ngày khởi hành riêng, giữ nguyên giới hạn đăng nhập. Bắt đầu từ giây thứ 6, cách nhau 12 giây. Mỗi lượt chỉ có 10 mẫu, P95 là mẫu lớn nhất. Báo riêng độ trễ từng bước và thời gian toàn hành trình, không có thời gian người dùng suy nghĩ.
- **Hotspot** — Mỗi nhóm dùng một JVM riêng. `cold` mở kết nối qua API địa điểm sau readiness. `steady` chạy thêm 30 giây Normal đến xác nhận trên chuyến khác trước khi mở kết nối.
- **Đối soát** — Mỗi nhóm thường cần đủ 20/20 lượt thành công khi chạy đủ tải. Kiểm tra 40 ghế nóng, lỗi và dữ liệu DB. `hold` dừng ở `HELD`, `confirm` tiếp tục tới `CONFIRMED`. Ghi riêng P95 đến `HELD` từ lịch phát, gồm thời gian thử lại.
- **ASR-02** — Chỉ dùng `fixed` của Phase 2 để nghiệm thu. Cả bốn biến thể Hotspot ở đây đều là phép đo chẩn đoán (`hold_target_met = null`). Smoke chỉ kiểm tra luồng.

## 8. Hoạt động và dự toán

| Hoạt động | Thời lượng hoặc ngân sách |
|---|---|
| Scalability | 24 lượt × 120 giây = 48 phút đo thuần, chưa tính làm nóng, khởi động JVM và nạp dữ liệu. |
| So sánh theo cặp mặc định | S1, S3 và S4 gồm 15 cặp × 2 phiên bản × 150 giây = 75 phút. Cộng 3 cặp S2, khởi động JVM, chuẩn bị dữ liệu và đối soát. |
| Đối chứng ADR tùy chọn | Mỗi thí nghiệm gồm 3 cặp × 2 lượt × 150 giây = 15 phút, chưa tính thời gian chuẩn bị và đối soát. |
| Smoke của notebook | 4 bài × 5 giây đo. Ngân sách phần runner 900 giây. |
| Tải cố định | 3 mức × 3 lượt × 150 giây = 22 phút 30 giây đo thuần. |
| Tranh ghế | 3 lượt độc lập. Ghi thời gian thực tế gồm khởi động, thử lại và đối soát. |
| Biến thể so sánh tùy chọn | Thêm Normal và Peak vào S4 tốn 6 cặp × 2 phiên bản × 150 giây = 30 phút. Read và Write riêng của S1 thêm 30 phút. Soak S5 thêm 60 phút mỗi pha. |
| Tìm ngưỡng | Mỗi mức thăm dò 180 giây làm nóng + 30 giây ổn định + 120 giây đo. Tối đa 3 giờ thăm dò mỗi workload, cộng dồn cả hai vòng. |
| Xác nhận | Mỗi lượt 180 giây làm nóng + 30 giây ổn định + 300 giây đo. Thăm dò và xác nhận dùng chung ngân sách 5 giờ mỗi workload. |
| Spike và tải dài | 4 phút spike, tối đa 2 phút kiểm tra phục hồi sau spike và 60 phút đo endurance. |

Ngân sách chung của runner là 39.600 giây (11 giờ), áp dụng cả khi chọn nhiều workload. S6 mặc định chỉ đo Mixed. Khi chọn thêm workload, cần dành thời gian cho hiệu chuẩn, chẩn đoán, Spike và Soak. Nếu thiếu thời gian, giữ kết quả từng phần và lập đợt bổ sung riêng. Không ghép các phiên rút gọn thành một lượt nghiệm thu đầy đủ.

## 9. Phân công trách nhiệm

| Vai trò | Trách nhiệm |
|---|---|
| Người lập kế hoạch | Chốt phạm vi, mục tiêu, dữ liệu, ngưỡng và giới hạn trước khi chạy. |
| Người thực hiện | Ghi cấu hình, thực thi, theo dõi tải, xuất bằng chứng, kiểm tra cleanup. |
| Người kiểm tra kết quả | Đối chiếu dữ liệu, xác minh phép so sánh và tái kiểm tra các lượt bất thường. |
| Người duyệt | Quyết định phạm vi được công bố, ghi nhận ngoại lệ và phần chưa kiểm chứng. |

Ghi người phụ trách thực tế trong hồ sơ đợt chạy. Một người có thể đảm nhiệm nhiều vai trò trong phạm vi đồ án.

## 10. Lịch thực hiện

[Bộ điều phối Kaggle](comparison/README.md#điều-phối-kaggle) mở các nhóm B, C, D sau khi A đạt. Các nhóm độc lập có thể chạy song song trong giới hạn phiên đã chọn. S6, S7 và S5 chạy nối tiếp trong cùng phiên để giữ nguyên điều kiện đo.

| Đợt | Điều kiện bắt đầu | Đầu ra để chuyển bước |
|---|---|---|
| A · Chuẩn bị và smoke | Có JAR và kit đã kiểm tra | Dấu vết phiên bản, môi trường và smoke đạt. |
| B · Core Architecture Verification | Smoke đạt, cùng cặp JAR để so sánh | S1–S4 với 18 cặp dự kiến. Phase 2 đo thêm 9 lượt tải cố định và 3 cặp tranh ghế. Ghi rõ lượt thiếu hoặc bị loại. |
| C · Scalability Evaluation | Phiên CPU riêng, cùng JAR Phase 2 | S8 với 24 lượt và kết quả riêng từng trục. |
| D · Supplementary Testing | Chọn mục tiêu và kiểm tra ngân sách | S6 tìm ngưỡng. Dùng ngưỡng Mixed cho S5 và S7 nếu chọn. Đối chứng Soak giữa hai phiên bản và kiểm chứng từng ADR ghi riêng. |
| E · Tổng kết | Đã thu và kiểm tra bằng chứng | Báo cáo có phạm vi, kết luận theo ASR và giới hạn sử dụng. |

### Mẫu báo cáo kết thúc

Ghi mã kịch bản S1–S8, hành vi OP, tải LP, ASR, ngày, mã lượt, phiên bản, môi trường, nguồn kết quả và thay đổi so với kế hoạch. Mỗi dòng tương ứng một thao tác trong một cửa sổ của một lượt.

| Bài / lượt | Cửa sổ | Thao tác | Theo lịch / bắt đầu | Hoàn tất / thành công | P95 / P99 (ms) | Lỗi / từ chối | Đối soát | Kết luận |
|---|---|---|---|---|---|---|---|---|
| … | … | … | … | … | … | … | … | … |

- Báo số lượt đạt trên tổng số lượt và **Mean ± Std** theo từng cấu hình. Tính trung bình và độ lệch chuẩn mẫu (mẫu số n − 1) trên chỉ số từng vòng, không gộp request giữa các vòng. Một lượt chỉ ghi giá trị quan sát. Giữ trung vị và min–max cho phân tích bổ sung. Giữ nguyên số mẫu, lần đo thiếu và lý do loại. Ghi “chưa đo” khi công cụ không cung cấp chỉ số.
- Khi cập nhật [ma trận ASR](../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix), dùng **Đạt trong kịch bản**, **Chưa đạt**, **Một phần** hoặc **Chưa đo**. Ghi rõ điều kiện vi phạm và phần chưa đủ bằng chứng.
- `SUPPLEMENTARY_PASS` xác nhận phạm vi được chọn. `PASS_WITH_DECLARED_LIMITATIONS` yêu cầu đủ bốn workload cùng S6, S7 và S5. Cả hai chỉ phản ánh các điều kiện của [báo cáo notebook](runner/bbtest/report.py). Đối chiếu riêng bài tải cố định, cặp tranh ghế, độ mới dữ liệu, độ ổn định và đối chứng trước khi công bố.
