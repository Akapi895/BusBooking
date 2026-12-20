# Hiệu năng BusBooking trên cùng cặp JAR

Đợt đo ngày 17/12/2026 trên Kaggle CPU. **16/19 cặp hợp lệ** trong 7 kịch bản gốc. [Kịch bản bổ sung](../extended-scenarios.md) dùng cùng hai JAR. Cả 125 lần đối soát DB đều khớp, kể cả các lượt phát tải không đạt và lượt đối chứng.

| Phiên bản | Commit | SHA-256 của JAR |
|---|---|---|
| Phase 1 | `36f6cdb` | `3ad657a93968b385b0be8f65ae01fae86b77d492646aa9626a4d41fae1ec1804` |
| Phase 2 | `102b973` | `92f22310bca429db9640a4ff23bd47f7a27336a35df43ad9092ce0bc90e3a991` |

- 10.000 tài khoản, 50.000 chuyến, 40 ghế/chuyến. Cùng dữ liệu logic và kết quả kiểm tra API trước khi chạy. JVM mới và bản sao PostgreSQL riêng cho mỗi lượt.
- Kaggle cấp 4 CPU. Bộ phát tải và JVM dùng hai nhóm riêng, mỗi nhóm 2 CPU. PostgreSQL cùng máy. Các phiên có thể khác về tải máy chủ.
- [CSV từng lượt](kaggle-102b973.csv) có cả lượt bị loại. Lọc `comparable=True` và loại notebook `cross` khi tính bảng chính. Chọn `measure` cho tải cố định, `during` cho chuyến thường khi có tranh ghế. Dòng `hot` chứa đối soát DB chung cho cả nhóm nóng và nhóm thường chạy cùng.
- Giá trị tính bằng ms, lấy trung vị các P95 theo từng phiên bản trên cùng tập cặp hợp lệ. P95 tính từ lịch phát. Tìm chuyến theo ngày và cặp điểm, đặt vé tính đến khi nhận `CONFIRMED`. Phase 2 cần thêm bước xác nhận. Không gộp các phân vị thành P95 toàn chiến dịch.

## So sánh theo cặp

| Kịch bản | Cặp hợp lệ | Tìm chuyến P1 → P2 | Chi tiết P1 → P2 | Đặt vé P1 → P2 |
|---|---:|---:|---:|---:|
| Read | 3/3 | 12,23 → 5,02 | 4,28 → 4,85 | — |
| Write | 3/3 | — | — | 17,13 → 20,64 |
| Normal | 3/3 | 12,73 → 5,06 | 4,35 → 4,87 | 24,08 → 26,21 |
| High | 3/3 | 16,78 → 5,03 | 6,01 → 4,52 | 28,09 → 30,41 |
| Peak | 0/3 | — | — | — |
| Hotspot · chuyến thường khi có tranh ghế | 3/3 | — | — | 3.217,14 → 886,21 |
| Soak · 60 phút mỗi bản | 1/1 | 11,32 → 4,99 | 4,26 → 3,76 | 12,72 → 23,05 |
| Bổ sung · Peak tăng tải ghi | 0/3 | — | — | — |
| Bổ sung · Mixed Read-Write | 3/3 | 14,94 → 3,62 | 5,20 → 3,44 | 22,31 → 20,18 |

- **Đánh đổi** — Tìm chuyến nhanh hơn ở mọi mức có đủ cặp. Đặt vé chuyến thường khi có tranh ghế giảm 72,5%. Đặt vé ở Write, Normal, High và Soak chậm hơn. Soak chỉ có một cặp, cả hai bản hoàn tất 216.000 thao tác trong 60 phút, không ghi nhận lỗi.
- **Mixed Read-Write** — Mỗi bản có 3.600 lượt đặt và 7.200 lượt đọc kiểm chứng trong ba cửa sổ đo. Không gặp số ghế cũ sau xác nhận. Trung vị P95 từ xác nhận tới khi nhận dữ liệu mới qua tìm kiếm giảm từ 16,39 xuống 3,21 ms. Phép đo này bao gồm thời gian gọi API.
- **Giới hạn** — Chỉ mô tả cấu hình thử nghiệm này. Dữ liệu giá, trạng thái chuyến hủy và thống kê ADMIN chưa được kiểm chứng đầy đủ theo ASR-03.

## Peak và tải ghi

Phase 1 chạm ngưỡng 2.000 tác vụ đang chờ ở cả 3 lượt của mỗi cấu hình. Không dùng P95 từ các lượt dừng sớm để tính mức cải thiện.

| Tải mỗi giây | Phase 2 hoàn tất trong 120 giây, cộng 3 lượt | Sau khi nhận đủ phản hồi | Lượt đạt cả hai cửa sổ | Làm nóng lượt 3 |
|---|---:|---:|---:|---|
| 500 đọc + 10 đặt | 183.597/183.600 | 183.600/183.600 | 2/3 | 14 phản hồi 503 khi đọc, dừng sau 4.836/15.300 thao tác |
| 500 đọc + 25 đặt | 188.997/189.000 | 189.000/189.000 | 2/3 | 6 phản hồi 503 khi đọc, đã phát đủ 15.750 thao tác |

Trong 120 giây đo, Phase 2 không có lỗi ở cả hai mức. P95 giữ ghế trong các cửa sổ đo từ 13,84 đến 31,14 ms. Kết quả sau làm nóng không chứng minh khả năng chịu Peak ngay lúc khởi động.

## Hành trình USER

Phase 2 hoàn tất 90/90 hành trình. Lịch sử khớp ngay sau mỗi lần ghi, đúng chủ vé và khóa chống trùng. Hủy vé trả đủ ghế. Bảng ghi P95 cao nhất trong 3 lượt trên từng nền tải. Với 10 mẫu mỗi lượt, P95 là mẫu lớn nhất.

| Nền tải | Hoàn tất | Đăng nhập | Giữ ghế | Xác nhận | Hủy | Cả hành trình |
|---|---:|---:|---:|---:|---:|---:|
| Normal | 30/30 | 172,2 | 14,9 | 12,9 | 23,7 | 285,9 |
| High | 30/30 | 357,9 | 18,7 | 14,1 | 17,6 | 497,1 |
| Peak | 30/30 | 285,5 | 15,7 | 14,2 | 22,9 | 408,5 |

## Hotspot và ASR-02

P95 riêng thao tác **giữ ghế chuyến thường khi có tranh ghế**, tính từ lịch phát tới `HELD`. Mục tiêu ≤ 500 ms. Mỗi ô ghi ba lượt theo thứ tự chạy. Phiên đối chứng chạy lại cả phép so sánh Hotspot và 4 biến thể trên cùng máy Kaggle, không thay thế kết quả ban đầu.

| Điều kiện | Đợt đầu (ms) | Đối chứng (ms) |
|---|---|---|
| Phép so sánh gốc có xác nhận | 751,37 · 622,47 · 673,90 | 428,55 · 600,25 · 425,47 |
| Sau readiness · chỉ giữ | 349,30 · 449,79 · 332,87 | 579,34 · 336,63 · 470,04 |
| Sau readiness · có xác nhận | 467,24 · 461,22 · 442,10 | 508,52 · 430,32 · 462,27 |
| Sau làm nóng · chỉ giữ | 201,57 · 164,47 · loại lượt 3 | 232,23 · 226,86 · 227,21 |
| Sau làm nóng · có xác nhận | 257,46 · 223,05 · 167,18 | 225,27 · 324,11 · 372,72 |

- Lượt bị loại có độ trải thời điểm gửi 118,20 ms, vượt giới hạn 100 ms. CSV giữ số đo gốc. Mỗi nhóm thường phục vụ đủ 20/20 yêu cầu.
- Cả 11 lượt hợp lệ sau làm nóng đều dưới 500 ms. Sau readiness, cả hai biến thể có lượt vượt ngưỡng. Các lượt ngay sau readiness chỉ dùng để theo dõi khởi động theo ASR-03. Chưa xác định bước xác nhận là nguyên nhân duy nhất. Thứ tự chạy và độ biến thiên giữa JVM có thể ảnh hưởng kết quả.

## Nguồn thực thi

Các notebook Kaggle riêng tư có thể yêu cầu quyền truy cập.

- [Read, Write, Normal](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-fixed-92f22310/1) · [High, Peak, Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-stress-92f22310/1) · [Soak](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-soak-92f22310/1)
- [Peak tăng tải ghi và Mixed Read-Write](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-paired-92f22310/1) · [User Journey](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-journeys-92f22310/1) · [Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-bursts-92f22310/1) · [Đối chứng](https://www.kaggle.com/code/thanhhaiuet/busbooking-p1-cross-92f22310/1)
