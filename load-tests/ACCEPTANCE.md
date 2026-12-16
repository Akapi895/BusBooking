# Kế hoạch kiểm thử hiệu năng BusBooking (Performance Test Plan)

| Thuộc tính | Giá trị |
|---|---|
| Phạm vi | Phase 2 · Local Deployment trên Kaggle CPU · 1 JVM |
| Trạng thái | Kế hoạch đề xuất ngày 15/12/2026. Kết quả từng lần chạy được công bố riêng. |
| Quản lý phiên bản | Git lưu lịch sử tài liệu. Ghi commit ứng dụng, SHA-256 của JAR và phiên bản bộ kiểm tải cho mỗi đợt. |
| Thực thi | [Hướng dẫn chạy trên Kaggle](README.md#2-chạy-trên-kaggle) · [Notebook](notebook/busbooking-architecture-acceptance.ipynb) |
| Bằng chứng | [Baseline Phase 1](phase1-baseline/README.md) · [Báo cáo Phase 2](../docs-improvement/08-verification-and-validation.md#kết-quả-kiểm-tải-trên-bản-chốt) |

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
| Đo riêng | Đăng nhập, độ mới dữ liệu, độ trễ khi khởi động và tác động của tác vụ nền. Mức tự động hóa ghi tại mục 7.3. |
| Loại trừ | Trình duyệt, Nginx, chi phí container của [Docker Compose](../docs-improvement/07-deployment-and-operations.md#73-local-deployment), SMTP thực, Render, Neon, nhiều JVM và tự động mở rộng. |
| Giới hạn kết luận | Năng lực của cấu hình cùng máy đã đo. ASR-05 và tính sẵn sàng dài hạn ở production nằm ngoài đợt này. |

### Cơ sở kiểm thử

| Nguồn | Quyết định được hỗ trợ |
|---|---|
| [Yêu cầu gốc](../docs-upstream/01-overview-and-requirements.md) · FR-12, BR-10 | Khi đặt đồng thời, số ghế và giao dịch đặt vé phải nhất quán. |
| [Yêu cầu Phase 2](../docs-improvement/01-overview-and-requirements.md#131-yêu-cầu-nghiệp-vụ-business-requirements) · BReq-01–04, BReq-06 | Chọn hành trình người dùng, trường hợp tranh chấp và kết quả nghiệp vụ cần kiểm tra. |
| [Yêu cầu kiến trúc](../docs-improvement/02-architecture-drivers.md#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) · ASR-01, 03, 04, 07 | Xác định quy tắc bắt buộc, SLO nội bộ và chỉ số theo dõi. |
| [Hợp đồng API](../docs-improvement/05-api-design.md) và [thiết kế dữ liệu](../docs-improvement/04-database-design.md) | Kiểm tra phản hồi, danh tính chủ vé, chuyển trạng thái, số tiền và tồn ghế trong DB. |
| [Số liệu lịch sử](../docs-improvement/08-verification-and-validation.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | Chọn bài đối chứng và nhận diện sai khác về dữ liệu, môi trường, phiên bản và cách đặt vé. |

## 3. Giả định và ràng buộc

- **Bắt buộc** — Không bán vượt sức chứa, tạo vé trùng, sai tiền hoặc hoàn ghế hai lần. Mọi mức tải đều phải giữ các quy tắc này.
- **Mục tiêu nội bộ** — P95 và tỷ lệ lỗi theo ASR-04 áp dụng cho từng thao tác đã đo. Các ngưỡng này chưa phải cam kết SLA.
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
| Khi kết thúc | Mức đạt từng ASR, giới hạn so sánh, rủi ro còn lại và quyết định | [Chương 08](../docs-improvement/08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) sau khi duyệt |

Giữ riêng kết quả thô và báo cáo tổng hợp. Chỉ chia sẻ dữ liệu giả lập đã rà soát. Loại mật khẩu, token, OTP, DB dump và thông tin cá nhân khỏi bản công bố.

## 6. Danh mục rủi ro

| Rủi ro | Dấu hiệu | Biện pháp |
|---|---|---|
| Bán vượt ghế hoặc mất giao dịch | Tồn âm, lệch tổng, thiếu vé đã trả thành công | Đối soát sau khi chờ các yêu cầu đang xử lý kết thúc. Sai dữ liệu ưu tiên cao nhất. |
| Bộ phát tải bão hòa | CPU cao, trễ lịch, thiếu người dùng ảo (VU) | Ghi lượt không hợp lệ, kiểm tra phân bổ CPU và worker trước khi đo lại. |
| Sai số ở biên cửa sổ | Chênh giữa số hoàn tất đúng hạn và số phản hồi hợp lệ cuối lượt | Báo cáo cả hai theo mục 7.8. Giữ nguyên kết quả gốc. |
| Từ chối nhanh làm đẹp P95 | Nhiều HTTP 409/503 nhưng ít vé được giữ | Báo riêng giao dịch thành công, hết chỗ, quá tải và lỗi kỹ thuật. |
| Hết dữ liệu hoặc thời gian | `FIXTURE_EXHAUSTED`, `BUDGET_EXHAUSTED`, kernel dừng | Lưu checkpoint, ghi phần thiếu. Thay đổi fixture phải bắt đầu thí nghiệm mới. |
| Sai lệch do thứ tự hoặc khởi động | Lượt đầu chậm, P95 thay đổi theo thứ tự chạy | Tách lần đầu, chạy lặp trên JVM mới, đảo thứ tự bản A/B khi có đối chứng. |
| Mẫu ít hoặc dao động lớn | P95 trùng giá trị tối đa, thông lượng thiếu ổn định | Báo số mẫu và khoảng dao động. Chưa xác nhận mức ổn định khi thiếu bằng chứng. |

## 7. Chiến lược kiểm thử

### 7.1. Mục tiêu kiểm thử

| Mục tiêu | Truy vết | Bằng chứng cần có |
|---|---|---|
| Phục vụ tra cứu và đặt vé đúng hạn | BReq-01, 02 · ASR-04 | Độ trễ theo thao tác, số mẫu, lỗi và thông lượng từng mức tải. |
| Bảo toàn giao dịch | BReq-02, 03, 06 · ASR-01 | Kiểm tra trạng thái vé, số tiền, ghế, khóa chống trùng và dữ liệu đã ghi. |
| Duy trì đặt vé trên chuyến thường | BReq-04 · ASR-03 | So sánh từng cặp chuyến thường chạy riêng và chạy cùng chuyến nóng. |
| Xác định giới hạn và khả năng phục hồi | BReq-04 · ASR-04, 07 | Khoảng tải đạt/trượt, số liệu tài nguyên và thời gian phục hồi. |
| Đánh giá cải tiến so với Phase 1 | [Baseline](phase1-baseline/README.md) | Cùng tác vụ, dữ liệu và điều kiện đo. Nếu thiếu, chỉ mô tả từng kết quả. |

### 7.2. Các loại kiểm thử

| Loại | Cách thực hiện | Kết quả cần đọc |
|---|---|---|
| Load Testing | Phát tải theo lịch cố định ở Normal, High, Peak. | Độ trễ và thông lượng khi tải tăng. |
| Concurrency Testing | Tranh ghế cuối, thử lại, hủy đồng thời và đo cặp chuyến thường. | Tính nhất quán và mức ảnh hưởng giữa các chuyến. |
| Capacity Testing | Tìm và xác nhận hai đầu khoảng tải cho từng nhóm thao tác. | Mức cao nhất đã xác nhận đạt, mức kế tiếp đã xác nhận trượt. |
| Stress Testing | Vượt ngưỡng từng bước, theo dõi từ chối và phục hồi. | Dấu hiệu bão hòa, cách suy giảm và toàn vẹn dữ liệu. |
| Spike Testing | Tăng đột ngột rồi trở về mức thấp trên cùng JVM. | Khả năng trở lại SLO sau đỉnh tải. |
| Endurance Testing | Duy trì tải trong 60 phút. | Độ ổn định, lỗi tích lũy và xu hướng tài nguyên. |

Smoke là bước kiểm tra môi trường. Recovery là phép đo sau quá tải. [Scalability Testing theo ASR-05](../docs-improvement/02-architecture-drivers.md#asr-05--khả-năng-mở-rộng) cần thí nghiệm riêng.

### 7.3. Hành vi sử dụng (Operational Profiles)

| Tác nhân và hành trình | Phép đo đang có | Phạm vi cần bổ sung |
|---|---|---|
| GUEST tra cứu | Tìm chuyến, xem chi tiết, lấy địa điểm. Kiểm tra thứ tự, phân trang và nội dung ở tải cố định. | Đo độ trễ hiển thị sau khi giá, tồn ghế hoặc trạng thái thay đổi. |
| USER giữ chỗ | Mỗi yêu cầu giữ một ghế, trả vé `HELD`. Bài nóng thử lại tối đa một lần theo hướng dẫn của API. | Giữ ghế thành công chưa chứng minh đã xác nhận vé. |
| USER quản lý vé | Notebook kiểm tra chức năng. Locust mixed có lịch sử và hủy. | Đo toàn hành trình bằng đăng nhập thực trên nền tải cố định. |
| ADMIN vận hành | Notebook kiểm tra chức năng quản trị và API. | Đo độ mới thống kê và thay đổi chuyến dưới tải. |

**Kịch bản bổ sung để kiểm chứng ASR-04** — Chưa có lệnh tự động chạy trọn bài này trong kit.

1. Dùng tài khoản và chuyến riêng trên nền từng mức tải. Ghi riêng tải bổ sung. Giữ nguyên giới hạn đăng nhập.
2. Chạy đăng nhập → giữ → xác nhận → hủy. Đọc lịch sử ngay sau mỗi lần ghi, kiểm tra chủ vé, mã vé và trạng thái ở phản hồi đầu tiên.
3. Thay đổi giá, tồn ghế và trạng thái chuyến trên dữ liệu đối chứng. Ghi thời điểm API xác nhận ghi, sau đó đọc API tra cứu và dashboard mỗi giây đến khi thấy thay đổi hoặc hết 60 giây. Theo dõi riêng những mẫu chưa cập nhật.
4. Thăm dò 10 chu trình cách nhau 12 giây trong cửa sổ ổn định, lặp 3 lượt mỗi mức. Với 10 mẫu, P95 theo thứ hạng là giá trị lớn nhất. Muốn kết luận về phân vị, lập lượt dài hơn với cỡ mẫu xác định trước và báo độ dao động giữa các lượt.

### 7.4. Mô hình tải (Load Profiles)

#### Các mức tải Phase 2

Theo [điều kiện vận hành giả định](../docs-improvement/01-overview-and-requirements.md#141-điều-kiện-vận-hành), mỗi mức chạy 3 lượt độc lập. Mỗi lượt khởi động một JVM mới. Hai cửa sổ bắt đầu sau khi `/readyz` trả 200. Đo thời gian tới readiness riêng.

| Mức tải | Tốc độ đọc / giữ ghế mỗi giây | 30 giây đầu · đọc / giữ | 120 giây tiếp · đọc / giữ |
|---|---:|---:|---:|
| Normal | 50 / 1 | 1.500 / 30 | 6.000 / 120 |
| High | 200 / 10 | 6.000 / 300 | 24.000 / 1.200 |
| Peak | 500 / 10 | 15.000 / 300 | 60.000 / 1.200 |

- **Tải mở** — [run_read_mix.py](scripts/run_read_mix.py) gửi theo lịch độc lập với phản hồi trước. Trong phần đọc, 60% tìm chuyến, 20% xem chi tiết, 20% lấy địa điểm. Chia đều tìm kiếm theo cặp điểm, điểm đi, điểm đến, ngày, không lọc và trang sâu. Mỗi lượt giữ dùng một chuyến riêng.
- **Tranh ghế** — [run_hotspot_scaling.py](scripts/run_hotspot_scaling.py) chạy 3 lượt độc lập, mỗi lượt 1 JVM và 1 đợt. Đo 20 yêu cầu thường trên 20 chuyến, sau đó đo 20 yêu cầu tương đương cùng 160 yêu cầu tranh 40 ghế. Giữ cùng nội dung và khóa khi thử lại. Thứ tự cố định có thể làm nhóm sau hưởng lợi từ quá trình làm nóng.
- **Tải đóng** — [Locust](scripts/locust_workloads.py) chờ phản hồi rồi nghỉ 0,2–0,6 giây. Khi hệ thống chậm, tốc độ gửi giảm. Số VU mô tả người dùng mô phỏng, không quy đổi trực tiếp thành số tài khoản hay RPS cố định.

| Nhóm Locust | Phân bố thao tác dự kiến |
|---|---|
| `read` | 55% tìm có lọc, 35% chi tiết, 5% danh sách không lọc, 5% địa điểm. |
| `write` | Giữ một ghế trên dữ liệu phân vùng giữa các worker. |
| `mixed` | 65% đọc, 20% giữ chỗ, 10% lịch sử, 5% hủy. Khi chưa có vé để hủy, VU chuyển sang đọc. Báo cáo tỷ lệ thực đo. |
| `hotspot` | Cùng tranh ghế trên các chuyến chung. Bài này tìm giới hạn tải. ASR-03 dùng bài đo cặp riêng. |
| `open-write` | Sau khi xác nhận ngưỡng ghi, lập lịch ở 50%, 80%, 100%, 120% trung vị thông lượng ghi thành công tại mức đạt. Nhịp 2 giây/VU, báo cáo cả lượt trễ lịch. |

### 7.5. Môi trường kiểm thử

| Thuộc tính | Tải cố định và tranh ghế | Notebook smoke và acceptance |
|---|---|---|
| Nền tảng | Kaggle CPU, JDK 21, PostgreSQL 16 ở loopback | Cùng mục tiêu. Xác minh phiên bản DB thực tế trong `environment.json`. |
| JVM | `-Xmx512m`, `Asia/Ho_Chi_Minh` | Mặc định `-Xms256m -Xmx1024m`, UTC |
| CPU | Mặc định dùng chung. Ghi rõ nếu đặt `--client-cpus` hoặc `--isolate`. | `cpu_split` mặc định bật khi có ít nhất 2 CPU khả dụng trên Linux. |
| Cô lập | Script tạo DB tạm trong cluster thử nghiệm và dừng JVM sau mỗi lượt. | [Runtime](scripts/bbtest/runtime.py) tạo cluster và Mailpit riêng, phục hồi snapshot và khởi động lại JVM giữa các lượt độc lập. |

So sánh trong từng cột. Nếu cần đối chứng giữa hai nhóm, phải đồng nhất cấu hình và tải trước khi đo lại. Các đoạn của một spike giữ nguyên tiến trình và dữ liệu.

### 7.6. Dữ liệu kiểm thử

| Bài | Dữ liệu đầu vào |
|---|---|
| Smoke | 5 USER tạo tải, 100 chuyến. |
| Load | 10.000 USER, 50.000 chuyến × 40 ghế, 100 tuyến từ 10 điểm đi và 10 điểm đến. Chạy `ANALYZE` sau khi nạp. |
| Tranh ghế 1 đợt | 180 USER, 100 chuyến được tạo. Mỗi cặp sử dụng 1 chuyến nóng và 40 chuyến thường riêng biệt. |
| Acceptance | 10.000 USER, 50.000 chuyến × 40 ghế, 100 tuyến theo [fixture mặc định](scripts/bbtest/fixtures.py). |

- Khởi tạo DB trống bằng Flyway của từng JAR (Phase 2 hiện dùng V1–V13). Không trộn seed demo hoặc dữ liệu production. Tạo dữ liệu ngoài khoảng đo.
- Dự trù tài khoản và ghế cho cả giai đoạn tăng tải, làm nóng, ổn định và đo. Không bổ sung ghế giữa lượt.
- Tải dùng tài khoản mô phỏng đã chuẩn bị trước. Chỉ tính độ trễ đăng nhập khi thực sự gọi API đăng nhập.

### 7.7. Công cụ kiểm thử

| Công cụ | Trách nhiệm |
|---|---|
| [Notebook](notebook/busbooking-architecture-acceptance.ipynb) và [runner](scripts/run_acceptance.py) | Khởi tạo môi trường, kiểm tra chức năng, điều phối Locust và đóng gói bằng chứng. |
| [Cấu hình](config/acceptance.yaml) và [smoke](config/smoke.yaml) | Lưu SLO, thời lượng, tải, fixture, ngân sách và số lần xác nhận. Lưu cấu hình đã hợp nhất theo lượt. |
| aiohttp, Locust, Requests | Phát tải cố định, mô phỏng VU và tạo đợt tranh ghế. Xem [phiên bản](requirements-kaggle.txt). |
| [psutil và PostgreSQL](scripts/bbtest/telemetry.py) | Theo dõi CPU, RSS, luồng, I/O, hoạt động DB và chờ khóa trong notebook. |
| [Đối soát](scripts/bbtest/fixtures.py), [chấm ASR-03](scripts/assess_hotspot.py) | Xác minh giao dịch và tiêu chí từng cặp. |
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
| Năng lực | VU và thông lượng thành công tại hai đầu khoảng tải | Tính trung vị, min–max và độ lệch chuẩn tương đối (RSD) giữa các lần lặp. Không lấy trung bình P95 của worker. |

**Biên cửa sổ** — Ở 500 lượt đọc/s, lượt cuối chỉ còn 2 ms trước mốc 30 giây. Nếu mọi phản hồi mất đúng 5 ms, 14.998 lượt sẽ hoàn tất trong cửa sổ và 2 lượt sau đó. Đây là ví dụ tính toán. Ghi riêng số hoàn tất đúng cửa sổ và số mẫu hợp lệ sau khi chờ phản hồi (drain). Không cộng ngược mẫu trễ vào thông lượng đã công bố.

### 7.9. Tiêu chí nghiệm thu

Chấm từng lượt theo thứ tự dưới đây. Giữ nguyên mã thoát, trạng thái và số liệu thô của công cụ bên cạnh nhận định của nhóm.

| Thứ tự | Tiêu chí | Điều kiện kết luận |
|---|---|---|
| 1 | ASR-01 · Toàn vẹn | Đối soát vé đã trả thành công, chủ vé, tiền và tồn ghế. Với bài đo cặp, đối chiếu cả chuyến và khóa chống trùng. Bất kỳ sai lệch đã xác minh nào đều làm bài thất bại. |
| 2 | Hiệu lực phép đo | Đủ mẫu, đúng cấu hình, không hết fixture, không bão hòa bộ phát tải, đối soát có kết quả. Thiếu bằng chứng thì chưa kết luận về backend. Cleanup cần trạng thái PASS ghi sau khi dừng tiến trình. |
| 3 | ASR-04 · Độ trễ và lỗi | P95 từng nhóm tìm chuyến, chi tiết, địa điểm ≤ 300 ms. P95 giữ ghế thường, xác nhận, hủy và đăng nhập ≤ 500 ms. Lỗi ngoài dự kiến ≤ 0,1%. Vi phạm hợp đồng luôn thất bại. |
| 4 | Tải cố định | Kiểm tra riêng `latency_pass`, `throughput_pass`, `accounted`, `generator_valid` và `reconciled`. Chấm tốc độ theo số phản hồi hợp lệ cuối lượt của từng nhóm được lên lịch. Yêu cầu đủ mẫu và không có lỗi. Ghi riêng `wall_clock_throughput_pass` để đối chiếu số hoàn tất trong cửa sổ. Chốt mức tải khi 3/3 lượt đạt. |
| 5 | ASR-03 · Tranh ghế | Cả 3 cặp đạt `burst_checks_pass`. Mỗi nhóm thường giữ được 20/20 ghế, P95 ≤ 500 ms. Kiểm tra đủ phản hồi và lý do từ chối. Nếu báo hết ghế trong bài mỗi yêu cầu một ghế, không hủy hay hết hạn, tồn cuối phải bằng 0. |
| 6 | Capacity | Hai đầu khoảng được xác nhận lặp lại. Khi `confirmed=true` nhưng `stable=false`, chỉ báo khoảng đã quan sát. Báo cáo tự động chỉ xác nhận năng lực khi RSD thông lượng thành công ở mức đạt ≤ 10%. |
| 7 | Spike và phục hồi | Đạt số VU và có đủ dữ liệu, gồm kết quả của mọi yêu cầu đã bắt đầu, ở cả ba giai đoạn. Đối soát đúng, tải thấp trước và sau đỉnh đạt SLO. Sau chuỗi này, trong tối đa 120 giây cần 5 lần liên tiếp gọi `/api/users/me` trả 200 với độ trễ ≤ 300 ms mỗi lần. |
| 8 | Endurance | Đo đủ 60 phút, duy trì tải mục tiêu, đạt SLO và đối soát đúng. So sánh 10 phút đầu và cuối về CPU, RSS, chờ DB. Ghi tín hiệu suy giảm chưa giải thích được. |

**Kiểm tra toàn vẹn**

- Với từng chuyến, ghế còn lại + tổng số ghế của vé `HELD` và `CONFIRMED` bằng sức chứa. Tồn nằm trong khoảng từ 0 tới sức chứa.
- Chuyến đã hủy không còn vé giữ hoặc xác nhận. Tổng tiền mỗi vé bằng đơn giá nhân số lượng. Kiểm tra yêu cầu lặp theo cùng khóa khi bài có thử lại.
- Với chuyến nóng, tách `409 INSUFFICIENT_SEATS` và `503 SERVICE_UNAVAILABLE` có `Retry-After` hợp lệ. Báo riêng tỷ lệ từ chối lần đầu và sau thử lại. `503` trên chuyến thường là lỗi ngoài dự kiến.

**Hiệu lực và giới hạn**

- Tải cố định mất hiệu lực khi CPU client vượt 90%, có thời điểm gửi sớm hoặc hơn 5% lượt trễ lịch trên 100 ms. Với Locust, kiểm tra mẫu CPU, độ trễ vòng lặp và VU theo [bộ tổng hợp](scripts/bbtest/runner.py). Với bài tranh ghế, ghi cách phân CPU và giới hạn quan sát client.
- P99 nóng 2 giây và mức tăng P95 thường 20% là mốc theo dõi. Tính mức tăng theo cặp bằng `(P95 cùng / P95 riêng − 1) × 100%`.
- Ngân sách theo dõi độ mới tồn ghế là 30 giây ở Normal, 60 giây ở High và Peak. Giá và thống kê ADMIN là 60 giây, trạng thái chuyến hủy là 30 giây. Yêu cầu đọc ngay vé vừa ghi vẫn bắt buộc.
- Nếu độ trễ đạt nhưng thông lượng thiếu, ghi rõ hai kết quả. Giữ nguyên các kết luận lịch sử đã chấm theo thời điểm hoàn tất. Bài phát thêm 510 lượt đọc/s chỉ kiểm tra dư địa tại mục tiêu 500. Giữ nguyên kết luận của bài 500.

### 7.10. Quy trình thực hiện

Thực hiện theo [hướng dẫn chạy trên Kaggle](README.md#2-chạy-trên-kaggle) và [lịch từng đợt](#10-lịch-thực-hiện). Runner có thể tiếp tục thu bằng chứng sau lỗi chức năng. Chỉ dùng các lượt đó để chẩn đoán.

#### Cách tìm ngưỡng và đo tải dài

| Giai đoạn | Thiết kế theo [cấu hình mặc định](config/acceptance.yaml) |
|---|---|
| Thăm dò | Từng workload bắt đầu ở 20 VU, tốc độ tăng 50 VU/s. Tăng mức khoảng 1,6 lần đến khi vi phạm. Nếu chưa có mức đạt, giảm tải để tìm cận dưới. |
| Thu hẹp | Chia đôi khoảng đạt/trượt tới độ phân giải khoảng 5%, tối thiểu 1 VU. Thử thêm 2 mức cao hơn, mỗi lần tăng khoảng 10%. Nếu mức cao hơn lại đạt, ghi nhận mâu thuẫn. |
| Xác nhận | Luân phiên hai đầu khoảng 3 lần mỗi đầu. Cận dưới đạt cả 3, cận trên vượt SLO hoặc quá tải cả 3. Chưa xác nhận nếu có mâu thuẫn, hết ngân sách trước khi đủ lượt hoặc client quá tải. |
| Phục hồi | Sau lượt thăm dò quá tải, đo trước khi khởi động lại hoặc phục hồi snapshot. Kiểm tra một API hoạt động trở lại chưa đủ chứng minh đã xử lý hết hàng đợi. |
| Spike | Chọn mức VU đạt đã xác nhận, ưu tiên `mixed`. Chạy 20% trong 60 giây → 200% trong 60 giây → 20% trong 120 giây. Giữ nguyên trạng thái trong chuỗi. |
| Endurance | Chạy riêng ở 65% mức đã chọn. Nếu dùng workload khác `mixed`, ghi tên thực tế. Khi chưa có mức xác nhận, ghi chưa đủ bằng chứng. |
| Ghi theo lịch | Chạy `open-write` sau tải dài khi còn ngân sách và có mức ghi đã xác nhận. Ghi tốc độ đặt lịch, thực gửi, thành công và số lượt trễ. Mọi lỗi hợp đồng và toàn vẹn đã quan sát đều chặn kết quả đạt của suite. |

#### Đối chứng Phase 1 và Phase 2

- [Baseline lịch sử](phase1-baseline/README.md) dùng Locust 20 VU, 60 giây từng bài, 5 chuyến cho đọc và 1.000 chuyến cho đặt trực tiếp. Commit tạo JAR chưa xác minh. [Mốc `919bcef`](results/phase2-before-after.json) là thí nghiệm khác.
- Muốn tái lập, kiểm tra JAR theo [manifest](phase1-baseline/results/busbooking_baseline/manifest.json). Dùng cùng tài nguyên, phiên bản công cụ, dữ liệu nghiệp vụ, tải, thời gian nghỉ và khoảng đo. Tách DB từng bản. Chạy ba cặp AB, BA, AB với A là Phase 1.
- Với đọc, tái lập tỷ lệ danh sách/chi tiết 3:1 và so kết quả tương đương. Với ghi, đo từ yêu cầu đầu đến vé xác nhận, gồm giữ và xác nhận ở Phase 2. Báo vé xác nhận/s và tỷ lệ thành công. Cần kịch bản thích ứng với từng hợp đồng API.
- Không dùng trực tiếp script A/B cùng schema cho hai phase khác hợp đồng. Không chia tải gửi 500 lượt/s của Phase 2 cho 48,01 lượt/s quan sát ở Phase 1 để tính hệ số tăng tốc.

## 8. Hoạt động và dự toán

| Hoạt động | Thời lượng hoặc ngân sách |
|---|---|
| Smoke | 4 bài × 5 giây đo. Ngân sách phần runner 900 giây. |
| Tải cố định | 3 mức × 3 lượt × 150 giây = 22 phút 30 giây đo thuần. |
| Tranh ghế | 3 lượt độc lập. Ghi thời gian thực tế gồm khởi động, thử lại và đối soát. |
| Luồng bổ sung | 3 mức × 3 lượt × 120 giây ổn định = 18 phút, cộng thời gian tăng tải và theo dõi cập nhật. |
| Tìm ngưỡng | Mỗi mức thăm dò 60 giây làm nóng + 30 giây ổn định + 120 giây đo. Ngân sách thăm dò 90 phút mỗi workload. |
| Xác nhận | Mỗi lượt 180 giây làm nóng + 30 giây ổn định + 300 giây đo. Tổng ngân sách mỗi workload gồm thăm dò và xác nhận là 3 giờ. |
| Spike và tải dài | 4 phút spike, tối đa 2 phút kiểm tra phục hồi sau spike và 60 phút đo endurance. |

Ngân sách chung của runner là 39.600 giây (11 giờ). Bốn workload có thể cần tới 12 giờ theo hạn mức riêng, trước cả tải dài. Kiểm tra thời gian phiên, chi phí khởi tạo, ramp-up, drain và dung lượng đĩa trước khi chạy. Khi thiếu ngân sách, giữ kết quả từng phần và lập đợt bổ sung riêng. Không ghép các phiên rút gọn thành một lượt nghiệm thu đầy đủ.

## 9. Phân công trách nhiệm

| Vai trò | Trách nhiệm |
|---|---|
| Người lập kế hoạch | Chốt phạm vi, mục tiêu, dữ liệu, ngưỡng và giới hạn trước khi chạy. |
| Người thực hiện | Ghi cấu hình, thực thi, theo dõi tải, xuất bằng chứng, kiểm tra cleanup. |
| Người kiểm tra kết quả | Đối chiếu dữ liệu, xác minh phép so sánh và tái kiểm tra các lượt bất thường. |
| Người duyệt | Quyết định phạm vi được công bố, ghi nhận ngoại lệ và phần chưa kiểm chứng. |

Ghi người phụ trách thực tế trong hồ sơ đợt chạy. Một người có thể đảm nhiệm nhiều vai trò trong phạm vi đồ án.

## 10. Lịch thực hiện

| Đợt | Điều kiện bắt đầu | Đầu ra để chuyển bước |
|---|---|---|
| A · Chuẩn bị và smoke | Có JAR và kit đã kiểm tra | Dấu vết phiên bản, môi trường và smoke đạt. |
| B · Nghiệm thu theo mức tải | Smoke đạt, chọn chế độ `fixed` | 9 báo cáo tải cố định, 3 báo cáo tranh ghế và kết quả luồng bổ sung nếu đã triển khai. |
| C · Ngưỡng và ổn định | Có phiên riêng đủ ngân sách dự kiến | Khoảng tải, spike, phục hồi, endurance và các phần còn thiếu. |
| D · Đối chứng | Có đủ hai bản và tác vụ tương đương | Kết quả từng cặp hoặc lý do chưa thể so sánh. |
| E · Tổng kết | Đã thu và kiểm tra bằng chứng | Báo cáo có phạm vi, kết luận theo ASR và giới hạn sử dụng. |

### Mẫu báo cáo kết thúc

Ghi ngày, mã lượt, phiên bản, môi trường, nguồn kết quả và thay đổi so với kế hoạch. Mỗi dòng tương ứng một thao tác trong một cửa sổ của một lượt.

| Bài / lượt | Cửa sổ | Thao tác | Theo lịch / bắt đầu | Hoàn tất / thành công | P95 / P99 (ms) | Lỗi / từ chối | Đối soát | Kết luận |
|---|---|---|---|---|---|---|---|---|
| … | … | … | … | … | … | … | … | … |

- Tổng hợp số lượt đạt trên số đã chạy, trung vị và min–max. Giữ nguyên số mẫu, lần đo thiếu và lý do loại. Ghi “chưa đo” khi công cụ không cung cấp chỉ số.
- Khi cập nhật [ma trận ASR](../docs-improvement/08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr), dùng **Đạt trong kịch bản**, **Chưa đạt**, **Một phần** hoặc **Chưa đo**. Ghi rõ điều kiện vi phạm và phần chưa đủ bằng chứng.
- `PASS_WITH_DECLARED_LIMITATIONS` chỉ phản ánh các điều kiện của [báo cáo notebook](scripts/bbtest/report.py). Đối chiếu riêng bài tải cố định, cặp tranh ghế, độ mới dữ liệu, độ ổn định và đối chứng trước khi công bố.
