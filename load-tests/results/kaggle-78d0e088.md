# Cold Start và Hotspot Isolation

Kaggle, 18/12/2026. **Ở Peak, P95 giữ ghế trong 30 giây đầu giảm 92,1%** khi làm nóng song song các truy vấn đọc trước readiness. Thời gian chờ ứng dụng sẵn sàng tăng 2,42 giây. Với 25 lượt đặt vé/s hoặc khi nhiều người tranh ghế, chưa thể bảo đảm P95 giữ ghế luôn trong 500 ms.

## So sánh hai bản Phase 2

[CSV từng lượt](kaggle-78d0e088-direct.csv) · A là [bản trước](kaggle-b13d4d65.md) `b13d4d65`, B là `78d0e088`. Chỉ thay đổi [PublicReadWarmup](../../src/main/java/com/example/busbooking/discovery/internal/web/PublicReadWarmup.java). Ứng dụng thử từng truy vấn, sau đó chạy song song tối đa bốn truy vấn và tái sử dụng kết nối HTTP theo [ADR-008](../../docs-improvement/adr/ADR-008-cache-catalogue-snapshots.md). Không tạo đặt vé giả.

Mỗi ô là trung vị của ba P95, đơn vị ms. Tìm chuyến theo ngày và cặp điểm. Cả hai mức tải đều có 500 lượt đọc/s. Mỗi mức có 3/3 cặp hợp lệ.

| Lượt đặt/s | Cửa sổ sau readiness | Tìm chuyến A → B | Giữ ghế A → B | Đặt đến khi xác nhận A → B |
|---:|---|---:|---:|---:|
| 10 | 30 giây đầu | 1.104,62 → 226,03 | 643,01 → 50,96 | 1.282,26 → 85,13 |
| 10 | 120 giây tiếp theo | 3,63 → 3,57 | 14,74 → 13,29 | 24,81 → 22,78 |
| 25 | 30 giây đầu | 2.473,61 → 1.736,81 | 2.009,27 → 1.273,36 | 3.931,77 → 2.506,96 |
| 25 | 120 giây tiếp theo | 5,55 → 5,43 | 17,95 → 17,81 | 31,29 → 30,49 |

- **Peak** · P95 giữ ghế của B lần lượt là 127, 51 và 47 ms trong 30 giây đầu. Tìm chuyến có một lượt 568 ms, vượt mục tiêu 300 ms. Trung vị thời gian khởi động tăng từ 23,61 lên 26,03 giây.
- **Peak tăng tải ghi** · Trong 30 giây đầu, cả ba lượt của B đều vượt 500 ms ở bước giữ ghế. Trung vị thời gian khởi động tăng từ 23,99 lên 27,86 giây.

### Chuyến thường khi có tranh ghế

| Phiên | Cặp hợp lệ | P95 giữ ghế A → B (ms) | P95 đến xác nhận A → B (ms) |
|---|---:|---:|---:|
| Hotspot | 2/3 | 403,56 → 379,44 | 510,48 → 514,05 |
| Lặp lại | 3/3 | 312,12 → 242,89 | 443,70 → 339,56 |

Bước giữ ghế nhanh hơn ở trung vị của cả hai phiên. Lợi ích cho cả luồng đặt vé thay đổi theo phiên. Phiên đầu loại cặp thứ hai vì bộ phát gửi trễ hơn 100 ms ở 2/160 yêu cầu, vượt tỷ lệ cho phép 1%.

**Các phương án đã loại**

[Thử nghiệm bổ sung về Admission Control](admission-78d0e088.md) so sánh trực tiếp bản này với hai phương án điều chỉnh suất xử lý và sức chứa hàng đợi.

- Hạ giới hạn giữ ghế đồng thời mỗi chuyến từ 2 xuống 1 trên [bản thử `3f23934f`](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-one-3f23934f/1) làm thời gian giữ đủ 40 ghế tăng từ 860 lên 1.052 ms. Giữ giới hạn 2.
- Giới hạn tối đa bốn lượt xác nhận đồng thời trên `86cd7620` gây lỗi HTTP 503 ở 4 và 1 yêu cầu trong hai lượt kiểm tra local. DB ghi nhận 60 lượt đặt mỗi vòng, nhưng bộ phát chỉ nhận 56 và 59 xác nhận.
  - Trên Kaggle, giữ nguyên warm-up và chỉ thêm giới hạn xác nhận cho kết quả trái chiều. P95 giữ ghế chuyến thường từ 353 lên 361 ms ở [phiên 1](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-hot2-86cd7620/1) và từ 499 xuống 397 ms ở [phiên 2](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-hot3-86cd7620/1).
  - Phiên 2 loại một cặp vì bộ phát mất 145 ms. Bản `78d0e088` làm đối chứng còn hai lượt 513 và 526 ms. Kaggle không ghi nhận lỗi 503 trong các phiên này.

**Giới hạn trên máy local** · Hai lượt không bật đo thời gian từng bước của bản chọn có P95 giữ ghế chuyến thường 742 và 696 ms. Một lượt có 28 phản hồi 503 trên chuyến nóng trước khi thử lại. Cả hai lượt đối soát khớp 60/60. Hai lượt bật đo từng bước cũng vượt ngưỡng, lần lượt 615 và 548 ms. Không gộp kết quả local với Kaggle.

## So sánh với Phase 1

[CSV từng lượt và đối soát](kaggle-78d0e088.csv) · Phase 1 tại `36f6cdb` đặt trực tiếp. Phase 2 giữ ghế rồi xác nhận. So sánh toàn bộ thời gian từ lịch phát đến `CONFIRMED`.

| Kịch bản | Cặp hợp lệ | Phase 1 | Phase 2 |
|---|---:|---:|---:|
| Peak · số thao tác hoàn tất | 0/3 | 14.391/183.600 | 183.600/183.600 |
| Peak tăng tải ghi · số thao tác hoàn tất | 0/3 | 14.157/189.000 | 189.000/189.000 |
| Hotspot · P95 đặt vé chuyến thường | 3/3 | 3.030,37 ms | 474,43 ms |
| Hotspot · P95 đặt vé thành công trên chuyến nóng | 3/3 | 2.462,84 ms | 1.096,14 ms |

Phase 1 chạm giới hạn 2.000 tác vụ chờ và dừng sớm ở cả hai mức Peak. Không tính chênh lệch P95 giữa hai phase ở các mức này. Phase 2 hoàn tất 183.598 và 188.998 thao tác trong cửa sổ đo. Bảng tính cả phản hồi đến sau cửa sổ.

**Độ biến thiên giữa các phiên** · Ở mức 25 lượt đặt/s, P95 giữ ghế trong 30 giây đầu của Phase 2 là 783, 271 và 253 ms trong phiên đối chiếu với Phase 1. Trong phiên so sánh hai bản Phase 2, cùng JAR này cho kết quả 2.599, 1.273 và 917 ms. Cả hai phiên đều có lượt vượt 500 ms.

**Hotspot** · Cả hai bản đều bán đủ 40 ghế, trả về hết ghế cho 120 yêu cầu còn lại và hoàn tất 20 lượt đặt trên các chuyến thường mỗi vòng. P95 đặt vé chuyến thường giảm 84,3% so với Phase 1. Riêng bước giữ ghế của Phase 2 khi có tranh chấp mất 291, 364 và 631 ms. Đây là số liệu ngay sau readiness, chỉ dùng để theo dõi khởi động. [ASR-02](../../docs-improvement/02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) chấm sau 30 giây tải Normal.

## Kiểm tra bổ sung trên Phase 2

Một phiên độc lập đo P95 giữ ghế trên 20 chuyến thường khi 160 người cùng tranh 40 ghế. Đo đến `HELD`, kể cả khi kịch bản tiếp tục xác nhận. Hai dòng ngay sau readiness chỉ thống kê số lượt trong 500 ms để tham khảo.

| Thời điểm | Kịch bản | P95 giữ ghế khi tranh chấp (ms) | Đạt / hợp lệ |
|---|---|---|---:|
| Ngay sau readiness | Chỉ giữ | 324, 273 | 2/2 |
| Ngay sau readiness | Có xác nhận | 411, 313, 429 | 3/3 |
| Sau 30 giây Normal | Chỉ giữ | 207, 224, 289 | 3/3 |
| Sau 30 giây Normal | Có xác nhận | 295, 207, 244 | 3/3 |

Một lượt chỉ giữ bị loại vì bộ phát mất 116 ms để phát 160 yêu cầu, vượt giới hạn 100 ms. Các lượt hợp lệ trong phiên bổ sung không thay thế vòng 631 ms của phép đo chính. Chưa nghiệm thu toàn bộ [ASR-03](../../docs-improvement/02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-độ-mới-dữ-liệu) vì còn vượt ngưỡng khi khởi động và chưa kiểm tra độ mới dữ liệu, đăng nhập, hủy vé trên cùng bản.

## Kiểm soát phép đo

- Mỗi phiên Kaggle có 4 CPU, chia 2 cho JVM và 2 cho bộ phát, PostgreSQL 16 cùng máy. Mỗi lượt dùng JVM 21 mới và DB riêng với 10.000 tài khoản, 50.000 chuyến. Thứ tự A/B, B/A, A/B. Không gộp P95 giữa các phiên.
- [Kịch bản gốc](../phase-comparison/README.md) và [kịch bản bổ sung](../extended-scenarios.md). Giữ lượt bị loại trong CSV. Cột `comparable` dùng cho so sánh theo cặp, `clean_run` dùng cho các lượt độc lập. Dòng `hot` chứa đối soát chung với `during`.
- SHA-256 Phase 1 là `3ad657a93968b385b0be8f65ae01fae86b77d492646aa9626a4d41fae1ec1804`. Phase 2 là `78d0e088553404eedb8a9a2d3aba82f0c3d039e2b14e1ffd9a72d09d81643350`.
- Hai CSV trên ghi nhận 36 lần đối soát giữa hai bản Phase 2 và 48 lần trong các phiên đối chiếu và bổ sung. Tất cả đều khớp, kể cả lượt bị loại. Không ghi nhận lỗi kỹ thuật hay HTTP 503 trong hai bộ kết quả này.

### Notebook Kaggle riêng tư

- Hai bản Phase 2 · [Peak](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-peak-78d0e088/1) · [Peak tăng tải ghi](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-peak-write-78d0e088/1) · [Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-hotspot-78d0e088/1) · [Lặp lại Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-repeat-78d0e088/1)
- Hai phase · [Peak và Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-stress-78d0e088/1) · [Peak tăng tải ghi](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-paired-78d0e088/1) · [Hotspot bổ sung cho Phase 2](https://www.kaggle.com/code/thanhhaiuet/busbooking-iso-bursts-78d0e088/1)
