# Kiểm soát tải khi nhiều người cùng giữ ghế

**Giữ cấu hình hiện tại** của [Phase 2 `78d0e088`](kaggle-78d0e088.md). Hai phương án thử đều đạt P95 giữ ghế chuyến thường ≤ 500 ms trong 9/9 cặp Hotspot trên Kaggle. Cả hai đều có hai phiên tăng trung vị P95 và chưa cho thấy lợi ích ổn định ở local.

## Thiết kế so sánh theo cặp

Kaggle, 18/12/2026. [CSV từng lượt](admission-78d0e088.csv) ghi SHA-256 của từng JAR. A luôn là `78d0e088`. Mỗi phiên so sánh A với một bản B, thứ tự A → B, B → A, A → B. Mỗi lượt chạy JVM mới, cùng cách làm nóng và bản sao dữ liệu riêng. So sánh trong từng phiên.

| Bản | Thay đổi so với A |
|---|---|
| `e3e905c5` | Khi có yêu cầu chờ suất chung và hàng đợi theo chuyến, tạm giảm một suất trên chuyến đó. Trả lại suất khi áp lực giảm. |
| `c4ae5988` | Tăng hàng đợi chung từ 168 lên 176. Giữ giới hạn chờ theo chuyến ở 160 trên toàn JVM. Số suất giao dịch vẫn là 8. |

## Hotspot

Đợt so sánh này đo ngay sau readiness. Các tỷ lệ trong 500 ms chỉ dùng để so sánh. [Nghiệm thu ASR-02](../ACCEPTANCE.md) đo sau 30 giây tải Normal.

Mỗi vòng chạy 20 chuyến thường riêng rồi đo cùng 160 yêu cầu tranh 40 ghế. Mỗi ô là trung vị của ba lượt, đơn vị ms. Hai cột P95 đo chuyến thường khi có tranh chấp. Cột cuối đo thời gian đến khi giữ đủ 40 ghế trên chuyến nóng.

| Bản B | Phiên | P95 giữ ghế A → B | P95 đến xác nhận A → B | Giữ đủ 40 ghế A → B |
|---|---|---:|---:|---:|
| Giảm động | 1 | 417 → 424 | 549 → 561 | 1.171 → 1.112 |
| Giảm động | 2 | 315 → 337 | 433 → 430 | 956 → 950 |
| Giảm động | 3 | 497 → 415 | 606 → 510 | 1.219 → 1.120 |
| Tăng hàng đợi | 1 | 418 → 431 | 532 → 548 | 1.126 → 1.123 |
| Tăng hàng đợi | 2 | 370 → 360 | 514 → 517 | 1.005 → 1.062 |
| Tăng hàng đợi | 3 | 279 → 304 | 346 → 354 | 842 → 801 |

Toàn bộ 18 cặp hợp lệ. A đạt ngưỡng giữ ghế ở 7/9 vòng khi đối chiếu với bản giảm động và 8/9 vòng khi đối chiếu với bản tăng hàng đợi. Mỗi lượt hoàn tất 20 yêu cầu thường, bán đủ 40 ghế và trả về hết ghế cho 120 yêu cầu còn lại.

## Peak

500 lượt đọc và 10 lượt đặt vé mỗi giây. Tách 30 giây ngay sau readiness khỏi 120 giây đo tiếp theo. Thời gian khởi động biến động giữa các JVM, nên chưa thể quy toàn bộ chênh lệch cho hàng đợi.

| Bản B | P95 giữ ghế 30 giây đầu A → B | P95 giữ ghế 120 giây tiếp A → B | P95 đến xác nhận 120 giây tiếp A → B |
|---|---:|---:|---:|
| Giảm động | 52 → 191 | 14,73 → 15,81 | 24,86 → 27,16 |
| Tăng hàng đợi | 98 → 54 | 13,91 → 15,57 | 23,85 → 26,84 |

- **Giảm động** · 3/3 cặp hợp lệ. Các giá trị trong bảng là trung vị P95 từng lượt, đơn vị ms.
- **Tăng hàng đợi** · 2/3 cặp hợp lệ. Ở lượt B thứ ba, bộ phát chỉ khởi chạy 3.451/15.300 thao tác trong cửa sổ đầu. Có 244 phản hồi HTTP 503, đều ở API đọc. Trong 120 giây tiếp theo, B hoàn tất 61.200 thao tác nhưng P95 đặt vé vẫn là 1.450 ms. Giữ lượt này trong CSV và loại cả cặp khỏi bảng. Chưa xác định nguyên nhân lỗi đọc.
- **Đối soát** · 84/84 lần đối soát DB khớp trên Kaggle, bao gồm cả cặp bị loại. Không có vi phạm số ghế.

## Kiểm tra local

- Trong hai lượt có đo thời gian từng bước, bản giảm động có P95 giữ ghế 945 và 629 ms. Một yêu cầu thường nhận 503 trước khi thử lại. Bản tăng hàng đợi có P95 596 và 560 ms. Mỗi lượt đối soát khớp 60/60.
- [Kiểm thử sức chứa](../../src/test/java/com/example/busbooking/api/BookingAdmissionTest.java) giữ mở 8 giao dịch giả lập và phát 172 yêu cầu còn lại. Hàng đợi 168 chỗ từ chối 4 yêu cầu với lý do `queue_full`. Tăng riêng cấu hình lên 176 chỗ thì không có yêu cầu bị từ chối trong tình huống này.
- Kiểm thử cố tình ngăn giao dịch hoàn tất để đo sức chứa. Số yêu cầu thực sự phải chờ còn phụ thuộc tốc độ phát và tốc độ xử lý. Chưa có bằng chứng gắn lỗi 503 ở local với nguyên nhân cụ thể này.
