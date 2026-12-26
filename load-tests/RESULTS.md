# Kết quả kiểm thử hiệu năng S1–S8 (Performance Test Results)

- [S1–S4 · So sánh Phase 1 và Phase 2](#đối-chiếu-hiệu-năng-phase-1-và-phase-2)
- [S1 · Tải cố định](#tải-cố-định-trên-phase-2)
- [S2 · Cô lập chuyến nóng](#giữ-ghế-trên-chuyến-thường-asr-02)
- [Kiểm chứng quyết định kiến trúc](#kiểm-chứng-quyết-định-kiến-trúc)
- [S5–S7 · Độ bền, ngưỡng tải và phục hồi](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi)
- [S8 · Khả năng mở rộng](#s8--khả-năng-mở-rộng)
- [Đối chiếu Kaggle và local](#đối-chiếu-kiểm-tra-trên-kaggle-và-môi-trường-cục-bộ)

[Hướng dẫn chạy](README.md) · [Kế hoạch và SLO](TEST-PLAN.md) · [Chương 08 · Ma trận nghiệm thu ASR](../docs/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix)

| Phép đo | Điểm kết thúc và phạm vi |
|---|---|
| [So sánh theo cặp S1–S4](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | Đặt vé đến `CONFIRMED`. Hai phiên bản chạy cùng lịch tải, mỗi lượt dùng DB riêng và một JVM. |
| [Tải cố định S1](#tải-cố-định-trên-phase-2) và [tranh ghế S2](#giữ-ghế-trên-chuyến-thường-asr-02) | Giữ ghế đến `HELD` trên Phase 2. Dùng kết quả này để đánh giá SLO giữ ghế. |
| [S5–S7](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) và [S8](#s8--khả-năng-mở-rộng) | Đo độ bền, ngưỡng tải, phục hồi và khả năng mở rộng của Phase 2 trên cấu hình Kaggle đã thử. |

**Cách đọc số liệu.** P95 là phân vị thứ 95 của độ trễ trong một lượt. Mean ± Std biểu thị trung bình và độ lệch chuẩn mẫu giữa các lượt hợp lệ cùng điều kiện. VU là người dùng ảo.

## Đối chiếu hiệu năng Phase 1 và Phase 2

Kaggle CPU · `97886a6` → `370ee33` · 50/60 cặp hợp lệ (artifact ngoài Git) · 140/140 lượt đối soát DB đạt (artifact ngoài Git).

Mỗi mức có 10 vòng. Mức giảm P95 được tính cho từng cặp rồi lấy trung bình. Giá trị âm cho biết Phase 2 chậm hơn. Các vòng cùng cấu hình dùng chung phiên CPU.

| Kịch bản | Thao tác | P95 Phase 1 (ms) | P95 Phase 2 (ms) | Giảm theo cặp (%) |
|---|---|---:|---:|---:|
| S1 Normal | Tìm chuyến | 13,01 ± 0,39 | 5,07 ± 0,06 | 61,0 ± 1,2 |
| S1 Normal | Chi tiết chuyến | 4,38 ± 0,18 | 4,78 ± 0,07 | -9,1 ± 4,1 |
| S1 Normal | Đặt vé | 23,51 ± 1,41 | 26,06 ± 1,31 | -11,1 ± 7,9 |
| S1 High | Tìm chuyến | 15,65 ± 0,91 | 3,84 ± 0,15 | 75,4 ± 1,4 |
| S1 High | Chi tiết chuyến | 5,73 ± 0,72 | 3,50 ± 0,13 | 38,1 ± 6,6 |
| S1 High | Đặt vé | 27,64 ± 3,37 | 20,99 ± 1,16 | 23,2 ± 8,9 |
| S1 Peak | Đặt vé | Dừng sớm | 25,80 ± 2,43 | Thiếu đối chứng |
| S2 Hotspot | Đặt vé chuyến thường khi tranh ghế | 2.670,66 ± 118,89 | 416,48 ± 53,42 | 84,4 ± 2,3 |
| S2 Hotspot | Đặt vé chuyến nóng | 2.254,20 ± 62,66 | 919,66 ± 58,08 | 59,2 ± 2,9 |
| S3 Mixed | Tìm chuyến | 21,52 ± 4,17 | 4,90 ± 0,49 | 76,8 ± 2,6 |
| S3 Mixed | Đặt vé | 36,13 ± 8,45 | 26,31 ± 3,26 | 25,2 ± 11,4 |
| S4 High | Toàn hành trình USER | 377,49 ± 46,08 | 232,35 ± 16,41 | 37,5 ± 10,1 |

- **Normal** · P95 xem chi tiết tăng 0,40 ms, đặt vé tăng 2,55 ms. Phép đo toàn hệ thống chưa tách được nguyên nhân.
- **Peak** · Phase 1 dừng sau 4.546–7.753 thao tác. Phase 2 hoàn tất 61.200/61.200 mỗi vòng. Cả 10 cặp bị loại khỏi so sánh.

<details>
<summary>Đối soát S2–S4 và dữ liệu từng cặp đo</summary>

- **S2 Hotspot** · Mỗi vòng, mỗi phiên bản bán đủ 40 ghế, ghi nhận 120 kết quả hết ghế và phục vụ 20/20 yêu cầu chuyến thường.
- **S3 Mixed** · Đọc ngay sau xác nhận (artifact ngoài Git) trên mỗi phiên bản có 12.000 lượt tìm chuyến và 12.000 lượt xem chi tiết, 0 phản hồi cũ, 0 lỗi kiểm tra. P95 từ lúc nhận xác nhận đến phản hồi mới đầu tiên qua 10 vòng giảm từ **23,66 ± 4,27 xuống 4,57 ± 0,56 ms** khi tìm chuyến và từ **8,78 ± 1,89 xuống 4,01 ± 0,46 ms** khi xem chi tiết. Số đo gồm cả thời gian gọi API.
- **S4 High** · Mỗi phiên bản hoàn tất 1.000/1.000 hành trình, 100 mỗi vòng.

[So sánh theo cặp](comparison/README.md) gồm 120 lượt chính và 20 lượt đối chứng chuyến thường khi đối soát dữ liệu.

Thống kê (artifact ngoài Git) · Từng cặp P95 (artifact ngoài Git) · Cửa sổ đo (artifact ngoài Git) · Peak và hành trình Phase 2 (artifact ngoài Git) · [Baseline Locust riêng](results/baseline/README.md)

</details>

## Tải cố định trên Phase 2

`fixed` đạt 12/12 lượt (artifact ngoài Git) gồm 9 lượt S1 và 3 cặp S2. Đo đến `HELD`. S1 báo Mean ± Std của P95 qua ba vòng, mỗi vòng đo 120 giây sau 30 giây làm nóng.

| S1 | Lượt đọc/s | Lượt giữ ghế/s | P95 tìm chuyến (ms) | P95 giữ ghế (ms) |
|---|---:|---:|---:|---:|
| Normal | 50 | 1 | 5,14 ± 0,13 | 16,03 ± 1,37 |
| High | 200 | 10 | 4,34 ± 0,13 | 12,87 ± 0,55 |
| Peak | 500 | 10 | 5,55 ± 0,16 | 17,52 ± 0,45 |

## Giữ ghế trên chuyến thường (ASR-02)

**S2 đạt 3/3 cặp.** Sau 30 giây tải Normal, mỗi nhóm thường giữ đủ 20/20 ghế. Khi thêm 160 yêu cầu tranh 40 ghế trên một chuyến nóng, P95 chuyến thường vẫn dưới SLO 500 ms.

| P95 giữ ghế (ms) | Mean ± Std (n = 3) | Cao nhất |
|---|---:|---:|
| Chạy riêng | 14,23 ± 0,81 | 14,91 |
| Khi có tranh ghế trên chuyến nóng | 220,45 ± 148,16 | 391,49 |

## Kiểm chứng quyết định kiến trúc

6/6 cặp đối chứng (artifact ngoài Git) trên cùng JAR Phase 2 ở High. Mỗi thử nghiệm dùng ba cặp.

| Cơ chế | Kết quả | Giới hạn |
|---|---|---|
| Ghép dữ liệu và lưu đệm danh mục | TTL danh mục 0 → 30 giây. P95 tìm chuyến 7,14 ± 0,59 → 4,51 ± 0,24 ms. Mỗi vòng 90.173 → 32.693 lệnh SQL. | SQL tính toàn DB. Chưa đo riêng tác động của việc ghép dữ liệu chuyến qua hợp đồng module. |
| Xác thực hai giai đoạn | Thêm 2 đăng nhập/s. Thành công 720/720, P95 146,67 ± 5,91 ms. | Hạn mức IP 150 lượt/phút. Cả hai cấu hình dùng xác thực hai giai đoạn. |
| Tồn ghế và kiểm soát đồng thời | S2 bán đúng sức chứa, giữ ghế chuyến thường đạt SLO. | Chưa tách tác động của kiểm soát tiếp nhận và thu hồi ghế. |

## S5–S7 · Tải dài, ngưỡng tải và phục hồi

Phase 2 `370ee33` trên Kaggle CPU, một JVM. S5 và S7 lấy 264 VU làm mốc tính tải. Phiên gốc thiếu ba phản hồi S7 nên vẫn mang trạng thái `FAIL_OR_INCOMPLETE`. Bảng dưới dùng ba lượt xác nhận S7 độc lập.

| Kịch bản | Kết quả | Kết luận |
|---|---|---|
| S5 · Soak (artifact ngoài Git) | 171 VU trong 60 phút, 1.770.993 yêu cầu. P95 đọc/ghi 28/34 ms. | 0 lỗi ngoài dự kiến, đối soát khớp 309.945 booking. |
| S6 · Capacity (artifact ngoài Git) | 264 VU đạt 3/3, 277 VU vượt SLO 3/3. | Khoảng rộng 4,92%, RSD thông lượng cận dưới 2,65%. |
| S7 · Spike | 52 → 528 → 52 VU. Phục hồi lần lượt 7, 9 và 9 giây. | Xác nhận trực tiếp 3/3 (artifact ngoài Git). Đối soát đủ 227.822 request và 54.186 booking, gồm cả booking khi làm nóng. |

**Ở đỉnh 528 VU, P95 đọc vượt ngưỡng 300 ms trong cả ba lượt S7.** Tiêu chí phục hồi được chấm riêng từ lúc bắt đầu hạ tải. Sau khi trở về 52 VU, P95 đọc đạt 9,00 ± 1,00 ms và P95 ghi đạt 13,67 ± 2,08 ms.

<details>
<summary>S5 · So sánh tài nguyên trong 10 phút đầu và 10 phút cuối</summary>

| Trung bình theo cửa sổ (artifact ngoài Git) | 10 phút đầu | 10 phút cuối |
|---|---:|---:|
| CPU Java (% một lõi) | 81,65 | 74,63 |
| RSS Java (MiB) | 608,07 | 612,91 |
| Số phiên PostgreSQL đang hoạt động có sự kiện chờ | 1,14 | 1,14 |

RSS tăng 4,84 MiB (+0,8%). Không thấy phiên bị chặn trong 118 mẫu DB mỗi cửa sổ. Một lượt Soak chỉ phản ánh 60 phút quan sát.

</details>

<details>
<summary>S6 · Thông lượng và độ trễ tại 264, 277, 305 và 336 VU</summary>

| VU | Loại phép đo | Request thành công/s | P95 đọc (ms) | P95 ghi (ms) | Đạt SLO |
|---:|---|---:|---:|---:|---:|
| 264 | Xác nhận | 658,12 ± 17,44 | 239,33 ± 30,66 | 120,67 ± 10,41 | 3/3 |
| 277 | Xác nhận | 649,38 ± 19,93 | 339,67 ± 42,85 | 147,00 ± 14,42 | 0/3 |
| 305 | Quá tải | 634,67 | 449 | 182 | 0/1 |
| 336 | Quá tải | 622,73 | 587 | 230 | 0/1 |

- **Giới hạn** · Khi tăng tải vượt 264 VU, thông lượng trung bình giảm và độ trễ đọc tăng. Ở một lượt 277 VU, P95 đọc chung là 292 ms nhưng tìm chuyến có lọc đạt 318 ms, vượt SLO 300 ms.
- **Toàn vẹn** · Cả tám lượt trên đều khớp DB, 0 lỗi ngoài dự kiến và 0 yêu cầu bị từ chối. CSV lưu cả các bước thăm dò quá tải và xác nhận trước đó. Chỉ dùng `final_confirmation=true` để tính Mean ± Std cho hai đầu khoảng cuối.

</details>

<details>
<summary>S7 · Phân biệt thời gian hạ tải, thời gian phục hồi và độ trễ sau đỉnh</summary>

Ba phiên Kaggle độc lập dùng cùng JAR, mốc S6 và tiêu chí đã chốt trước khi chạy. [Chấm lại từ nhật ký](tools/analysis/rescore_spike.py) khớp cả ba kết quả trực tiếp. Không có lỗi, timeout hay request chưa kết thúc. Hậu kiểm API đạt 5/5 mỗi lượt.

| Chỉ số | Lượt 1 | Lượt 2 | Lượt 3 | Mean ± Std |
|---|---:|---:|---:|---:|
| P95 đọc tại đỉnh (ms) | 565 | 1.029 | 754 | 782,67 ± 233,32 |
| Thời gian hạ tải (s) | 10,46 | 9,87 | 9,58 | 9,97 ± 0,45 |
| Thời gian phục hồi (s) | 7 | 9 | 9 | **8,33 ± 1,15** |
| P95 đọc sau khi về 52 VU (ms) | 8 | 10 | 9 | **9,00 ± 1,00** |
| P95 ghi sau khi về 52 VU (ms) | 12 | 16 | 13 | **13,67 ± 2,08** |
| P95 đọc cả 120 giây, gồm hạ tải (ms) | 215 | 358 | 350 | 307,67 ± 80,35 |

- **Tại đỉnh** · P95 đọc vượt 300 ms ở cả ba lượt. Trạng thái chung của giai đoạn phát tải là `SLO_BREACH`. Kết quả S7 xác nhận khả năng phục hồi, chưa chứng minh hệ thống duy trì SLO ở 528 VU.
- **Phục hồi** · Tính từ lúc bắt đầu hạ tải đến hết 5 giây liên tiếp đạt SLO, giới hạn 30 giây. Độ trễ có thể trở lại ngưỡng trước khi số VU giảm về 52. Chấm riêng 50.380 request ở mức nền sau đỉnh.
- **Đối chiếu** · Ba lượt chấm hồi cứu (artifact ngoài Git) trước đây phục hồi trong 9–10 giây. Giữ riêng dữ liệu này, không đưa vào thống kê xác nhận.

</details>

## S8 · Khả năng mở rộng

**Phiên đầy đủ (artifact ngoài Git) · 23/24 lượt đạt** trên Phase 2 `370ee33`. User 9/9, Transaction 8/9, Data 9/9. Transaction và Data dùng chung ba lượt ở 10 giữ ghế/s với 100.000 vé. Mỗi lượt chạy trên một JVM mới.

| Trục · thao tác | Mức | Đạt | P95 (ms) | Thông lượng | P99 tối đa (ms) | 503 trước đo |
|---|---|---:|---:|---:|---:|---:|
| User · đọc / ghi | 50 VU | 3/3 | 10,00 ± 1,00 / 13,67 ± 0,58 | 146,19 ± 0,14 | 41,00 | 0 |
| User · đọc / ghi | 100 VU | 3/3 | 12,67 ± 1,53 / 18,33 ± 1,53 | 292,04 ± 1,58 | 62,00 | 0 |
| User · đọc / ghi | 200 VU | 3/3 | 60,00 ± 28,00 / 65,33 ± 22,12 | 559,44 ± 13,67 | 217,00 | 26 |
| Transaction · giữ ghế | 5 giữ/s | 3/3 | 22,04 ± 3,29 | 5,00 ± 0,00 | 67,05 | 0 |
| Transaction · giữ ghế | 10 giữ/s | 3/3 | 19,83 ± 1,16 | 10,00 ± 0,00 | 59,28 | 0 |
| Transaction · giữ ghế | 20 giữ/s | 2/3 | Chỉ có 2 lượt hợp lệ | — | — | 104 |
| Data · lịch sử | 100 nghìn vé | 3/3 | 13,38 ± 0,46 | 10,00 ± 0,00 | 59,28 | 0 |
| Data · lịch sử | 1 triệu vé | 3/3 | 13,42 ± 0,98 | 10,00 ± 0,00 | 46,74 | 0 |
| Data · lịch sử | 5 triệu vé | 3/3 | 14,90 ± 2,55 | 10,00 ± 0,00 | 53,23 | 0 |

- **Thống kê** · Mean ± Std của ba lượt hợp lệ cùng mức. User đo request/s, hai trục còn lại đo lượt giữ ghế/s với 200 lượt đọc/s. P99 lấy giá trị cao nhất trong các thao tác và lượt cùng mức.
- **Khởi động** · 0 lỗi 500 và 130 lỗi 503 trước đo. Lượt 06 dừng sau 5,63 giây với 104 phản hồi 503 ở các API đọc. Hai lượt còn lại tại 20 giữ ghế/s có P95 giữ ghế 20,49 và 18,06 ms. Không gộp với phiên chạy riêng.

<details>
<summary>Phân tích 130 phản hồi HTTP 503 trước cửa sổ đo</summary>

| Lượt gốc | Phạm vi | HTTP 503 trước đo | Hết thời gian chờ hàng đợi đọc | Hết thời gian chờ kết nối DB khi xử lý HTTP |
|---|---|---:|---:|---:|
| 06 | 20 giữ ghế/s | 104 | 104 | 0 |
| 14 | 200 VU | 20 | 19 | 1 |
| 19 | 200 VU | 6 | 6 | 0 |

Bộ đếm Micrometer cộng dồn theo JVM. Tổng số lần hết thời gian chờ khớp số phản hồi 503, nhưng chưa có liên kết theo từng request. 23 lượt vào được cửa sổ đo đều không ghi nhận lỗi.

</details>

### Khả năng mở rộng theo giao dịch (Transaction Scalability) ở 20 lượt giữ ghế/s

**Chạy riêng đạt 3/3 (artifact ngoài Git)** · Cùng JAR, 100.000 vé lịch sử. Mỗi JVM làm nóng 30 giây và đo 120 giây. Đủ 72.000/72.000 lượt đọc và 7.200/7.200 lượt giữ ghế, không lỗi trong cửa sổ đo. Đối soát dữ liệu khớp cả ba lượt.

<details>
<summary>P95 và thông lượng của 3 lượt xác nhận riêng</summary>

| Lượt | HTTP 500 / 503 trước đo | P95 cao nhất trong các API đọc (ms) | P95 giữ ghế (ms) | Giữ ghế/s |
|---|---:|---:|---:|---:|
| 1 | 0 / 0 | 37,06 | 18,64 | 20,00 |
| 2 | 0 / 0 | 34,84 | 17,18 | 20,00 |
| 3 | 0 / 0 | 33,19 | 16,09 | 20,00 |
| Mean ± Std | — | 35,03 ± 1,94 | 17,30 ± 1,28 | 20,00 ± 0,00 |

</details>

[Chấm lại từ ZIP](tools/analysis/evaluate_s8.py) · SHA-256 và mã thoát (artifact ngoài Git). Phiên riêng xác nhận mức 20 giữ ghế/s, không thay thế lượt 06. Phiên đầy đủ vẫn là **23/24**, chưa đạt `SCALABILITY_PASS`. Ba lần khởi động thành công chưa chứng minh đã loại bỏ lỗi 503.

### Khả năng mở rộng theo người dùng (User Scalability) ở 200 VU

| Lượt | HTTP 500 / 503 trước đo | P95 đọc (ms) | P95 ghi (ms) | Request thành công/s | Lỗi khi đo |
|---|---:|---:|---:|---:|---:|
| 3 | 0 / 0 | 32 | 42 | 573,70 | 0 |
| 14 | 0 / 20 | 88 | 86 | 546,45 | 0 |
| 19 | 0 / 6 | 60 | 68 | 558,16 | 0 |

<details>
<summary>Lịch sử S8 trên các JAR trước đây, tách riêng khỏi kết quả của 370ee33</summary>

| JAR | Phạm vi và kết quả |
|---|---|
| `007bf3bc` (artifact ngoài Git) | Phiên trước đạt 24/24, 1 phản hồi 503 trước đo. |
| `1586bcf4` (artifact ngoài Git) | Chỉ 200 VU, 3/3 đạt. Trung vị P95 đọc/ghi 28/35 ms, 4 lỗi 503 trước đo. |
| Ban đầu (artifact ngoài Git) | Đạt 34/48 lượt theo cách chấm gốc. Tại 200 VU, P95 đọc cao nhất 685 ms. |
| `58c295db` (artifact ngoài Git) | Tối ưu truy vấn và làm nóng. Đạt 48/48, còn 50 phản hồi 503 trước đo ở 200 VU. |
| `9e29318b` (artifact ngoài Git) | Chia sẻ truy vấn trùng. 48/48 lượt đạt (artifact ngoài Git), 0 lỗi khi đo. Trước đo có 2 phản hồi 500 và 1 phản hồi 503. |
| `d9549ecd` (artifact ngoài Git) | 47/48 theo cách chấm gốc, 48/48 theo SLO (artifact ngoài Git). Có 71 lỗi 503 trước đo và 4 khi đo. Lượt 11 phiên A đạt 199,967/200 lượt đọc/s, tỷ lệ lỗi cao nhất theo thao tác 0,0417%. |
| `a59ca155` (artifact ngoài Git) | Bản kết hợp đạt 24/24, 0 lỗi khi đo. Trước đo (artifact ngoài Git) ở 200 VU có 1 phản hồi 500 và 17 phản hồi 503. |

Trung vị theo mức tải (artifact ngoài Git) · Các phiên độc lập, chưa tách được ảnh hưởng của CPU và thay đổi mã nguồn.

| Chỉ số | `9e29318b` · 2 phiên | `a59ca155` · 1 phiên |
|---|---:|---:|
| Thông lượng thành công ở 200 VU | 579,23 request/s | 566,21 request/s |
| P95 đọc / ghi ở 200 VU | 23 / 29,5 ms | 42 / 52 ms |
| P95 giữ ghế ở 20 lượt/s | 16,33 ms | 20,05 ms |
| P95 lịch sử với 5 triệu vé | 11,18 ms | 13,30 ms |

[Quy tắc chấm S8](TEST-PLAN.md#s8--scalability-testing) · [Công cụ và dữ liệu từng phiên](README.md#đọc-kết-quả)

</details>

## Đối chiếu kiểm tra trên Kaggle và môi trường cục bộ

Nhóm kiểm tra nghiệp vụ, đồng thời và lỗi giả lập được chấm riêng với các cặp đo hiệu năng.

| Môi trường | Kết quả | Phạm vi |
|---|---|---|
| Kaggle · bộ cũ | `acceptance` 15/18, `two` 15/18, `reference` 14/18 | Cả ba phiên trả mã 2. Giữ nguyên kết quả gốc. |
| Local · bộ mới | [20/20 ca](TEST-PLAN.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập), 44/44 thao tác API | Đối soát DB sau từng ca. Chưa có kết quả chạy lại trọn bộ 20 ca này trên Kaggle. |

<details>
<summary>Bốn khác biệt giữa hai bộ kiểm tra</summary>

- Môi trường cô lập, một JVM Java 21 với `-XX:TieredStopAtLevel=1` để rút ngắn thời gian khởi động, PostgreSQL 16 và Mailpit 1.32.0.
- JAR local có SHA-256 `898536ab13082e9316d35b5a9d82ed20601242681996a91afbcb41da523b4c3c`. Dùng cấu hình `acceptance` với 10.000 người dùng, 50.000 chuyến và 100 vòng tranh ghế.

| Kiểm tra | Kết quả Kaggle với bộ cũ | Kết quả local với bộ mới |
|---|---|---|
| Hủy vé | `concurrency.cancel` kỳ vọng 10 lần `200`. Lượt đầu có 2 lần `200` và 8 lần `503`. | [Hủy lặp](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) trả cùng vé. Khi giữ đủ hai suất, 8 yêu cầu vượt hạn mức nhận `503`. Sau khi thử lại, số ghế khớp. |
| Gửi lại OTP | `concurrency.otp` kỳ vọng `202` và `429`, thực tế cùng trả `202`. | Hai phản hồi `202` đúng [hợp đồng](../docs/05-api-design.md#531-xác-thực-authentication). Mỗi tài khoản có một thư, mã dùng được một lần. |
| Thử lại sau timeout | `fault.timeout_retry` nhận `503` trước hạn đọc 400 ms của client. | [Chờ khóa DB](../src/test/README.md#đặt-vé-và-quản-lý-chuyến) trả `503` và không ghi vé. Khi mất phản hồi sau `201`, thử lại nhận đúng vé đã ghi. |
| Phục hồi sau chờ khóa | `fault.db_lock_wait_recovery` trượt riêng ở phiên `reference`. | Quan sát được 2 giao dịch chờ khóa. Trong 50 yêu cầu, 48 nhận `503` và 2 nhận `201`. Tồn ghế khớp. S7 đo riêng phục hồi sau quá tải. |

</details>

## Dữ liệu theo phiên bản

- [Baseline Phase 1](results/baseline/README.md) · [Mốc kỹ thuật `919bcef`](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/phase2-before-after.json)
- S8 · Ban đầu (artifact ngoài Git) · `58c295db` (artifact ngoài Git) · `9e29318b` (artifact ngoài Git) · `d9549ecd` (artifact ngoài Git)
- ASR-02 · Ba cặp sau tải Normal (artifact ngoài Git)
- [Peak và Hotspot sau khi cải thiện khởi động](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-78d0e088.md) · Hai bản Phase 2 (artifact ngoài Git) · Đối chiếu với Phase 1 và đo bổ sung (artifact ngoài Git)
- [Bảy kịch bản trước khi thay đổi warm-up](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-b13d4d65.md) · CSV từng lượt (artifact ngoài Git)
- [Kết quả trước tối ưu tại `102b973`](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/kaggle-102b973.md) · CSV từng lượt (artifact ngoài Git)
- [Tối ưu đặt vé trong Phase 2](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/booking-optimization.md) · So sánh trước và sau thay đổi ở Write, Peak và Hotspot.
- [Đối chứng kiểm soát tiếp nhận](https://github.com/Akapi895/BusBooking/blob/91c021af0b1cfed158f0f97702b6a5e3be01fb15/load-tests/results/admission-78d0e088.md) · Các lượt so sánh trước khi tích hợp (artifact ngoài Git)
