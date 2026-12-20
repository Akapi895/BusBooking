# Phụ lục chương 08 · Lịch sử kiểm tải local

[Quay lại đánh giá hiệu năng](../08-verification-and-validation.md#84-đánh-giá-hiệu-năng)

Mã ASR trong phụ lục theo [danh mục hiện tại](../02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability). Các phép đo lịch sử giữ nguyên dữ liệu và điều kiện chạy. Chỉ dùng các cặp sau 30 giây tải Normal để [nghiệm thu ASR-02](../08-verification-and-validation.md#kết-quả-ở-trạng-thái-ổn-định).

Các phép đo dưới đây phục vụ việc phân tích từng thay đổi trong quá trình phát triển. Cụm từ “bản chốt” trong phụ lục chỉ mốc local `9932085` ngày 15/12/2026. Các mốc Flyway trước khi gộp được giữ theo thời điểm đo.

- [Đối chiếu với baseline Locust](#đối-chiếu-hiệu-năng-phase-1-và-phase-2)
- [Tranh ghế và xử lý đồng thời](#tranh-ghế-và-xử-lý-đồng-thời)
- [Tài nguyên và truy vấn đọc](#quản-lý-tài-nguyên-ứng-dụng)
- [Đăng nhập và thu hồi ghế](#kiểm-chứng-thu-hồi-ghế-và-khởi-động-đăng-nhập)
- [Kế hoạch truy vấn SQL](#kế-hoạch-truy-vấn-sql)
- [Baseline API](#baseline-hiệu-năng-api)

## Đối chiếu hiệu năng Phase 1 và Phase 2

**Kết luận tại thời điểm đo.** Phép đo trên bản chốt xác nhận hệ thống phục vụ tải đọc và giữ ghế trên 50.000 chuyến, duy trì đặt vé chuyến thường khi có tranh ghế và tự động hoàn trả ghế hết hạn dưới tải. Các kết quả áp dụng cho kịch bản đã đo.

| Mốc đối chiếu | Thiết lập và số liệu tham chiếu |
|---|---|
| **Baseline Phase 1** · 27/10/2026 | Kaggle CPU, Locust với tải theo người dùng ảo. Ở mức 20 VU và 60 giây mỗi bài, đọc chuyến đạt 48,01 lượt/s, P95 6 ms trên 5 chuyến. Đặt vé trực tiếp đạt 47,21 lượt/s, P95 25 ms trên 1.000 chuyến. Hai bài chạy riêng, đều không ghi nhận lỗi Locust. Số lượt/s lấy từ snapshot CSV. [Baseline Phase 1](../../load-tests/phase1-baseline/README.md) |
| **Mốc local `919bcef`** · 24/11/2026 | Phép đo riêng với 50.000 chuyến. Danh sách không lọc trả toàn bộ 50.000 chuyến, thân JSON trung vị khoảng 23,2 MB. [Baseline hiệu năng API](#baseline-hiệu-năng-api) |
| **Phase 2 được chốt** · `9932085` | Windows local, Java 21, PostgreSQL 16 trong Docker giới hạn 2 CPU và 2 GiB. Tải hỗn hợp mở gửi 500 lượt đọc/s và 10 lượt giữ ghế/s trên 50.000 chuyến, 10.000 tài khoản tải, một JVM với heap 512 MiB. Bộ phát tải và JVM chạy trên các nhóm CPU logic riêng của cùng máy. [Kết quả kiểm tải trên bản chốt](#kết-quả-kiểm-tải-trên-bản-chốt) |

| Hướng cải thiện | Thay đổi ở Phase 2 | Bằng chứng |
|---|---|---|
| **Tìm chuyến và chi phí đọc** | Phân trang giới hạn số dòng trả về, mỗi trang 20 chuyến trong bài Peak. Bản sao danh mục giảm truy vấn ghép tuyến và xe. `compact=true` giảm số trường trong phản hồi danh sách. Tồn ghế và giá vẫn đọc từ Reservation. | Kiểm tải Peak trên 50.000 chuyến đạt P95 đọc cao nhất 20,85 ms. Kịch bản theo luồng frontend dùng `compact=true` và xác thực đúng cấu trúc phản hồi. [Thiết kế truy vấn đọc](../adr/ADR-002-compose-trip-read-models.md) |
| **Xử lý đồng thời và quy trình đặt vé** | Phase 1 đặt vé trực tiếp và khóa dòng chuyến. Phase 2 tách giữ chỗ, xác nhận và hủy, bổ sung khóa chống trùng khi gửi lại và giới hạn chờ theo chuyến. Xác nhận và hủy khóa chuyến trước, vé sau. | 9/9 đợt tranh ghế trên 1–3 JVM đạt tiêu chí ASR-02 tại thời điểm đo. Giữ đủ 40 ghế nóng mỗi đợt, toàn bộ 360 lượt chuyến thường thành công và đối soát từng vé. [Vòng đời vé](../adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [đồng thời và tiếp nhận](../adr/ADR-012-control-booking-concurrency-and-admission.md) |
| **Ghi dữ liệu và sử dụng tài nguyên** | Rút ngắn phần xử lý trong vùng khóa khi xác nhận. Kiểm tra BCrypt ngoài giao dịch và làm nóng đường đăng nhập trước khi nhận tải. | So sánh giữa hai bản Phase 2 cho thấy xác nhận đầu giảm từ 228–321 ms xuống 33–37 ms, lệnh cập nhật ghế cạnh tranh giảm từ 110–141 ms xuống 10–14 ms. [So sánh theo cặp trong Phase 2](#tương-tác-giữa-đăng-nhập-giữ-ghế-và-hàng-đợi) |
| **Xử lý bất đồng bộ** | Thu hồi vé hết hạn theo lô và commit giữa các lô. Hàng đợi gửi thư ghi trong giao dịch và dùng chỉ mục riêng theo nhóm ưu tiên. | Thu hồi đủ 5.000 vé dưới tải hỗn hợp trong khoảng 13,55 giây. So sánh truy vấn SQL trong Phase 2 ở mức 50.000 việc giảm thời gian lấy một việc từ 11,84–25,79 ms xuống 0,09–0,14 ms. [Thiết kế hàng đợi](../adr/ADR-005-use-transactional-email-outbox.md) |

### Kết quả kiểm tải trên bản chốt

Bản đo `9932085`, JAR SHA-256 `30059748343c6bf17a68d587b15c662066dc17eb275421843badf367fab93cd7`. Bài Peak dùng [bộ kiểm tải trong repo](../../load-tests/scripts/run_read_mix.py). Độ trễ đọc trong bảng là P95 cao nhất giữa các nhóm API đọc.

| Kịch bản | Đọc hoàn tất trong cửa sổ | Giữ ghế hoàn tất trong cửa sổ | P95 đọc | P95 giữ ghế |
|---|---:|---:|---:|---:|
| Peak chuẩn · 30 giây sau readiness | 14.998 / 15.000 | 300 / 300 | 20,22 ms | 19,51 ms |
| Peak chuẩn · 120 giây tiếp theo | 59.997 / 60.000 | 1.200 / 1.200 | 20,85 ms | 16,60 ms |
| Compact · 30 giây sau readiness | 14.998 / 15.000 | 300 / 300 | 28,43 ms | 35,41 ms |
| Compact · 60 giây tiếp theo, kèm thu hồi vé | 29.999 / 30.000 | 600 / 600 | 20,65 ms | 16,06 ms |

- **Tải hỗn hợp.** Bài chuẩn nhận đủ 75.000 phản hồi đọc và 1.500 phản hồi giữ ghế hợp lệ sau khi chờ các yêu cầu đang xử lý. Bài compact nhận đủ 45.000 và 900 phản hồi tương ứng. Cả hai không có lỗi API và đối soát đúng dữ liệu. Bộ chấm vẫn báo thiếu lượt đọc hoàn tất trong cửa sổ.
- **Tranh ghế.** Mỗi cấu hình 1–3 JVM chạy ba đợt. Mỗi đợt có 160 yêu cầu tranh 40 ghế và hai nhóm 20 yêu cầu chuyến thường chạy riêng và chạy cùng. P95 chuyến thường cao nhất khi chạy cùng là 417,67 ms. Đợt đầu trên 2 JVM có 12 phản hồi `503` do chờ hết hạn. Sau một lần thử lại, cả 12 nhận kết quả hết ghế. P99 chuyến nóng cao nhất là 2,18 giây. [Cách chấm ASR-02](../../load-tests/scripts/assess_hotspot.py)
- **Đăng nhập và thu hồi ghế.** Bài compact kèm 10 chu trình đặt vé, P95 đăng nhập 371,73 ms và xác nhận 64,27 ms. Tất cả lần đọc lịch sử ngay sau xác nhận đều trả đúng vé. 5.000 vé đến hạn nằm trên 5.000 chuyến riêng, được thu hồi khi hệ thống đang phục vụ tải. Số ghế, phiên và nhật ký đăng nhập khớp khi đối soát.

### Giới hạn so sánh hiệu năng

- **Khác điều kiện đo.** Phase 1 dùng Kaggle và Locust có thời gian nghỉ giữa yêu cầu. Phase 2 phát tải theo tốc độ cố định trên Windows local, dùng fixture và khoảng đo khác. Commit tạo JAR Kaggle chưa được xác minh. Số lượt trong snapshot CSV và console Phase 1 có chênh lệch. Các số liệu mô tả từng bài thử, chưa đủ căn cứ tính tỷ lệ tăng tốc giữa hai phase hay suy ra giới hạn chịu tải.
- **Khác thao tác.** Phase 1 đo đặt vé trực tiếp. Phase 2 đo giữ ghế, xác nhận và hủy theo API riêng. P95 giữ ghế chỉ phản ánh bước giữ chỗ. Số liệu RSS của Phase 1 và heap JVM của Phase 2 cũng đo hai đại lượng khác nhau.
- **Khác phạm vi kết luận.** Phép so sánh theo cặp dùng để đánh giá từng tối ưu bên trong Phase 2. Trên bản chốt, ASR-02 đạt trong kịch bản tranh ghế, ASR-03 mới đạt phần độ trễ và đối soát đã đo. Kiểm tải kéo dài, thông lượng duy trì theo số JVM và thời gian SMTP chấp nhận dưới tồn đọng vẫn cần kiểm chứng riêng. Kết quả local chưa xác nhận hiệu năng trên Render.

## Tranh ghế và xử lý đồng thời

### Tranh ghế sau khi sửa P1

> Các bảng lịch sử giữ số đợt theo cách chấm cũ. Cột **P95 cũ** kết hợp giới hạn 500 ms và mức tăng tối đa 20%. Cột **P99 ≤ 2 s** là chỉ số theo dõi. [Kết quả chấm lại](#đánh-giá-lại-asr-02) tách riêng SLO hiện tại.

Dùng [kịch bản local](../../load-tests/scripts/run_hotspot_scaling.py) với `--clients 160 --regular-clients 20 --retry --bursts 7`. Mỗi đợt có 40 ghế trên chuyến nóng và 20 chuyến thường độc lập. Đo 20 yêu cầu thường trong một giây trước, sau đó lặp với tải nóng trên chuyến mới. Mỗi JVM có heap tối đa 512 MB. Máy Windows chạy cả client, JVM và DB Docker. JAR gốc `c39fc6ce7cfb`, JAR mới `53a9b2aaea54` (tiền tố SHA-256).

Bảng dùng trung vị của bảy phân vị từng đợt, gồm cả đợt đầu. Đơn vị là ms. P99 tính cả thời gian chờ thử lại. Cột cuối đếm số đợt thỏa đồng thời P95 chuyến thường ≤ 500 ms và tăng ≤ 20% so với đối chứng của cùng đợt.

| Bản | JVM | P95 thường chạy riêng | P95 thường khi tranh ghế | P99 nóng | Giữ hết 40 ghế | 503 lần đầu | P95 cũ |
|---|---:|---:|---:|---:|---:|---:|---:|
| Gốc | 1 | 35,84 | 106,25 | 1.593,44 | 299,84 | 137 | 1/7 |
| Gốc | 2 | 35,29 | 157,54 | 506,31 | 314,34 | 2 | 1/7 |
| Mới | 1 | 35,10 | 68,59 | 449,44 | 231,24 | 70 | 2/7 |
| Mới | 2 | 38,01 | 99,99 | 461,43 | 293,20 | 10 | 1/7 |
| Mới | 3 | 39,96 | 136,21 | 513,99 | 359,64 | 1 | 1/7 |
| Thử nghiệm | 1 | 34,52 | 86,84 | 746,56 | 330,96 | 7 | 1/7 |
| Thử nghiệm | 2 | 33,70 | 112,85 | 667,54 | 364,59 | 0 | 1/7 |

Hai dòng thử nghiệm dùng cùng JAR mới với `--per-trip 1 --wait-ms 1000`. So với mặc định mới (2 yêu cầu ghi mỗi chuyến trên mỗi JVM, chờ tối đa 500 ms), cấu hình này giảm số phản hồi 503 lần đầu nhưng làm tăng cả P95 chuyến thường và P99 chuyến nóng. Giữ cấu hình mặc định mới. Hai tham số thay đổi cùng lúc nên chưa thể quy kết tác động cho riêng từng tham số.

Bản gốc có một lỗi kết nối trên một JVM ở đợt thứ 7. Bản mới đối soát đúng 21/21 đợt, 840 ghế nóng, 420 lượt đặt thường trong tải hỗn hợp và 420 lượt đối chứng. Tất cả 81 phản hồi 503 lần đầu ở bản mới xuất hiện trong đợt đầu của mỗi cấu hình. Sau một lần thử lại, chuyến nóng có 840 lượt giữ thành công, 2.520 phản hồi hết ghế và không có lỗi kỹ thuật. Đợt đầu của một và hai JVM có P99 lần lượt 2.190,98 và 2.063,03 ms, vượt mục tiêu 2 giây.

Theo cách chấm cũ, đợt kiểm tra này chưa đạt ASR-02. Trên 1, 2 và 3 JVM, trung vị thời gian trung bình mỗi giao dịch giữ chỗ là 5,23 / 9,92 / 15,89 ms, còn thời gian lấy kết nối Hikari là 0,03 / 0,18 / 0,55 ms. Cần tách máy phát tải và đo riêng thời gian chờ khóa DB để xác định nguyên nhân. Thêm JVM vào cùng máy với một chuyến hữu hạn chưa kiểm chứng được thông lượng duy trì theo AC-06.

### Kiểm tải so sánh trên 1, 2 và 3 JVM

Ngày 14/12/2026, chạy lần lượt A (`914a0d3`, JAR `a9e52876a79f`) và B (JAR `ef66ef045e76`) trên cùng máy Windows. Mỗi JVM có heap tối đa 512 MB. PostgreSQL 16 chạy trong Docker với 2 CPU và 2 GiB RAM. Mỗi cấu hình có 7 đợt, kể cả đợt đầu. [Kịch bản và cách chấm](../../load-tests/scripts/assess_hotspot.py) dùng 160 yêu cầu cho 40 ghế, 20 yêu cầu thường chạy riêng rồi chạy cùng tải nóng và tối đa một lần thử lại.

P95 là trung vị của 7 đợt, P99 và thời gian giữ hết ghế lấy giá trị lớn nhất. Đơn vị là ms. Chấm P95 theo từng cặp trong cùng đợt. Cột 503 đếm lần gửi đầu trong 1.120 yêu cầu nóng.

| Bản | JVM | P95 riêng | P95 hỗn hợp | P99 nóng | Giữ hết ghế | 503 | P99 ≤ 2 s | P95 cũ |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| A | 1 | 36,29 | 88,69 | 2.224,90 | 478,47 | 107 | 4/7 | 1/7 |
| B | 1 | 34,53 | 92,70 | 2.300,35 | 534,58 | 12 | 6/7 | 0/7 |
| A | 2 | 38,82 | 92,06 | 2.465,72 | 810,46 | 112 | 5/7 | 0/7 |
| B | 2 | 36,00 | 119,56 | 746,50 | 568,05 | 0 | 7/7 | 0/7 |
| A | 3 | 36,56 | 219,95 | 2.589,34 | 944,59 | 143 | 4/7 | 0/7 |
| B | 3 | 36,61 | 148,62 | 2.297,04 | 886,45 | 69 | 6/7 | 0/7 |

- **Đối soát** · Mỗi bản có 840 vé `HELD` và 2.520 phản hồi hết ghế sau thử lại. Cả 42 đợt giữ đủ 40 ghế, không phát hiện sai lệch.
- **Quá tải** · Số 503 lần đầu giảm từ 362 xuống 81. B ghi nhận 78 lần quá hạn chờ và 3 lần `db_timeout`. Không còn 503 sau thử lại. Hai lần vượt P99 của B đều ở đợt đầu.
- **Cách chấm cũ** · P95 hỗn hợp của B tối đa 477,26 ms nhưng cả 21 đợt đều tăng hơn 20% so với chạy riêng. Trung vị hỗn hợp tăng trên 1 và 2 JVM, giảm trên 3 JVM.
- **Giới hạn** · Mỗi nhóm thường chỉ có 20 mẫu. Máy phát tải dùng chung tài nguyên với backend và DB. Phép đo này chưa xác minh tỷ lệ quá tải ở tải ngày thường và mùa lễ.

### Cô lập HTTP, kết nối và máy phát tải

Ngày 14/12/2026, chạy lại cùng tải 160 + 20, 7 đợt cho mỗi cấu hình, gồm cả khởi động. [Công cụ kiểm tải](../../load-tests/scripts/run_hotspot_scaling.py) đồng bộ hai tiến trình phát tải. JVM dùng CPU logic 0–7, tải nóng dùng 8–13 và tải thường dùng 14–15. PostgreSQL Docker vẫn dùng chung máy Windows. Mỗi JVM có tối đa 10 kết nối.

- **A** · Cấu hình mặc định của bản B ở phép đo trước, JAR `ef66ef045e76`.
- **B** · Virtual thread cho HTTP, 4 kết nối xác thực và 6 kết nối còn lại cho nghiệp vụ, JAR `1f09c00bf8b2`.
- **C** · Virtual thread cho HTTP, một pool chung như A, JAR `4c6379ec80b4`.

P95 lấy trung vị của 7 đợt. P99 và thời gian giữ hết ghế lấy giá trị lớn nhất, đơn vị ms. Cột 503 đếm lần gửi đầu trên chuyến nóng. Hai cột cuối đếm số đợt đạt từng tiêu chí.

| Bản | JVM | P95 riêng | P95 hỗn hợp | P99 nóng | Giữ hết ghế | 503 | P99 ≤ 2 s | P95 cũ |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| A | 1 | 35,08 | 39,97 | 763,33 | 471,29 | 0 | 7/7 | 4/7 |
| A | 2 | 39,75 | 79,27 | 2403,15 | 759,22 | 49 | 6/7 | 1/7 |
| A | 3 | 36,50 | 122,84 | 2307,48 | 732,62 | 62 | 6/7 | 0/7 |
| B | 1 | 34,81 | 41,27 | 2285,64 | 658,86 | 42 | 6/7 | 2/7 |
| B | 2 | 37,57 | 82,50 | 2444,86 | 708,97 | 69 | 6/7 | 3/7 |
| B | 3 | 39,08 | 166,80 | 2366,38 | 703,70 | 64 | 5/7 | 0/7 |
| C | 1 | 38,66 | 39,69 | 2132,15 | 550,05 | 23 | 6/7 | 4/7 |
| C | 2 | 30,06 | 98,48 | 2451,07 | 698,68 | 65 | 6/7 | 0/7 |
| C | 3 | 35,82 | 104,96 | 732,35 | 555,04 | 0 | 7/7 | 0/7 |

- **Đối soát** · Cả 63 đợt giữ đúng 40 ghế. Không còn 503 sau khi thử lại.
- **Độ trễ** · P95 hỗn hợp cao nhất là 391,89 ms, trong giới hạn 500 ms. Theo mốc tham khảo 20%, A và B có 5/21 đợt mỗi bản trong giới hạn, C có 4/21 đợt. Ở 3 JVM, cả 7 đợt của từng cấu hình đều tăng trên 20%.
- **Chuyến nóng** · A, B và C lần lượt đạt P99 ở 19, 17 và 19 trong 21 đợt. Số phản hồi 503 lần đầu tương ứng là 111, 175 và 88 trên 3.360 yêu cầu mỗi bản.
- **Quyết định** · Giữ A mặc định. B có trung vị thời gian chờ lấy kết nối trung bình mỗi đợt trên 3 JVM là 28,90 ms, so với 4,04 ms ở A. C giảm số 503 ở 3 JVM nhưng tăng ở 1 và 2 JVM. Đã gỡ hai profile thử nghiệm sau khi chọn A.
- **Kiểm thử hồi quy** · 525 test backend và 54 test công cụ kiểm tải đạt. Kiểm tra 353 lớp trong JAR không phát hiện vi phạm ranh giới 9 module. Các số liệu này thuộc JAR thử nghiệm trước khi dọn mã.
- **Giới hạn** · Cấu hình chạy lần lượt trên cùng máy. Mỗi nhóm thường có 20 mẫu. Không suy ra tỷ lệ quá tải ngày thường hay mùa lễ từ kịch bản này.

### Phân tích P95 giữ ghế theo giai đoạn

Giữ phương án A (Tomcat platform thread, HikariCP 10 kết nối/JVM). Ngày 14/12/2026, chạy local với JAR `c9906b1d6803`, 160 yêu cầu nóng và 20 yêu cầu thường. CPU được phân bổ như phép đo cô lập tải phía trên. Hai tiến trình Python và PostgreSQL Docker vẫn chạy trên máy Windows cùng các JVM.

- **Lượt 1** · [Đo theo request](../../load-tests/scripts/analyze_hold_timing.py) từ filter đầu vào đến khi trả phản hồi.
- **Lượt 2** · Lặp lại với cùng JAR, ghi thêm thời gian chuẩn bị HTTP và đọc phản hồi bằng Requests.
- **Thử mở sẵn phiên** · Riêng 3 JVM, gọi `/readyz` trước khi đo trên cả hai nhóm thường, dùng lại cùng HTTP session. Không gộp vào hai lượt chính.

| Lượt | JVM | P95 thường riêng | P95 thường hỗn hợp | P95 cũ | P99 nóng cao nhất |
|---|---:|---:|---:|---:|---:|
| 1 | 1 | 33,63 | 36,97 | 6/7 | 749,13 |
| 1 | 2 | 30,65 | 83,90 | 2/7 | 829,99 |
| 1 | 3 | 35,57 | 100,85 | 1/7 | 667,47 |
| 2 | 1 | 32,81 | 42,82 | 1/7 | 609,58 |
| 2 | 2 | 35,06 | 87,11 | 1/7 | 710,74 |
| 2 | 3 | 35,05 | 121,54 | 0/7 | 765,20 |
| Mở sẵn phiên | 3 | 16,11 | 65,41 | 0/7 | 647,06 |

Đơn vị ms. Hai cột P95 là trung vị của 7 đợt. Mỗi đợt được chấm riêng theo cặp. Ở lượt 1, đợt 5 của 1 JVM có P95 riêng cao bất thường (267,71 ms). Vẫn giữ đợt này trong báo cáo.

**Phân rã độ trễ tại 3 JVM, lượt 2**

Trong mỗi đợt, lấy request thứ 19 sau khi sắp xếp 20 mẫu của từng nhóm theo độ trễ. Tính chênh lệch từng giai đoạn giữa hai request rồi lấy trung bình 7 chênh lệch. Tổng dưới đây khác hiệu hai trung vị ở bảng trên.

| Giai đoạn | Chênh lệch trung bình (ms) |
|---|---:|
| Chuẩn bị HTTP và đọc kết quả sau header | +0,67 |
| Thời gian đến header còn lại ngoài filter | +50,12 |
| Filter, kiểm tra JWT, truy vấn tài khoản và MVC, đã trừ lấy kết nối | +7,23 |
| Lấy kết nối cho xác thực | +10,83 |
| Chờ tiếp nhận giữ ghế | −0,13 |
| Lấy kết nối để mở giao dịch | +12,03 |
| Mở giao dịch, xác thực đầu vào, kiểm tra ghế, xử lý khóa, trừ ghế và ghi vé | +8,04 |
| Kết thúc giao dịch | +10,57 |
| Xử lý phản hồi trong filter | −0,87 |
| **Tổng** | **+98,49** |

- Phần còn lại ngoài filter tăng mạnh nhất ở đợt 1, 2 và 6. Ở lượt 1, 3 JVM cũng ghi nhận trung bình 60,30 ms trong tổng tăng 70,06 ms ở ngoài filter, bao gồm cả xử lý phía client.
- Đợt 3 và 4 tăng nhiều nhất ở bước lấy kết nối xác thực. Đợt 5 tăng 54,89 ms ở bước kết thúc giao dịch. Đợt 7 tăng 81,04 ms khi lấy kết nối mở giao dịch. Chưa có dấu hiệu hàng đợi tiếp nhận giữ ghế là nguyên nhân chính ở các request thường này.
- Mở sẵn phiên làm giảm P95 quan sát được ở cả hai nhóm. Phép thử thay đổi cả trạng thái kết nối và mức độ khởi động của server. Chưa tách được thời gian bắt tay TCP, chờ Tomcat và lập lịch của hệ điều hành.
- **Kiểm thử hồi quy** · 526 test backend và 56 test công cụ kiểm tải đạt. Kiểm tra 357 lớp trong JAR không phát hiện vi phạm ranh giới 9 module.
- **Cách chấm cũ** · 42/42 đợt chính giữ đúng 40 ghế, không có 503 và đạt P99 nóng. Có 11/42 đợt đạt tiêu chí P95 cũ. Chưa kiểm chứng tỷ lệ từ chối ngày thường và mùa lễ.

### Kiểm tải sau tối ưu xử lý đồng thời

Ngày 14/12/2026, dùng [kịch bản local](../../load-tests/scripts/analyze_hold_timing.py) với `--request-timing --isolate --retry --clients 160 --regular-clients 20 --bursts 7 --backends 1 2 3`. Giữ Tomcat với platform thread, một pool 10 kết nối mỗi JVM, heap 512 MB và PostgreSQL 16 giới hạn 2 CPU, 2 GiB. Cùng một máy Windows, tách CPU logic của JVM và hai tiến trình phát tải. Mỗi cấu hình dùng DB tạm mới.

- **Trước** · JAR `c9906b1d6803` của phép đo theo request, chạy lại làm đối chứng.
- **Sau** · JAR `363980df9c9d` giới hạn xác thực, kiểm tra hạn mức trước khóa và sau khóa, đọc lại khóa còn hiệu lực mà không cập nhật dòng, giới hạn chờ theo chuyến và chỉ giảm đồng thời khi có lỗi tranh khóa.
- **Hai thử nghiệm trung gian** · Xử lý tuần tự mọi yêu cầu đã phải chờ theo chuyến (`ffa6b6ecb50e`) có 31 phản hồi 503 lần đầu. Cho phép kiểm tra song song sau khi thiếu ghế và dùng chung chỗ chờ giữa hai bước (`69bf956d575c`) có 85. Hai bản này không còn là cấu hình cuối.

P95 là trung vị của 7 đợt, P99 và thời gian giữ hết ghế là giá trị lớn nhất (ms). Tính cả đợt đầu. Cột 503 đếm lần gửi đầu trong 1.120 yêu cầu nóng. Chấm P95 theo từng cặp.

| Bản | JVM | P95 riêng | P95 hỗn hợp | P99 nóng | Giữ hết ghế | 503 | P95 cũ |
|---|---:|---:|---:|---:|---:|---:|---:|
| Trước | 1 | 30,10 | 36,56 | 680,13 | 419,93 | 0 | 3/7 |
| Sau | 1 | 35,09 | 33,52 | 603,14 | 439,06 | 0 | 5/7 |
| Trước | 2 | 33,92 | 68,38 | 723,67 | 498,49 | 0 | 2/7 |
| Sau | 2 | 34,18 | 73,71 | 2309,73 | 611,17 | 40 | 2/7 |
| Trước | 3 | 35,35 | 102,39 | 1657,59 | 561,93 | 4 | 1/7 |
| Sau | 3 | 36,34 | 98,78 | 1657,32 | 568,55 | 3 | 1/7 |

- **Đối soát** · Mỗi bản có 840 lượt giữ thành công, 2.520 phản hồi hết ghế sau thử lại và 840 lượt thường thành công (420 chạy riêng, 420 hỗn hợp). Không có sai lệch ghế hoặc 503 sau thử lại.
- **Tranh khóa** · Ở 3 JVM, số 503 do lỗi khóa giảm từ 4 xuống 3. Ở 2 JVM, đợt đầu bản sau phát sinh 40 phản hồi 503 do hết thời gian chờ theo chuyến. P99 gồm cả thời gian thử lại.
- **Cô lập tải** · Ở 3 JVM, thời gian chờ lấy kết nối xác thực trung bình của 140 request thường khi chạy hỗn hợp giảm từ 0,84 xuống 0,15 ms. Bước chờ xác thực mới mất trung bình 1,05 ms. Giảm chờ trong pool chưa chứng minh được cải thiện toàn luồng.
- **Đo lại 2 JVM** · Chạy bản sau trước, rồi bản đối chứng. Cả hai đạt P99 nóng 7/7 đợt và không phát sinh 503. Trung vị P95 hỗn hợp của bản sau là 87,54 ms (P95 cũ đạt 2/7 đợt), bản đối chứng là 54,71 ms (P95 cũ đạt 1/7 đợt). Docker khởi động lại giữa hai lượt. Loại lần chạy dở, giữ kết quả chạy lại đủ 7 đợt riêng với phép so sánh chính.
- **Kiểm thử hồi quy** · 534 test backend và 56 test công cụ kiểm tải đạt. Kiểm tra 360 lớp trong JAR không phát hiện vi phạm ranh giới 9 module.
- **Cách chấm cũ** · Số đợt đạt đồng thời hai điều kiện P95 tăng từ 6 lên 8 trên 21. Số đợt P99 nóng ≤ 2 giây giảm từ 21 xuống 20.

### Đánh giá lại ASR-02

*Ngày đánh giá 15/12/2026*

**Quyết định** · Giữ bản trước tối ưu (A, `c9906b1d6803`) theo [ADR-012](../adr/ADR-012-control-booking-concurrency-and-admission.md). Bản sau (`363980df9c9d`) là phương án thử nghiệm. Cả hai đạt các tiêu chí được kiểm tra tại thời điểm đó. Báo cáo cũ thiếu kết quả đối soát từng vé với yêu cầu gốc. Xem [lần đo lại với đầy đủ bằng chứng](#kiểm-tải-so-sánh-sau-khi-sửa-bộ-chấm-asr-02).

**Kiểm tra sau khi gỡ hai profile thử nghiệm** · Ngày 15/12/2026, `mvn verify` đạt 525/525 kiểm thử backend. Bộ kiểm tải đạt 59/59 kiểm thử. JAR `6761f0da55c0` giữ nguyên mã thực thi của Reservation so với A. Hai đợt kiểm tra nhanh Request Timing trên 1 JVM đều giữ đủ 40 ghế, trả 120 phản hồi hết ghế, phục vụ đủ 20/20 yêu cầu thường ở mỗi nhóm và đạt P95. Bảng so sánh bên dưới dùng dữ liệu đã lưu trước khi gỡ profile.

Dùng [bộ chấm ASR-02](../../load-tests/scripts/assess_hotspot.py) trên các tệp `summary.json` của JAR `c9906b1d6803` (trước) và `363980df9c9d` (sau). Mỗi ô độ trễ là giá trị lớn nhất trong 7 đợt, gồm cả đợt đầu. Mỗi cặp số theo thứ tự **trước → sau**.

| JVM | P95 thường hỗn hợp (ms) | Đợt đạt P95 cả hai nhóm | P99 nóng (ms) | 503 nóng lần đầu |
|---:|---:|---:|---:|---:|
| 1 | 75,80 → 130,92 | 7/7 → 7/7 | 680,13 → 603,14 | 0 → 0 |
| 2 | 190,02 → 253,14 | 7/7 → 7/7 | 723,67 → 2.309,73 | 0 → 40 |
| 3 | 198,56 → 222,36 | 7/7 → 7/7 | 1.657,59 → 1.657,32 | 4 → 3 |

- **Đạt trong kịch bản local** · Cả hai bản đạt 21/21 đợt về đối soát, phản hồi và P95 ≤ 500 ms ở cả nhóm riêng và hỗn hợp. Mỗi bản giữ thành công 420/420 lượt thường khi có tranh ghế. Mỗi đợt giữ đủ 40 ghế. Không còn 503 sau thử lại.
- **Điểm cần theo dõi** · Bản sau có 43/3.360 phản hồi nóng 503 lần đầu so với 4/3.360 ở bản trước. Đợt đầu trên 2 JVM chiếm 40 lần và có P99 trên 2 giây. P95 hỗn hợp tăng trên 20% ở 13/21 đợt của bản sau. Chưa có bằng chứng cải thiện đồng đều.
- **Phép đo trước đó** · Ở phần kiểm tải 1–3 JVM, cả A và B đạt 21/21 đợt mỗi bản. Ở phần cô lập tải, A, B và C cũng đạt 21/21 đợt mỗi bản. Hai lượt phân tích theo giai đoạn đạt 21/21 đợt mỗi lượt. Không gộp các JAR, lần chạy lại hoặc môi trường khác nhau.
- **Giới hạn** · Dữ liệu thu ngày 14/12/2026 trên cùng một máy. Mỗi nhóm thường chỉ có 20 yêu cầu mỗi đợt. Chưa suy ra tỷ lệ từ chối theo mùa hoặc khả năng tăng thông lượng khi thêm JVM.

### Kiểm tải so sánh sau khi sửa bộ chấm ASR-02

**Ngày 15/12/2026** · Cả hai bản đạt **21/21 đợt** theo [tiêu chí ASR-02](../02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng). Số liệu trong bảng theo thứ tự **A → B**, tính cả đợt đầu.

- **A** · JAR đối chứng `c9906b1d6803`.
- **B** · JAR hiện tại `8bfbc8f9591a`, giữ cơ chế xử lý đồng thời của A sau khi gỡ hai profile thử nghiệm và đổi tên phương thức kiểm tra tồn ghế.
- **Môi trường** · Một máy Windows, PostgreSQL 16 trong Docker (2 CPU, 2 GiB), heap tối đa 512 MiB/JVM, profile `dev,request-timing`. CPU 0–7 cho backend, 8–13 cho tải nóng và 14–15 cho tải thường.
- **[Kịch bản](../../load-tests/scripts/run_hotspot_scaling.py)** · 7 đợt mỗi cấu hình. Đo riêng 20 lượt thường, sau đó đo 20 lượt thường đồng thời với 160 lượt tranh 40 ghế. Thử lại tối đa một lần theo `Retry-After`.

| JVM | Trung vị P95 thường hỗn hợp (ms) | P95 thường riêng cao nhất (ms) | P95 thường hỗn hợp cao nhất (ms) | P99 nóng cao nhất (ms) | 503 nóng lần đầu |
|---:|---:|---:|---:|---:|---:|
| 1 | 29,48 → 35,36 | 35,22 → 38,03 | 156,88 → 131,46 | 638,75 → 635,61 | 0 → 0 |
| 2 | 65,20 → 76,16 | 67,10 → 68,25 | 164,62 → 192,78 | 638,25 → 735,70 | 0 → 0 |
| 3 | 115,15 → 93,55 | 82,38 → 64,97 | 345,08 → 368,36 | 817,43 → 801,84 | 0 → 0 |

- **Đối soát mỗi bản** · 840 lượt giữ thành công trên chuyến nóng, 2.520 lượt hết ghế và 840/840 lượt thường thành công. Mỗi đợt giữ đủ 40 ghế. Cả 1.680 vé khớp tài khoản, chuyến và khóa chống trùng. Không có lỗi ngoài dự kiến hoặc phản hồi 503 ngay từ lần gửi đầu.
- **Độ trễ** · P95 thường tăng trên 20% so với chạy riêng ở 16/21 đợt của A và 16/21 đợt của B. P95 cả hai nhóm vẫn trong ngưỡng 500 ms. Chạy A trước B trên cùng máy một lần nên chưa kết luận bản nào nhanh hơn hoặc thông lượng tăng khi thêm JVM.
- **Kiểm thử** · Backend đạt 524/524 sau khi gộp hai ca kiểm tra hết thời gian chờ khóa PostgreSQL. Bộ kiểm tải đạt 66/66.

## Các phép đo theo cơ chế tối ưu

### Quản lý tài nguyên ứng dụng

**Kiểm tra ngày 15/12/2026** · [ADR-009](../adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt) giới hạn BCrypt trên một JVM. So sánh JAR A `8bfbc8f9591a` và B `cc948a25ee86` theo thứ tự A–B–B–A. Mỗi lượt khởi động một JVM mới.

- **Môi trường** · Java 21, 4 CPU logic, heap tối đa 512 MiB, HikariCP tối đa 10 kết nối. PostgreSQL 16 local, 5.000 chuyến, 100 USER giả lập.
- **Kịch bản** · Gửi 200 lượt tìm chuyến không lọc và 10 lượt giữ ghế mỗi giây trong 8 giây. Làm nóng 4 giây, sau đó hai cửa sổ 2 giây lần lượt có 2 và 8 USER đăng nhập đồng thời. Dùng đúng mật khẩu của tài khoản giả lập, không thử lại.
- **Hiệu chỉnh** · Phương án thử với 2 phép BCrypt, không chờ, từ chối 6/8 lượt đăng nhập ở cả hai lần đo. B cho phép 3 phép chạy đồng thời, tối đa 6 luồng chờ và giới hạn chờ 300 ms mỗi phép.

| Cửa sổ có 8 lượt đăng nhập | A lần 1 | B lần 1 | B lần 2 | A lần 2 |
|---|---:|---:|---:|---:|
| Đăng nhập thành công | 8/8 | 8/8 | 8/8 | 8/8 |
| Đăng nhập chậm nhất (ms) | 322,19 | 319,93 | 294,89 | 346,31 |
| P95 tìm chuyến (ms) | 19,90 | 19,59 | 14,33 | 23,40 |
| P95 giữ ghế (ms) | 25,76 | 25,64 | 25,03 | 30,00 |

- **Đối soát** · Mỗi bản đạt 3.200/3.200 lượt tìm, 160/160 lượt giữ ghế và 20/20 lượt đăng nhập. Số phiên, mã vé, tài khoản, chuyến, khóa chống trùng và tồn ghế khớp DB. Không ghi nhận timeout lấy kết nối.
- **Kiểm thử** · [Quá tải và phục hồi](../../src/test/java/com/example/busbooking/api/PasswordCapacityIntegrationTest.java) kiểm tra phản hồi `503`, `Retry-After` và số phép đang chạy. [Thiết lập 2FA](../../src/test/java/com/example/busbooking/integration/LoginConcurrencyIntegrationTest.java) từ chối khi mật khẩu, phiên hoặc trạng thái thay đổi trong lúc kiểm tra. [Đặt lại mật khẩu](../../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) vẫn giới hạn số lần nhập sai mã.
- **Giới hạn** · Hai lượt mỗi bản chỉ kiểm tra tải ngắn. Chưa đủ mẫu để khẳng định cải thiện độ trễ ổn định hoặc nghiệm thu toàn bộ ASR-03.

#### Đo tài nguyên ở High Load

JAR cuối `9fa9006973e3`, một JVM với 4 CPU logic và heap tối đa 512 MiB. Bộ kiểm tải gửi 200 lượt đọc/s và 10 lượt giữ ghế/s trên 50.000 chuyến và 10.000 USER. Đo 30 giây sau readiness và 90 giây tiếp theo. Lượt này dùng JWT kiểm thử và không tạo tải đăng nhập. Có 214 lần lấy chỉ số từ Actuator, với Tomcat MBean bật riêng cho phép đo.

| Chỉ số | 30 giây đầu | 90 giây tiếp theo |
|---|---:|---:|
| P95 đọc cao nhất trong các nhóm (ms) | 27,69 | 21,74 |
| P95 giữ ghế (ms) | 28,85 | 21,05 |
| Lượt đọc hoàn tất trong cửa sổ | 5.998 / 6.000 | 18.001 / 18.000 |
| Lượt giữ ghế hoàn tất trong cửa sổ | 300 / 300 | 900 / 900 |

- **Tài nguyên quan sát được** · Tối đa 4/10 kết nối HikariCP đang dùng, 0 kết nối chờ trong các mẫu và 0 timeout lấy kết nối. Tối đa 5/200 luồng Tomcat bận trên cổng API. Heap cao nhất khoảng 189 MiB trên 512 MiB. Tổng thời gian dừng GC ghi nhận là 141 ms, tính cả khởi động.
- **Đối soát** · 24.000 lượt đọc và 1.200 lượt giữ ghế đều có phản hồi hợp lệ. Vé, tài khoản, chuyến, khóa chống trùng và tồn ghế khớp DB. Hai lượt đọc chưa hoàn tất khi cửa sổ đầu kết thúc. Một lượt hoàn tất trong cửa sổ sau và một lượt hoàn tất sau khi đo.
- **Quyết định** · Giữ cấu hình HikariCP, Tomcat và JVM hiện hành. Lượt ổn định đạt mục tiêu High Load, cửa sổ đầu đạt SLO độ trễ nhưng thiếu thông lượng đúng hạn. Chưa có phép đo đủ dài để đánh giá xu hướng dùng heap hoặc hành vi ở Peak Load.

### Dashboard, kiểm tra sẵn sàng và giới hạn giữ ghế

- [Bản OpenAPI](../openapi.json) có 44 thao tác. Chromium kiểm tra màn hình tổng quan chỉ gọi một API quản trị, hiển thị đúng cả trạng thái có 0 bản ghi và giữ bộ lọc khi chuyển trang danh sách chuyến. Kiểm thử tích hợp đối chiếu các số đếm với PostgreSQL và kiểm tra quyền ADMIN có 2FA.
- [Kiểm thử đặt vé](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) chiếm 4 suất xử lý của một chuyến. Yêu cầu tiếp theo trên chuyến đó nhận `503` kèm `Retry-After: 1`, trong khi một chuyến khác vẫn nhận `201`.
- [Kiểm thử Actuator](../../src/test/java/com/example/busbooking/api/ActuatorIntegrationTest.java) xác nhận `GET /readyz` trả trạng thái trên cổng API và các đường dẫn `/actuator/*` vẫn tách riêng.

Kiểm tra local ngày 13/12/2026 trên JAR sau thay đổi với PostgreSQL 16 tạm và 13.539 chuyến giả lập. Phản hồi tổng quan có 239 byte JSON. Với `size=20`, các trang 0, 676 và 677 lần lượt trả 20, 19 và 0 chuyến, cùng tổng số 13.539. Khi ngắt rồi khôi phục kết nối DB, `/readyz` chuyển từ `200 UP` sang `503 DOWN` và trở lại `200 UP`.

Trước khi tối ưu, thử 4 đợt, mỗi đợt 160 client cùng giữ ghế trên một chuyến mới có 40 ghế, một JVM, giới hạn 4 yêu cầu mỗi chuyến và chờ 200 ms. Đợt đầu có 4 lượt giữ ghế thành công. Ba đợt tiếp theo có 21, 17 và 24 lượt thành công, các yêu cầu còn lại nhận `503`. Cả 4 đợt đều đối soát đúng số ghế. Kịch bản gửi một lần, không thử lại. Kết quả cho thấy tỷ lệ từ chối vẫn cao và chưa đủ để kết luận hệ thống đạt SLO.

### Tranh ghế trên một và nhiều JVM

*Ngày kiểm thử 13/12/2026*

Dùng [kịch bản hotspot](../../load-tests/scripts/run_hotspot_scaling.py) trên Windows, Java 21, heap tối đa 512 MiB mỗi JVM, PostgreSQL 16 trong Docker. Mỗi cấu hình chạy 5 đợt trên cùng máy với bộ tạo tải. Tách đợt đầu để tránh gộp chi phí khởi động. Bốn đợt sau có tổng cộng 640 yêu cầu ban đầu, mỗi đợt 160 người giữ một ghế trên cùng một chuyến mới có 40 ghế. Độ trễ trong bảng là trung vị của p95 từng đợt. Mỗi JVM cho tối đa 4 giao dịch cho một chuyến và 8 giao dịch trên tất cả các chuyến.

**Chọn hàng đợi.** Một JVM, chưa thử lại, chưa gộp SQL. Đếm số phản hồi theo mã HTTP trên 4 đợt sau khởi động.

| Chỗ chờ | Hạn chờ | 201 giữ ghế | 409 hết ghế | 503 bận | p95 (ms) |
|---:|---:|---:|---:|---:|---:|
| 32 | 200 ms | 95 | 0 | 545 | 321 |
| 64 | 300 ms | 160 | 63 | 417 | 435 |
| 64 | 500 ms | 160 | 115 | 365 | 573 |
| 128 | 500 ms | 160 | 397 | 83 | 502 |
| 128 | 1.000 ms | 160 | 393 | 87 | 585 |

Với hàng đợi 32, trong 545 lần từ chối có 469 lần hết chỗ và 76 lần hết thời gian chờ. Không ghi nhận lỗi DB trong số này. Chọn 128 chỗ và 500 ms vì đã giữ đủ 40 ghế mỗi đợt, tăng lên 1.000 ms không giảm thêm số lần bị từ chối trong phép đo này.

**Sau khi gộp SQL.** Giữ nguyên 128 chỗ, 500 ms và một JVM. Trong 640 yêu cầu gửi một lần có 160 phản hồi `201`, 404 phản hồi `409` và 76 phản hồi `503`, tất cả do hàng đợi đầy. Trung vị p95 là 497 ms. Với cấu hình 32 chỗ và 200 ms, tổng lượt giữ ghế tăng từ 95 lên 160 sau thay đổi SQL. Thời gian đo ngắn và môi trường dùng chung nên chưa đủ để kết luận mức tăng ổn định.

**Đo với một lần thử lại như giao diện.** Chạy riêng chuyến nóng trên một JVM. Client giữ nguyên nội dung và khóa idempotency, chờ theo `Retry-After` cộng độ trễ ngẫu nhiên dưới 500 ms. Thời gian tính đến khi giữ đủ ghế là trung vị thời gian nhận phản hồi `201` thứ 40 mỗi đợt. Các booking đang ở trạng thái `HELD`, chưa thanh toán.

| Phiên bản | 201 lần đầu | 503 lần đầu | 201 / 409 / 503 cuối | Đủ 40 ghế | p95 giữ thành công | p95 mọi kết quả |
|---|---:|---:|---:|---:|---:|---:|
| Trước tối ưu, 32 chỗ / 200 ms | 78 | 562 | 160 / 454 / 26 | 1.439 ms | 1.384 ms | 1.792 ms |
| Bản cuối, 128 chỗ / 500 ms | 160 | 73 | 160 / 480 / 0 | 329 ms | 295 ms | 1.424 ms |

Cả 73 lần bận ở bản cuối đều do đầy hàng đợi. Tất cả trả về `409 INSUFFICIENT_SEATS` khi thử lại. Riêng đợt khởi động của bản cuối, 116/160 yêu cầu bị từ chối lần đầu, trong đó 28 lần hàng đợi đầy và 88 lần chờ quá hạn. Giữ đủ 40 ghế sau 1.559 ms và hết `503` sau thử lại. Hạn chờ 500 ms chỉ áp dụng trước khi mở giao dịch. Thời gian người dùng chờ kết quả còn bao gồm xử lý HTTP, giao dịch và thử lại.

**Ảnh hưởng tới các chuyến khác.** Mỗi đợt đo riêng 20 lượt trên 20 chuyến mới trong một giây, rồi lặp lại trên 20 chuyến mới khác cùng lúc với đợt tranh ghế. Hai JVM dùng chung PostgreSQL và nhận yêu cầu luân phiên.

| Phiên bản | 503 lần đầu trên chuyến nóng | p95 cuối chuyến nóng | 201 lần đầu trên chuyến thường khi có tải nóng | p95 chuyến thường khi đo riêng | p95 chuyến thường khi có tải nóng |
|---|---:|---:|---:|---:|---:|
| Trước tối ưu, 1 JVM | 533 / 640 | 1.750 ms | 76 / 80 | 41 ms | 399 ms |
| Bản cuối, 1 JVM | 74 / 640 | 1.382 ms | 80 / 80 | 37 ms | 102 ms |
| Bản cuối, 2 JVM | 0 / 640 | 530 ms | 80 / 80 | 37 ms | 154 ms |

Sau một lần thử lại, cả hai cấu hình bản cuối đều có 160 lượt giữ ghế và 480 phản hồi hết ghế trên chuyến nóng. Hai JVM giảm số lần phải thử lại, nhưng thời gian giữ đủ 40 ghế tăng từ 299 lên 359 ms và p95 chuyến thường tăng. Riêng đợt đầu trên hai JVM có 58 lần hết thời gian chờ chuyến. Giới hạn theo JVM và tài nguyên dùng chung trên một máy khiến kết quả này chưa đủ để quyết định cấu hình production.

**Kiểm tra tính đúng đắn.** Cả 15 đợt trên bản cuối, gồm cả các đợt khởi động, đều đối soát đúng số ghế, ID booking và liên kết idempotency. Không có `503` nào thiếu nguyên nhân trong bộ đếm. Một lượt hỗn hợp trên bản trung gian gặp một lỗi kết nối ở đợt đầu trên một JVM. Lỗi không lặp lại khi chạy lại hoặc trên bản cuối.

Thử riêng với PostgreSQL giữ khóa dòng chuyến quá hạn. Mã SQLSTATE `55P03` được ghi nhận đúng một lần là `db_lock`, API trả `503` kèm `Retry-After: 1`. Sau khi nhả khóa, gửi lại cùng khóa idempotency trả `201`, tạo đúng một booking và còn 39 ghế. Các phép thử ngắn này chưa kiểm chứng tải kéo dài hoặc SLO production.

### Tra cứu chuyến và lịch sử vé

*Ngày kiểm thử 14/12/2026*

- **Lịch sử vé** — [Kiểm thử giao diện](../../frontend/app.test.cjs) hiển thị 20 vé thuộc 20 chuyến bằng một yêu cầu. [Kiểm thử Discovery](../../src/test/java/com/example/busbooking/discovery/DiscoveryModuleTest.java) đối chiếu ID khi chuyến trả về khác thứ tự, gồm cả chuyến đã hủy và đã kết thúc.
- **Môi trường** — Một JVM Java 21, `-Xmx1g`, PostgreSQL 16 trong Docker với 2 CPU và 2 GiB RAM. Cùng máy Windows tạo tải và chạy API. Dữ liệu gồm 101 địa điểm, 100 tuyến, 100 xe, 50.000 chuyến tương lai.
- **Kịch bản GUEST** — 60% tìm chuyến theo điểm đi và đến, 20% xem chi tiết, 20% lấy danh sách địa điểm. Mỗi trang tìm chuyến có 20 dòng và tổng 500 kết quả. Độ trễ tính từ thời điểm dự kiến gửi đến khi client đọc và kiểm tra JSON.
- **So sánh** — Bản trước đã có xử lý email bất đồng bộ và cache tuyến, xe. Bản sau bổ sung cache địa điểm, chỉ số và thông tin chuyến trong lịch sử vé. Mỗi bản khởi động tải 10 giây ở 150 yêu cầu/giây rồi đo 30 giây cho từng mức.

| Yêu cầu/giây | Số yêu cầu mỗi bản | P95 chung trước → sau | P99 chung trước → sau | P95 địa điểm trước → sau |
|---:|---:|---:|---:|---:|
| 200 | 6.000 | 17,2 → 17,3 ms | 21,5 → 21,6 ms | 9,2 → 8,8 ms |
| 500 | 15.000 | 10,0 → 13,5 ms | 15,7 → 19,3 ms | 7,8 → 6,9 ms |

Đo lại theo thứ tự bản sau rồi bản trước. Mỗi bản nhận ngay 500 yêu cầu/giây khi API sẵn sàng, liên tiếp 4 lượt × 15 giây.

| Chỉ số | Trước | Sau |
|---|---:|---:|
| P95 chung trong 15 giây đầu | 492,9 ms | 793,4 ms |
| P99 chung trong 15 giây đầu | 701,3 ms | 922,8 ms |
| Trung vị P95 chung của 3 lượt tiếp theo | 9,4 ms | 9,7 ms |
| Trung vị P95 địa điểm của 3 lượt tiếp theo | 7,5 ms | 5,7 ms |

- **Địa điểm** — Trong 6.000 yêu cầu ở lần đo lại, bản mới ghi nhận 5.998 hit, 2 miss, 0 lượt dùng bản cũ và 0 lỗi nạp. Không có cập nhật danh mục trong phép đo.
- **Giới hạn** — Mỗi bản trả đúng 51.000 phản hồi qua hai kịch bản, chưa tính khởi động tải ở 150 yêu cầu/giây. Cả hai vượt ngưỡng P95 trong 15 giây đầu khi nhận tải đột ngột. Một lần khởi động mỗi bản chưa đủ để xác định nguyên nhân chênh lệch. Chưa đo tải hỗn hợp cùng giữ ghế hoặc độ mới sau thay đổi dữ liệu.

#### Làm nóng API và đồng bộ phiên bản danh mục (V8)

So sánh `462d645` với bản có [kiểm tra phiên bản và làm nóng API](../adr/ADR-008-cache-catalogue-snapshots.md). Mỗi bản khởi động JVM ba lần trên cùng bộ dữ liệu 50.000 chuyến đã nạp. Mỗi lần gửi 500 yêu cầu/giây ngay sau HTTP 200 từ `/readyz`, dùng tỷ lệ 60/20/20 như trên. Mỗi lần đo 15 giây, 7.500 phản hồi hợp lệ, không có lỗi.

| Chỉ số | Trước (3 lần) | Sau (3 lần) |
|---|---|---|
| P95 tìm chuyến (ms) | 193,9 / 832,3 / 774,9 | 117,7 / 22,9 / 22,5 |
| P99 tìm chuyến (ms) | 351,4 / 1.122,4 / 1.043,3 | 283,3 / 45,8 / 49,6 |
| P95 chung (ms) | 146,9 / 781,9 / 728,6 | 115,0 / 19,2 / 19,2 |
| Từ khi chạy JVM đến readiness (giây) | 11,29 / 17,89 / 15,71 | 17,03 / 16,28 / 15,05 |
| Thời gian riêng của bước làm nóng (ms) | Tắt | 662 / 553 / 405 |

- **Độ mới danh mục** — Hai JVM dùng chung PostgreSQL, TTL 10 phút, kiểm tra phiên bản mỗi giây. Sau ba lần đổi tên địa điểm bằng SQL, cả hai API địa điểm và tìm chuyến trả tên mới trên cả hai JVM sau 779–913 ms tính từ lúc lệnh SQL kết thúc. Giao dịch rollback giữ nguyên tên. Kết quả là quan sát với truy vấn lặp, không phải giới hạn cứng.
- **Phạm vi** — Khởi động mới JVM trên DB đang chạy. Kịch bản này chỉ đo lượt đọc. Ba lượt đo mỗi bản chưa đủ để dự báo độ trễ production.

Đã đối chiếu 15 bảng và tên 111 cột trên PostgreSQL 16 sau migration V8 với [sơ đồ chương 04](../04-database-design.md#42-sơ-đồ-quan-hệ-erd) và [các bản ERD](../diagrams/erd/README.md). [Kiểm thử quyền](../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) xác nhận tài khoản ứng dụng đọc được phiên bản, không được cập nhật trực tiếp.

### Tải hỗn hợp mùa lễ

*Ngày kiểm thử 14/12/2026*

**Đạt mức Peak Load của [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) với chuyến thường.** Mỗi cửa sổ 300 giây hoàn tất 150.000 lượt đọc và 3.000 lượt giữ ghế thành công. Tổng cộng 459.000 yêu cầu chính, không có lỗi.

| Điều kiện | Cách đo |
|---|---|
| Môi trường | Một JVM Java 21, heap 256–1.024 MiB. PostgreSQL 16, Flyway V8, Docker 2 CPU và 2 GiB RAM. Máy Windows chạy cả API và bộ tạo tải. |
| Dữ liệu | 10.000 USER, 50.000 chuyến ban đầu, 40 ghế/chuyến. Mỗi yêu cầu giữ một ghế trên một chuyến riêng, dùng JWT của bộ kiểm tải và khóa idempotency riêng. |
| Lịch gửi | Hai luồng độc lập theo thời gian định trước (open model). Mỗi giây gửi 300 lượt tìm chuyến, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế. Không thử lại. |
| Thời gian | Làm nóng 180 giây. Đo liên tục ba cửa sổ 300 giây trên cùng JVM và DB. Độ trễ tính từ lịch gửi tới khi nhận và kiểm tra phản hồi. |
| Cách tính | Đếm phản hồi hoàn tất trong từng cửa sổ. Tính phân vị theo lịch gửi, kể cả phản hồi về sau ranh giới cửa sổ. Không cộng các truy vấn kiểm chứng vào tải mục tiêu. |

| Thao tác | Cửa sổ 1 | Cửa sổ 2 | Cửa sổ 3 | Mốc P95 / P99 cũ (ms) |
|---|---:|---:|---:|---:|
| Tìm chuyến | 11,12 / 17,47 | 11,68 / 18,80 | 11,73 / 18,51 | 300 / 800 |
| Chi tiết chuyến | 6,14 / 11,34 | 6,23 / 12,10 | 6,41 / 11,08 | 300 / 800 |
| Địa điểm | 5,63 / 9,32 | 5,77 / 10,28 | 5,79 / 9,70 | 300 / 800 |
| Giữ ghế | 12,88 / 21,65 | 12,63 / 20,84 | 12,82 / 21,27 | 500 / 1.000 |

P95 dùng để chấm SLO hiện tại. P99 và các mốc độ mới bên dưới phục vụ theo dõi.

**Độ mới dữ liệu** — Thời gian lớn nhất từ khi API ghi trả thành công tới khi client kiểm tra được giá trị mới. Mỗi lần kiểm tra đều thấy dữ liệu mới ngay ở lần đọc đầu tiên.

| Dữ liệu | Số mẫu | Lớn nhất | Yêu cầu |
|---|---:|---:|---|
| Vé vừa giữ trong lịch sử USER | 9.000 | 34,00 ms | Đọc ngay |
| Ghế còn lại trên chi tiết và tìm chuyến | 900 | 100,21 ms | ≤ 60 giây |
| Giá mới trên chi tiết và tìm chuyến | 9 | 10,95 ms | ≤ 60 giây |
| Chuyến đã hủy trên chi tiết và kết quả tìm kiếm | 9 | 8,56 ms | ≤ 30 giây |
| Số chuyến theo trạng thái trên dashboard ADMIN sau hủy | 9 | 21,80 ms | ≤ 60 giây |

- **Đối soát** — Tính cả làm nóng, 10.800 phản hồi HTTP 201 khớp với 10.800 vé và 10.800 khóa idempotency. Khi kết thúc có 6.003 vé `HELD` và 4.797 vé `EXPIRED`. Không có mã vé trùng, lệch tồn ghế hay sai số tiền. Chín chuyến bổ sung dùng để kiểm tra đổi giá và hủy chuyến.
- **Giới hạn** — Đây là phép đo ở tải cố định trên local. Chưa xác định công suất tối đa, khả năng chịu tải khi tranh ghế cùng chuyến hoặc hiệu năng trên Cloud.

### Tối ưu cache và truy vấn đọc

*Ngày kiểm thử 14/12/2026*

So sánh bản V8 đã có kiểm tra phiên bản và làm nóng với bản bổ sung [chỉ mục và gia hạn cache](../adr/ADR-008-cache-catalogue-snapshots.md), ETag và [phép chiếu khi đọc chuyến](../adr/ADR-002-compose-trip-read-models.md). Mỗi bản dùng một bản sao riêng của cùng DB, một JVM, 30 giây làm nóng và 120 giây đo ở tải 500 lượt đọc/s cùng 10 lượt giữ ghế/s. Client luôn tải đủ nội dung để so sánh cùng lượng dữ liệu.

| Thao tác | Số yêu cầu mỗi bản | P95 trước → sau (ms) | P99 trước → sau (ms) |
|---|---:|---:|---:|
| Tìm chuyến | 36.000 | 12,28 → 11,80 | 24,86 → 20,29 |
| Chi tiết chuyến | 12.000 | 6,80 → 6,50 | 16,67 → 12,38 |
| Địa điểm | 12.000 | 5,94 → 5,86 | 11,28 → 11,00 |
| Giữ ghế | 1.200 | 13,64 → 13,16 | 27,42 → 23,07 |

| Chỉ số | Trước | Sau |
|---|---:|---:|
| Số lượt nạp bản sao danh mục | 12 | 2 |
| Câu SQL nạp toàn bộ địa điểm, tuyến hoặc xe | 18 | 3 |
| Tổng số lệnh bắt đầu bằng `SELECT` | 113.281 | 113.265 |
| Số cột lấy cho mỗi chuyến trong trang tìm kiếm | 10 | 8 |
| Thời gian CPU của JVM trong 120 giây | 127,73 giây | 123,27 giây |
| Heap trung bình / cao nhất quan sát được | 155,98 / 187,33 MiB | 146,96 / 218,76 MiB |
| Bộ nhớ tiến trình (RSS) trung bình | 687,78 MiB | 692,93 MiB |
| Kết nối Hikari đang dùng trung bình / cao nhất | 1,34 / 5 | 1,54 / 4 |
| Số luồng chờ kết nối cao nhất quan sát được | 0 | 0 |

- **Cách đo** — Các lượt nạp và SQL tính cả khởi động và làm nóng qua Micrometer và `pg_stat_statements`. CPU, bộ nhớ và kết nối lấy mẫu mỗi 2 giây trong cửa sổ đo. Không thay đổi danh mục trong phép so sánh.
- **Đối soát** — Cả hai bản trả đúng 61.200 phản hồi theo lịch gửi. Tính theo thời điểm hoàn tất trong cửa sổ, bản trước có 59.999 lượt đọc, bản sau có 60.000, mỗi bản có 1.200 lượt giữ ghế. Tính cả làm nóng, 1.500 vé mỗi bản khớp dữ liệu PostgreSQL, số ghế, số tiền và khóa idempotency.
- **Kiểm tra riêng trên hai JVM** — ETag của danh sách 101 địa điểm từ JVM thứ nhất cho phản hồi `304` ở JVM thứ hai, giảm thân phản hồi từ 8.565 byte xuống 0 byte. Khi đổi tên địa điểm, hai JVM trả danh sách và kết quả tìm chuyến mới sau 923 và 979 ms tính từ khi lệnh SQL kết thúc. Khi giữ khóa trên bảng phiên bản ở DB tạm, 24 yêu cầu có ETag hoàn tất trong 47 ms trong lúc yêu cầu kiểm tra phiên bản vẫn chờ.
- **Giới hạn** — Đây là một cặp phép đo, chưa tách riêng tác động của từng thay đổi. Số lượt nạp danh mục giảm rõ rệt, tổng số truy vấn thay đổi ít. Heap cao nhất và RSS trung bình tăng ở lần đo này.

**Kiểm tra khởi động** — Trong 30 giây làm nóng của phép so sánh trên, P95 tìm chuyến của bản mới lên 377,33 ms. Bộ tạo tải gửi trễ hơn 100 ms ở 971/15.300 yêu cầu (6,35%), vượt ngưỡng 5% của [cấu hình kiểm tải](../../load-tests/config/acceptance.yaml). Chưa xác định nguyên nhân. Các lần đo riêng ngay sau `/readyz` bỏ bước lấy OpenAPI và thu thập số liệu JVM trong lúc tạo tải.

| Kịch bản riêng | Kết quả trên bản mới |
|---|---|
| Ba lần khởi động, mỗi lần đọc 500 lượt/s trong 15 giây | P95 tìm chuyến 44,3 / 17,5 / 17,5 ms. Không có lỗi. |
| Một lần khởi động, 500 lượt đọc/s cùng 10 lượt giữ ghế/s trong 30 giây | P95/P99 tìm chuyến 19,73/28,66 ms, giữ ghế 23,05/432,59 ms. Đủ 15.300 phản hồi hợp lệ theo lịch gửi. Không có yêu cầu gửi trễ quá 100 ms. |

### Phân trang và khởi động nguội

*Ngày kiểm thử 14/12/2026*

[Kịch bản local](../../load-tests/scripts/run_read_mix.py) · [Quyết định thiết kế](../adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến)

| Điều kiện | Cách đo |
|---|---|
| Môi trường | Windows, Java 21, một JVM giới hạn heap 512 MiB. Client và JVM dùng hai nhóm CPU logic riêng (4 và 12) trên cùng máy. PostgreSQL 16 trong Docker, 2 CPU, 2 GiB RAM. |
| Dữ liệu | DB mới cho mỗi lần khởi động, 50.000 chuyến, 100 tuyến, 500 chuyến/tuyến. Mỗi điểm đi hoặc đến khớp 10 tuyến. Mỗi lượt giữ một ghế trên một chuyến riêng. |
| Tải | Mỗi giây gửi 300 lượt tìm chia đều cho 6 kiểu, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế. Không thử lại. |
| Cửa sổ | Đo 30 giây từ khi phát hiện `/readyz` trả 200. Lần thứ ba chạy thêm 120 giây liên tục. Không lấy OpenAPI hay thu thập số liệu JVM trong lúc đo. |
| Cách tính | P95/P99 tính từ lịch gửi, kể cả phản hồi về sau ranh giới. Thông lượng tính theo thời điểm hoàn tất kiểm tra phản hồi trong cửa sổ. |

**Cách kiểm soát phép đo**

- Bộ tạo tải kiểm tra `perf_counter` sau mỗi lần chờ và từ chối lượt đo có yêu cầu gửi sớm. Đã loại các lượt thăm dò dùng đồng hồ cũ vì có phản hồi hoàn tất trước cửa sổ dự kiến. Chưa đủ dữ liệu để quy riêng mẫu 377,33 ms trước đây cho client hay API.
- Bản gốc `4ad0cda` (SHA-256 JAR `ba963bd467b2`) dừng sau 9,63 giây khi có 2.001 yêu cầu đang chờ. Chưa đủ 30 giây để so sánh trực tiếp các phân vị. Bản mới dùng JAR `9271dac681ae`. Cả hai nạp dữ liệu và chạy `ANALYZE`, không gọi `VACUUM` thủ công.
- Với `page=2000&size=20`, `EXPLAIN ANALYZE` ghi nhận PostgreSQL đọc ngược 10.000 dòng qua `idx_trips_bookable_departure` để lấy 20 dòng. Đọc từ đầu cần đi qua 40.020 dòng. Tổng 50.000 chuyến vẫn được đếm chính xác.

**Khởi động nguội** · 500 lượt đọc/s và 10 lượt giữ ghế/s. Hai phân vị tìm kiếm là giá trị cao nhất theo từng phân vị trong 6 kiểu tìm.

| Lượt | P95 / P99 tìm kiếm (ms) | P95 / P99 giữ ghế (ms) | Đọc hoàn tất | Giữ ghế hoàn tất |
|---|---:|---:|---:|---:|
| 1 | 34,94 / 86,38 | 111,97 / 1.146,02 | 14.998 | 300 |
| 2 | 26,52 / 72,09 | 33,78 / 639,58 | 14.998 | 300 |
| 3 | 51,00 / 110,59 | 215,90 / 1.229,87 | 14.998 | 300 |

- Cả ba lần đạt ngưỡng độ trễ đọc, mỗi lần có 2 lượt đọc hoàn tất sau giây thứ 30. Cả ba cửa sổ thiếu 2 lượt đọc so với mục tiêu 15.000. P99 giữ ghế vượt 1.000 ms ở lần 1 và 3.
- Không có yêu cầu gửi trễ quá 100 ms. Độ trễ trên đường giữ ghế khi khởi động cần được đo riêng để xác định nguyên nhân.

**Tải ổn định trong 120 giây của lần 3** — Đạt 60.000 lượt đọc và 1.200 lượt giữ ghế hoàn tất trong cửa sổ. Mỗi nhóm đạt ngưỡng độ trễ [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng).

| Thao tác | Số yêu cầu theo lịch | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|
| Cặp điểm đi và đến | 6.000 | 10,53 | 14,71 |
| Chỉ điểm đi | 6.000 | 10,61 | 14,51 |
| Chỉ điểm đến | 6.000 | 10,84 | 15,21 |
| Theo ngày | 6.000 | 10,76 | 20,66 |
| Không lọc, trang đầu | 6.000 | 14,42 | 22,37 |
| Không lọc, trang 2.000 | 6.000 | 18,66 | 25,77 |
| Chi tiết chuyến | 12.000 | 7,12 | 11,29 |
| Địa điểm | 12.000 | 7,05 | 10,26 |
| Giữ ghế | 1.200 | 13,58 | 18,84 |

- **Đối soát** — Cả ba lần chạy ở 500 lượt đọc/s trả đúng 107.100 phản hồi theo lịch, gồm 2.100 lượt giữ ghế. Số vé, số tiền, khóa idempotency và tồn ghế khớp PostgreSQL.
- **Giới hạn** — Trên toàn bộ 150 giây của lần 3, 15.000 yêu cầu không lọc tạo 14.515 truy vấn đếm sau khi trừ một truy vấn làm nóng theo `pg_stat_statements`. Mức giảm phụ thuộc số yêu cầu trùng đang chạy. Chưa kiểm chứng khi nhiều người tranh ghế cùng chuyến hay trên Cloud.

**Đối chứng ở 510 lượt đọc/s** — Trong 30 giây đầu, 15.298/15.300 lượt đọc và 300/300 lượt giữ ghế hoàn tất trong cửa sổ. Hai lượt đọc còn lại hoàn tất sau ranh giới. P95/P99 tìm kiếm cao nhất là 24,08/63,45 ms, giữ ghế là 36,19/956,59 ms. Cả 15.600 phản hồi hợp lệ. Đây là một lần đo riêng trên local.

### So sánh theo cặp khi khởi động

*Ngày kiểm thử 14/12/2026*

**Chẩn đoán** — Hai JAR tạm ghi mốc thời gian trên lượt giữ ghế đầu tiên. Mẫu ngăn xếp cho thấy Jackson khởi tạo bộ đọc JSON và Hibernate Validator nạp quy tắc kiểm tra `BookingRequest`. Khoảng từ sau tra cứu người dùng tới khi vào controller mất 739–868 ms. Trong một lượt chẩn đoán sau khi làm nóng, khoảng này còn 148 ms. Các JAR chẩn đoán không tham gia phép so sánh.

| Điều kiện | Thiết lập |
|---|---|
| A · `618d5b94bd` | Bản local đã tối ưu truy vấn, phân trang và gộp yêu cầu đồng thời. |
| B · `7bb92e9103` | Thêm [làm nóng dữ liệu đầu vào](../../src/main/java/com/example/busbooking/reservation/internal/web/BookingRequestWarmup.java) và giới hạn chờ [truy vấn dùng chung](../adr/ADR-002-compose-trip-read-models.md#gộp-yêu-cầu-đồng-thời-request-coalescing) ở 500 ms. |
| [Paired Comparison](../../load-tests/scripts/run_read_mix.py) | Ba cặp A → B, B → A, A → B. Mỗi lượt chạy JVM Java 21 mới, heap tối đa 512 MiB. Trên cùng máy Windows, JVM dùng 12 CPU logic, client dùng 4 CPU logic còn lại. |
| Dữ liệu | PostgreSQL 16 trong Docker, 2 CPU, 2 GiB RAM. Sáu DB riêng sao từ cùng DB mẫu sau `VACUUM (ANALYZE) trips`. 50.000 chuyến, 100 tuyến, 10.000 USER tạo tải. |
| Lịch gửi | Mỗi giây có 50 lượt cho mỗi kiểu tìm kiếm ở bảng trên, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế trên các chuyến khác nhau. |
| Cửa sổ | Đo 30 giây đầu sau readiness và 60 giây tiếp theo. Đếm số hoàn tất đúng cửa sổ, tính độ trễ theo lịch gửi và báo cáo trung vị các phân vị của ba JVM cho từng bản. |

| Chỉ số | A | B |
|---|---:|---:|
| Thời gian đến readiness, trung vị | 14,56 s | 14,96 s |
| Lượt giữ ghế đầu tiên, trung vị | 1.050,19 ms | 423,45 ms |
| P99 giữ ghế 30 giây đầu, cặp 1 / 2 / 3 (ms) | 793,89 / 650,70 / 744,07 | 115,53 / 137,09 / 123,65 |
| P95 / P99 giữ ghế 30 giây đầu (ms) | 43,91 / 744,07 | 19,77 / 123,65 |
| P95 / P99 tìm kiếm 30 giây đầu (ms) | 26,48 / 46,71 | 20,30 / 27,78 |
| P95 / P99 giữ ghế 60 giây tiếp theo (ms) | 9,87 / 11,82 | 9,88 / 12,30 |
| P95 / P99 tìm kiếm 60 giây tiếp theo (ms) | 12,85 / 16,74 | 12,85 / 15,29 |
| Lượt đạt ngưỡng độ trễ ở cả hai cửa sổ | 3/3 | 3/3 |
| Lượt đạt thông lượng trong 30 giây đầu | 0/3 | 0/3 |
| Lượt đạt thông lượng trong 60 giây tiếp theo | 2/3 | 2/3 |

- **Độ trễ** — Với tìm kiếm, lấy giá trị cao nhất trong sáu kiểu cho từng phân vị của mỗi JVM rồi lấy trung vị. P99 giữ ghế lúc khởi động giảm 83,4%. Khi ổn định, P99 giữ ghế tăng 0,48 ms. Thời gian đến readiness dao động 12,38–15,07 s ở A và 11,33–15,08 s ở B.
- **Thông lượng** — Trong 30 giây đầu, A hoàn tất 14.997–14.998/15.000 lượt đọc, B hoàn tất 14.998/15.000 ở cả ba lần. Lượt đọc cuối được lên lịch trước ranh giới 2 ms. Các phản hồi đến muộn được tính vào cửa sổ hoàn tất thực tế. Cả sáu lượt chạy đều chưa đạt đủ tiêu chí ở mức gửi 500 lượt đọc/s.
- **Đối soát** — Cả sáu lượt có bộ tạo tải hợp lệ, 270.000 phản hồi đọc và 5.400 phản hồi giữ ghế đúng kỳ vọng, không có lỗi. Tất cả lượt giữ ghế hoàn tất đúng cửa sổ. Booking, số tiền, khóa idempotency và tồn ghế khớp PostgreSQL.
- **Đo riêng ở 510 lượt đọc/s** — B hoàn tất 15.297 lượt đọc và 300 lượt giữ ghế trong 30 giây đầu, 30.598 lượt đọc và 600 lượt giữ ghế trong 60 giây tiếp theo. P99 giữ ghế lần lượt là 72,28 và 29,66 ms. Cả hai cửa sổ đạt ngưỡng thông lượng và độ trễ, với kết quả đối soát đúng.
- **Giới hạn chờ truy vấn dùng chung** — Trên DB tạm, giữ khóa bảng `trips` để chặn truy vấn đầu tiên. Yêu cầu trùng trả `503` với `Retry-After: 1` sau 532 ms, trong khi PostgreSQL chỉ có một truy vấn đang đợi khóa. Sau khi nhả khóa, yêu cầu đầu tiên và yêu cầu kế tiếp đều trả `200`.

### Đối chiếu truy cập dữ liệu V8 và V9

*Ngày kiểm thử 14/12/2026*

- **A** — Commit `7fa4373`, Flyway V8.
- **B** — Thêm năm chỉ mục V9, tạo điều kiện truy vấn ADMIN theo bộ lọc và dùng `UPDATE ... RETURNING` cho xác nhận, hủy, hoàn tiền.
- **Môi trường** — PostgreSQL 16 local trong Docker, 2 CPU và 2 GiB RAM. Ba cặp chạy theo thứ tự A → B, B → A, A → B. Mỗi cặp dùng hai JVM riêng với heap tối đa 512 MiB. Mỗi lượt dùng DB riêng sao từ cùng dữ liệu gốc, B áp dụng V9 trước khi đo.
- **Phân vị** — Trung vị của ba kết quả từng bản. Với tìm chuyến, lấy phân vị cao nhất trong sáu kiểu ở mỗi lượt trước khi tính trung vị.

#### Đọc và giữ ghế

[Kiểm tải hỗn hợp](../../load-tests/scripts/run_read_mix.py) với 50.000 chuyến và 10.000 USER. Gửi 500 lượt đọc/s và 10 lượt giữ ghế/s. JVM dùng 12 CPU logic, bộ tạo tải dùng 4 CPU logic.

| Thao tác | A · P95 / P99 (ms) | B · P95 / P99 (ms) |
|---|---:|---:|
| Tìm chuyến, 30 giây đầu | 25,71 / 66,03 | 26,05 / 58,05 |
| Giữ ghế, 30 giây đầu | 29,98 / 183,42 | 29,35 / 172,89 |
| Tìm chuyến, 30 giây tiếp theo | 17,36 / 23,13 | 18,05 / 23,26 |
| Xem chuyến, 30 giây tiếp theo | 6,87 / 10,66 | 7,24 / 12,42 |
| Địa điểm, 30 giây tiếp theo | 6,81 / 10,14 | 7,14 / 10,65 |
| Giữ ghế, 30 giây tiếp theo | 12,75 / 17,00 | 13,51 / 18,28 |

Cả sáu lượt đạt ngưỡng độ trễ, bộ tạo tải hợp lệ, 180.000 phản hồi đọc và 3.600 lượt giữ ghế đúng kỳ vọng, dữ liệu đối soát khớp. Mỗi lượt hoàn tất 14.998/15.000 lượt đọc trong 30 giây đầu và 15.000 lượt đọc ở cửa sổ sau. Bài đo trả mã thoát 1 do cửa sổ đầu thiếu hai lượt đọc. P99 giữ ghế khi ổn định tăng ở cả ba cặp.

**Chấm lại ASR-03 ngày 15/12/2026** · Dữ liệu so sánh V8 và V9 ở Peak Load. Giá trị lớn nhất của P95 từng thao tác trong 6 lượt, tính bằng ms.

| Cửa sổ | Đọc | Giữ ghế | Đạt P95 | Đủ thông lượng trong cửa sổ |
|---|---:|---:|---:|---:|
| 30 giây đầu | 62,94 | 84,13 | 6/6 | 0/6 |
| 30 giây tiếp theo | 18,69 | 13,99 | 6/6 | 6/6 |

Cả hai cửa sổ đạt SLO độ trễ. Bộ thử cố định vẫn báo thiếu thông lượng lúc khởi động. Đây là các JAR của phép đo V8/V9, chưa có phép đo Peak Load tương đương cho JAR sau tối ưu đồng thời.

#### Ghi dữ liệu và tranh ghế

[Đo vòng đời booking](../../load-tests/scripts/run_write_comparison.py) với 12 client chạy liên tục. Mỗi chu kỳ giữ, xác nhận rồi hủy một vé. Sau đó 160 USER cùng tranh 40 ghế trên một chuyến mới, ba đợt mỗi JVM, không thử lại. Phân vị của đợt tranh ghế tính trên mọi phản hồi, lấy trung vị trong JVM rồi giữa ba JVM.

**Chấm lại ngày 15/12/2026** · P95 của từng thao tác giữ, xác nhận và hủy đều ≤ 500 ms trong 12/12 lượt đo. Khi tính cả đối soát và phản hồi tranh ghế, vòng ngắn đạt 5/6 lượt do lượt 2A có một lỗi kết nối. Vòng dài đạt 6/6 lượt. Đây là phép thử ghi riêng, không có nhóm đối chứng chuyến thường của ASR-02.

**Vòng ngắn** — 120 chu kỳ làm nóng, 1.200 chu kỳ đo mỗi JVM, dùng chung CPU. Thông lượng theo ba cặp là 207,54 / 149,96 / 137,25 chu kỳ/s ở A và 123,65 / 155,99 / 161,85 ở B. Mỗi bản giữ đủ 360 ghế qua chín đợt. A có một lỗi kết nối, B có 29 phản hồi 503. P95 tranh ghế lần lượt là 440,86 và 516,96 ms.

**Vòng dài** — Tách 12 CPU logic cho JVM và 4 CPU logic cho client. Làm nóng 1.200 chu kỳ rồi đo 4.800 chu kỳ mỗi JVM. Cả sáu lượt đối soát đúng số vé, trạng thái, số tiền, khóa idempotency và tồn ghế.

| Chỉ số | A · V8 | B · V9 |
|---|---:|---:|
| Chu kỳ/s theo cặp 1, 2, 3 | 249,29 / 178,47 / 240,68 | 271,69 / 288,74 / 238,38 |
| Chu kỳ/s trung vị | 240,68 | 271,69 |
| P95 / P99 giữ ghế (ms) | 33,72 / 42,13 | 26,99 / 34,52 |
| P95 / P99 xác nhận (ms) | 35,48 / 45,46 | 27,52 / 33,39 |
| P95 / P99 hủy (ms) | 37,47 / 45,87 | 29,50 / 37,70 |
| P95 / P99 tranh ghế, mọi phản hồi (ms) | 369,94 / 398,81 | 397,96 / 425,63 |
| P95 tranh ghế, chỉ HTTP 201 (ms) | 223,19 | 199,43 |
| Thời gian giữ đủ 40 ghế (ms) | 248,58 | 236,39 |
| Tổng HTTP 201 / 409 / 503 qua 9 đợt | 360 / 1.012 / 68 | 360 / 1.080 / 0 |

- **Truy cập dữ liệu** — Trong 6.000 chu kỳ gồm cả làm nóng, `pg_stat_statements` ghi nhận 36.001–36.002 câu SELECT trực tiếp từ bảng booking ở A và 24.001 ở B. Hai bản đều có 12.000 câu UPDATE trực tiếp. B tiết kiệm khoảng hai lượt đọc mỗi chu kỳ. Bộ đếm có thể gồm truy vấn nền.
- **Ghi** — Trung vị tăng 12,9%, B nhanh hơn ở hai trong ba cặp. Chưa đo thông lượng hoàn tiền. Kiểm thử tích hợp bao phủ nghiệp vụ này.
- **Tranh ghế** — Cả 18 đợt giữ đúng 40 ghế. B giảm thời gian giữ đủ ghế, P95 của yêu cầu thành công giảm 10,6% nhưng P95 mọi phản hồi tăng 7,6%. Số 503 thay đổi giữa vòng ngắn và vòng dài. Kết quả áp dụng cho một JVM local, chưa đánh giá tải nhiều instance hoặc mức ảnh hưởng lên chuyến thường.
- **Giới hạn** — Dữ liệu SQL quản trị có sẵn lịch sử booking. Các lượt HTTP bắt đầu với 50.000 chuyến và bảng booking trống. Phép đo HTTP so sánh cả nhóm thay đổi, không xác định riêng chi phí từng chỉ mục.

### Phân tích độ trễ API đọc

*Ngày kiểm thử 15/12/2026*

- **Phạm vi** · [Phân trang tìm chuyến và lịch sử vé](../adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến). JAR `02826f33aa4c` trước khi gộp trang với tổng số và `dd3d421e2f18` sau khi gộp và bỏ giao dịch tường minh cho truy vấn chuyến theo lô.
- **Môi trường** · Mỗi bản dùng một JVM 4 CPU logic, heap 512 MiB, DB riêng trên PostgreSQL 16 giới hạn 2 CPU và 2 GiB. Dữ liệu gồm 5.000 chuyến, 100 tuyến, 100 xe và 100 USER. Máy phát tải cùng host.
- **So sánh theo cặp** · 100 yêu cầu/s theo lịch, mỗi 40 ms phát đồng thời bốn yêu cầu. Làm nóng 12 giây mỗi bản rồi đo 8 khối xen kẽ, mỗi khối 10 giây. Mỗi luồng có 1.000 mẫu mỗi bản. Đơn vị ms, tính P95 và P99 theo thứ hạng gần nhất trên toàn bộ mẫu của từng bản, tắt bộ đo từng giai đoạn.

| Luồng | P95 trước | P95 sau | Δ P95 | P99 trước | P99 sau |
|---|---:|---:|---:|---:|---:|
| Tìm không lọc, 100 chuyến | 8,92 | 6,18 | -30,7% | 13,21 | 8,34 |
| Lọc điểm đi, 50 chuyến | 7,72 | 5,56 | -27,9% | 11,41 | 7,62 |
| Lọc điểm đến, 50 chuyến | 7,30 | 5,43 | -25,6% | 12,18 | 8,36 |
| Lịch sử, 100 vé | 12,38 | 8,74 | -29,4% | 17,71 | 11,57 |

- **JFR và Micrometer** · Đo riêng 375 mẫu mỗi luồng mỗi bản sau khi bỏ 5 giây đầu ghi JFR. P95 chờ đọc socket PostgreSQL giảm từ 5,36 xuống 2,45 ms khi tìm không lọc và từ 6,55 xuống 3,81 ms khi xem lịch sử. Khoảng chờ này bao gồm cả xử lý tại DB và giao tiếp.
- **Đối chiếu** · P95 giảm ở cả 16 cặp so sánh theo luồng và khối. Mười ca đối chiếu HTTP khớp tổng số và thứ tự ID, gồm cả trang vượt phạm vi, lọc trạng thái và USER khác.
- **Giới hạn** · Lượt ngắn trước đó với 400 mẫu mỗi luồng mỗi bản ghi nhận P99 lọc điểm đi tăng từ 12,74 lên 16,75 ms. Kết quả chỉ áp dụng cho tải đọc local. Xem [phép đo tải hỗn hợp ASR-03](#tải-hỗn-hợp-theo-asr-03) trên cùng JAR.

### Tải hỗn hợp theo ASR-03

*Ngày kiểm thử 15/12/2026*

- **Phạm vi** · [ASR-03](../02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) trên JAR `dd3d421e2f18`, một JVM mới và DB tạm mới cho từng mức. Heap tối đa 512 MiB. JVM dùng 12 CPU logic, bộ phát tải dùng 4 CPU logic còn lại trên cùng máy. PostgreSQL 16 trên Docker giới hạn 2 CPU và 2 GiB.
- **Kịch bản** · [run_read_mix.py](../../load-tests/scripts/run_read_mix.py) với 50.000 chuyến và 10.000 USER. Normal, High, Peak lần lượt gửi 50/1, 200/10 và 500/10 lượt đọc/giữ mỗi giây. Trong tải đọc có 60% tìm chuyến, 20% chi tiết và 20% địa điểm. Mỗi lần giữ một ghế trên một chuyến riêng.
- **Cách chấm** · Đếm số phản hồi hoàn tất trong 30 giây từ khi sẵn sàng và 120 giây tiếp theo. Số trước dấu / là lượt hoàn tất, số sau là mục tiêu. Độ trễ tính từ lịch gửi đến khi kiểm tra xong phản hồi. P95 đọc là giá trị cao nhất trong 8 nhóm. Ngưỡng đọc 300 ms, giữ ghế 500 ms.

| Mức tải · Cửa sổ | Đọc | Giữ ghế | P95 đọc (ms) | P95 giữ (ms) | Kết quả |
| --- | ---: | ---: | ---: | ---: | ---: |
| Normal · Khởi động | 1.500/1.500 | 30/30 | 27,93 | 25,20 | Đạt |
| Normal · Ổn định | 6.000/6.000 | 120/120 | 20,79 | 18,25 | Đạt |
| High · Khởi động | 5.999/6.000 | 300/300 | 22,54 | 21,14 | Chưa đạt |
| High · Ổn định | 24.000/24.000 | 1.200/1.200 | 16,08 | 21,62 | Đạt |
| Peak · Khởi động | 14.998/15.000 | 300/300 | 18,13 | 18,84 | Chưa đạt |
| Peak · Ổn định | 60.000/60.000 | 1.200/1.200 | 18,08 | 13,42 | Đạt |

- **Đối soát** · 112.500 lượt đọc và 3.150 lượt giữ ghế thành công, 0 lỗi. Mã vé, USER, chuyến, giá trị vé, khóa idempotency và tồn ghế đều khớp. Bộ phát tải hợp lệ trong cả sáu cửa sổ.
- **Thông lượng** · Khi khởi động, High có 1 lượt đọc và Peak có 2 lượt đọc hoàn tất sau mốc 30 giây. Đo riêng ở 510 lượt đọc/s và 10 lượt giữ/s cho 15.298 lượt đọc và 300 lượt giữ hoàn tất trong 30 giây. Phép đo bổ sung giữ nguyên kết quả chấm ở 500/10.

**Kiểm tra bổ sung trên JVM riêng** · Trong lượt đầu, mỗi mức chạy 30 giây tải nền theo cùng lịch, thêm 10 lần đăng nhập và 30 chu trình giữ, xác nhận, hủy. Đơn vị ms. Với 10 mẫu, P95 đăng nhập là giá trị lớn nhất.

| Mức tải | P95 đăng nhập | P95 xác nhận | P95 hủy vé |
|---|---:|---:|---:|
| Normal | 273,67 | 16,16 | 20,30 |
| High | 760,49 | 14,45 | 20,64 |
| Peak | 957,32 | 147,78 | 87,33 |

- **Lặp lại đăng nhập** · Trên JVM mới, lần đầu mất 808,11 ms ở High và 1.522,41 ms ở Peak. Chín lần tiếp theo mỗi mức mất 72,47–186,68 ms. Trong cả hai lượt, chỉ lần đầu vượt 500 ms. Chưa xác định nguyên nhân cụ thể.
- **Độ mới khi có tải** · 270/270 lần đọc đầu tiên sau giữ, xác nhận và hủy trả đúng trạng thái vé trong lịch sử USER. Tối đa 32,60 ms từ phản hồi ghi đến khi kiểm tra xong lịch sử và 16,30 ms đến khi kiểm tra xong tồn ghế trên cả chi tiết và tìm chuyến.
- **Sau khi dừng tải** · Chín lần đổi giá và hủy chuyến đều hiển thị đúng ở lần đọc đầu. Thời gian lớn nhất là 4,49 ms cho giá, 4,17 ms cho trạng thái hủy và 16,77 ms cho thống kê chuyến trên dashboard ADMIN.

### Kiểm chứng thu hồi ghế và khởi động đăng nhập

- **Thu hồi ghế** · PostgreSQL 16 local, 6.000 vé quá hạn trên 6.000 chuyến. Đo theo thứ tự A–B–B–A. Cả hai lượt bản cũ có lệnh cạnh tranh hết hạn chờ khóa 200 ms. Bản chia lô 128 chuyến xử lý hết trong 47 giao dịch mỗi lượt. 326 lệnh cạnh tranh đều hoàn tất, chậm nhất 3,72 ms. Số ghế và trạng thái vé khớp sau từng lượt.
- **Đánh đổi** · Tổng thời gian dọn backlog tăng từ 327–359 ms lên 699–708 ms vì commit giữa các lô. Phép đo đối chiếu khóa SQL, chưa xác định tỷ lệ 503 HTTP khi giữ ghế ở tải kéo dài.
- **Khởi động đăng nhập** · Mỗi lượt dùng JVM và DB riêng, thêm 10 đăng nhập vào 30 giây tải nền. Cột P95 bằng giá trị lớn nhất do mỗi lượt có 10 mẫu.

| Tải nền | Làm nóng | Đăng nhập đầu (ms) | P95 đăng nhập (ms) | Vượt 500 ms |
|---|---|---:|---:|---:|
| High | Bật | 212,95 | 212,95 | 0/10 |
| High · lặp | Bật | 219,92 | 219,92 | 0/10 |
| Peak · đối chứng | Tắt | 998,18 | 998,18 | 1/10 |
| Peak | Bật | 385,69 | 555,27 | 1/10 |
| Peak · lặp | Bật | 315,21 | 315,21 | 0/10 |

- **Phạm vi** · Warm-up chạy trước readiness. Đối chiếu trên các lượt thử cùng JAR có 10 phiên và 10 sự kiện audit cho 10 lần đăng nhập thật. Kết quả kiểm tra bổ sung có số mẫu nhỏ và chưa thay thế kết quả nghiệm thu ASR-03 trên ba mức tải.

#### Lặp lại đăng nhập ở Peak

- **Kịch bản** · Sáu JVM mới trên cùng bản JAR, mỗi lượt có 30 giây tải nền 500 lượt đọc/s và 10 lượt giữ ghế/s. Thêm 30 chu trình đặt vé và 10 đăng nhập. Bốn lượt riêng có JFR và đo từng giai đoạn.
- **Kết quả** · 5/6 lượt JAR thường đạt P95 ≤ 500 ms. P95 gộp 60 mẫu là 282,08 ms, lớn nhất 588,58 ms. Số mẫu vượt 500 ms là 1/60. Từng lượt đối soát thành công 10 phiên và 10 bản ghi audit.
- **Lượt chưa đạt** · Mẫu 1 của lượt 06 mất 588,58 ms. Từ lúc gửi tới log audit là 394,39 ms.
- **Chẩn đoán** · Bốn lượt JFR không tái hiện mẫu trên 500 ms. Ở lần đầu, khoảng kết thúc giao dịch đo được 81–134 ms và xử lý phản hồi 34–57 ms. Mẫu 555,27 ms ở phép đo cũ chưa có dữ liệu từng giai đoạn để kết luận nguyên nhân trực tiếp.

#### Đọc tài khoản và trả phản hồi khi đăng nhập

Luồng đăng nhập đọc và khóa dòng tài khoản bằng JDBC trong giao dịch cấp phiên. Ứng dụng làm nóng bước định dạng cookie trước readiness. Hai lượt JFR trước và hai lượt sau đo lần đăng nhập đầu. Các khoảng đo có thể chồng lấp, đơn vị ms.

| Giai đoạn | Trước | Sau |
|---|---:|---:|
| JpaTransactionManager.doCommit | 93,19–93,38 | 1,83–2,31 |
| Hibernate flush | 88,66–89,91 | 0,02–0,03 |
| JDBC commit | 3,04–4,51 | 1,68–2,11 |
| Tạo và định dạng cookie | 32,49–33,60 | 0,10–0,69 |
| Spring MVC xử lý `ResponseEntity` | 3,93–11,44 | 3,44–3,66 |
| Toàn bộ giai đoạn trả phản hồi | 37,67–53,92 | 4,05–5,75 |

**Peak trên JAR thường sau sửa** · 6/6 JVM mới đạt ngưỡng P95 500 ms, với cùng lịch 500 lượt đọc/s, 10 lượt giữ ghế/s và 10 đăng nhập trong 30 giây đầu mỗi lượt. P95 gộp 60 mẫu là 139,26 ms, lớn nhất 176,11 ms. Đối soát 10 phiên và 10 bản ghi audit ở từng lượt. Phép đo này chỉ chấm SLO đăng nhập local, chưa nghiệm thu lại toàn bộ ASR-03.

### Kế hoạch truy vấn SQL

#### Tương tác giữa đăng nhập, giữ ghế và hàng đợi

| Phép kiểm tra local | Trước | Sau |
|---|---:|---:|
| Xác nhận vé đầu qua HTTP | 228–321 ms | 33–37 ms |
| Cập nhật ghế cạnh tranh trên cùng chuyến | 110–141 ms | 10–14 ms |
| Lấy một việc gửi thư ở backlog 50.000 việc | 11,84–25,79 ms | 0,09–0,14 ms |

- **Reservation** · Đo trên ba cặp JVM mới theo thứ tự A → B, B → A, A → B. Mỗi JVM chạy 4 giây ở 500 lượt đọc/s và 10 lượt giữ/s, thêm bốn chu trình đặt vé và hai đăng nhập. Sáu lượt đối soát đạt. Lệnh cập nhật ghế dùng giới hạn chờ khóa 200 ms và rollback sau khi đo. Phép thử ngắn chưa thay thế nghiệm thu ASR-03.
- **Notification** · Phép đo SQL gồm OTP, thư thường và chuyển nhóm khi OTP còn lease. Ở 100 việc, thời gian đổi từ khoảng 0,12–0,13 ms lên 0,14–0,17 ms. Chưa đo thời gian gửi SMTP.
- **Catalogue** · Kiểm thử xác nhận một lần nạp sau commit cục bộ, không nạp lại ở kỳ kiểm tra kế tiếp nếu revision giữ nguyên và phát hiện thay đổi từ instance khác.
- **Chỉ mục Reservation** · Thử bỏ từng chỉ mục V9 trên bảng trips. WAL giảm khoảng 8–10% mỗi lô 5.000 cập nhật ghế, đồng thời truy vấn theo ngày, tuyến hoặc xe tương ứng chậm hơn. Giữ cả ba chỉ mục.

#### V8 và V9 · Truy vấn ADMIN

[Phép đo SQL](../../load-tests/sql/README.md) dùng 49.542 chuyến và 202.291 booking. So sánh V8 ban đầu, V8 chỉ đổi truy vấn, V9 thêm năm chỉ mục trên dữ liệu sao từ V8. Đảo thứ tự ở vòng chẵn, chạy năm vòng, mỗi cấu hình gồm 21 câu với cả `force_custom_plan` và `force_generic_plan`. Bảng ghi trung vị thời gian thực thi SQL theo kế hoạch chung, đơn vị ms. Mỗi trang có tối đa 20 dòng.

| Phép đo | V8 ban đầu | V8 đổi truy vấn | V9 |
|---|---:|---:|---:|
| Trang booking mới nhất | 30,251 | 26,886 | 0,049 |
| Đếm toàn bộ booking | 16,725 | 12,561 | 12,294 |
| Trang booking chờ hoàn tiền | 11,373 | 11,493 | 0,053 |
| Trang booking theo chuyến | 17,641 | 0,036 | 0,036 |
| Trang booking theo USER | 10,492 | 0,041 | 0,035 |
| Đếm booking theo USER | 10,113 | 0,164 | 0,571 |
| Trang chuyến theo tuyến | 3,222 | 2,403 | 0,033 |
| Trang chuyến theo ngày | 3,512 | 2,601 | 0,026 |
| Kiểm tra tuyến chưa có chuyến | 2,000 | 2,148 | 0,030 |
| Kiểm tra xe chưa có chuyến | 2,085 | 2,349 | 0,029 |
| Kiểm tra tuyến chưa có chuyến đang hoạt động | 3,788 | 3,845 | 4,092 |

- PostgreSQL báo tổng dung lượng năm chỉ mục mới là 20 MB trước vòng đo lặp và 22 MB sau khi chạy lại bộ Q1–Q8. Kế hoạch riêng cho truy vấn kiểm tra tuyến chưa có chuyến đang hoạt động giảm từ 3,645 xuống 0,012 ms, trong khi kế hoạch chung chậm hơn. Hai chế độ ép kế hoạch giúp đánh giá độ nhạy của truy vấn. Tần suất từng chế độ khi ứng dụng chạy thực tế còn phụ thuộc PostgreSQL.
- Câu đếm tổng vẫn chiếm phần lớn thời gian SQL của trang booking không lọc. Phép đo không bao gồm chi phí HTTP và ánh xạ dữ liệu.
- Bộ Q1–Q8 bổ sung hai câu đếm tổng tìm chuyến. Mỗi schema chạy 20 kế hoạch có ghi kết quả, gồm 10 câu trước và sau khi tạm bỏ chín chỉ mục trong giao dịch.

#### Các mốc trước

**Kịch bản tại mốc V5.** [Hướng dẫn chạy trên DB tạm](../../load-tests/sql/README.md) thêm 200.000 booking vào dữ liệu mẫu rồi so sánh Q1–Q8 có và không có chín chỉ mục. Các truy vấn quản trị và kiểm tra tham chiếu chạy riêng. Trên PostgreSQL 16 tạm, ba lệnh trong hướng dẫn hoàn tất 44 lượt `EXPLAIN` có ghi kết quả, gồm 8 truy vấn × 2 cấu hình chỉ mục và 14 truy vấn × 2 chế độ lập kế hoạch. Sau `ROLLBACK`, cả 40 chỉ mục vẫn còn. Lần kiểm tra này xác nhận quy trình chạy, chưa thiết lập baseline thời gian cho V5.

**Kết quả lịch sử (V22).** Phép đo `EXPLAIN (ANALYZE, BUFFERS)` dùng bộ dữ liệu riêng gồm 50.000 chuyến và 100.000 booking. Ba chỉ mục `V22` được bật và tắt trong cùng giao dịch. Thời gian dưới đây chỉ tính thực thi SQL, tách biệt với phép đo API.

| Truy vấn | Kế hoạch khi có chỉ mục `V22` | Không có `V22` | Có `V22` |
|---|---|---:|---:|
| Đếm ghế đã xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 ms | 0,222 ms |
| Lọc chuyến đến mốc chuyển trạng thái | `BitmapOr` trên 2 chỉ mục một phần cho `SCHEDULED` và `IN_PROGRESS` | 3,700 ms | 0,016 ms |

### Baseline hiệu năng API

**Mốc kỹ thuật local** · [`919bcef`, ngày 24/11/2026](../../load-tests/results/phase2-before-after.json), đo riêng với [baseline Phase 1 trên Kaggle](../../load-tests/phase1-baseline/README.md). Máy Windows chạy đồng thời công cụ tạo tải, backend và PostgreSQL. Độ phân giải đồng hồ khoảng 15,6 ms. Chỉ dùng các số liệu này để tham chiếu cho môi trường và phiên bản đã đo.

| Thành phần | Cấu hình |
|---|---|
| Máy và JVM | Windows, 16 luồng, Java 21, `-Xmx1g` |
| PostgreSQL | 16.15 trong Docker, 2 CPU, 2 GiB RAM |
| Dữ liệu | DB sạch với 50.000 chuyến tương lai, 100 tuyến và 500 tài khoản kiểm tải |

#### Tìm chuyến có lọc và đặt vé rải đều

Mỗi kịch bản chạy 3 lượt với 40 người dùng ảo (VU) với vai trò `USER`, nghỉ 30–70 ms giữa các thao tác. Mỗi lượt khởi động 8 giây và đo 18 giây. Bảng ghi trung vị của 3 lượt, kèm khoảng nhỏ nhất–lớn nhất trong ngoặc.

| Kịch bản | p95 (ms) | p99 (ms) | Thông lượng |
|---|---:|---:|---:|
| Tìm chuyến có bộ lọc | 250 (109–328) | 328 (140–437) | 225,0 (187,0–450,5) phản hồi 2xx/s |
| Đặt vé rải đều | 234 (140–375) | 359 (203–531) | 223,4 (170,1–321,7) booking/s |

Cả hai kịch bản đều không ghi nhận lỗi. Không có trường hợp DB đã lưu booking nhưng client mất phản hồi.

#### Danh sách chuyến không lọc

Một client gửi yêu cầu tuần tự, khởi động 3 lượt và thu 12 mẫu đo.

| Số chuyến mỗi phản hồi | Dung lượng JSON trung vị | Độ trễ trung vị |
|---:|---:|---:|
| 50.000 | 23.216.895 byte | 1.812 ms |

#### Nhiều USER tranh ghế trên cùng một chuyến

Mỗi lượt dùng một chuyến mới có 40 ghế. Mỗi client gửi một yêu cầu. Mỗi mức đồng thời chạy 3 lượt.

| Client đồng thời | HTTP `201` | HTTP `409` | HTTP `503` | p95 mọi phản hồi (ms) |
|---:|---:|---:|---:|---:|
| 20 | 20 | 0 | 0 | 297 |
| 80 | 40 | 40 | 0 | 907 |
| 160 | 40 | 120 | 0 | 1.531 |

Ở mức 160 client, p95 riêng của phản hồi `201` là **578 ms** (437–1.094 ms). Tất cả các lượt đều đối soát đúng số booking, số ghế còn lại và tổng tiền.
