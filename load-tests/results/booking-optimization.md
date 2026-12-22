# Tối ưu luồng đặt vé trong Phase 2

Phép đo trên Kaggle ngày 18/12/2026 so sánh hai bản **cùng dùng quy trình giữ ghế rồi xác nhận**. Xem riêng [kết quả Phase 1 và Phase 2](kaggle-102b973.md) khi đối chiếu với kiến trúc ban đầu.

| Bản | Phạm vi | SHA-256 của JAR |
|---|---|---|
| A | Phase 2 tại `102b973` | `92f22310bca429db9640a4ff23bd47f7a27336a35df43ad9092ce0bc90e3a991` |
| B | Phase 2 sau tối ưu tại workspace | `b13d4d6595280dc8065dee735f7352eda0d961f2946025f93cc4150395ab4dde` |

**9/9 cặp hợp lệ** trong phép so sánh trực tiếp. Cả 24 lần đối soát DB khớp 18.480 vé của hai bản, gồm cả các lượt đối chứng. B cải thiện rõ nhất khi vừa khởi động và khi nhiều người tranh ghế. Ở Peak ổn định, P95 toàn luồng tăng 1,19 ms.

## Phương pháp

- [CSV từng lượt](booking-optimization.csv) ghi cả các thử nghiệm trung gian. Lọc `experiment=final` và `comparable=True` cho bảng chính. Lấy trung vị của P95 từng lượt theo từng bản trên cùng tập cặp hợp lệ. Thứ tự chạy A → B, B → A, A → B.
- Mỗi kịch bản dùng một phiên Kaggle, hai CPU cho JVM và hai CPU cho bộ phát tải. PostgreSQL 16 chạy cùng máy. Mỗi lượt dùng JVM mới, bản sao DB riêng, 10.000 tài khoản, 50.000 chuyến và 40 ghế/chuyến.
- [Bộ phát tải](../phase-comparison/run.py) dùng cùng lịch và hợp đồng Phase 2 cho hai JAR. Kiểm tra kết quả API trước khi đo, đối soát từng vé, chủ sở hữu, khóa idempotency và tồn ghế sau mỗi lượt. Loại cả cặp khi lịch phát lệch, bộ phát không theo kịp, có lỗi ngoài dự kiến hoặc đối soát sai.
- Đo giữ ghế từ thời điểm dự kiến phát đến khi nhận `HELD`. Đo xác nhận từ `HELD` đến `CONFIRMED`. Đo toàn luồng trực tiếp từ lịch phát đến `CONFIRMED`. Không cộng hai P95.

## Write

10 lượt đặt vé mỗi giây, 30 giây làm nóng và 120 giây đo. B nhanh hơn A ở cả 3 cặp trên từng chỉ số dưới đây.

| P95 trong 120 giây đo (ms) | A | B | Thay đổi |
|---|---:|---:|---:|
| Giữ ghế | 12,60 | 12,30 | −2,4% |
| Xác nhận | 10,94 | 10,07 | −8,0% |
| Toàn luồng | 23,03 | 21,96 | −4,6% |

## Peak

500 lượt đọc và 10 lượt đặt vé mỗi giây. Đo riêng 30 giây đầu sau khi `/readyz` báo sẵn sàng và 120 giây tiếp theo. Cả 3 cặp hợp lệ.

| Cửa sổ | P95 (ms) | A | B | Thay đổi |
|---|---|---:|---:|---:|
| 30 giây đầu | Giữ ghế | 1.305,88 | 362,47 | −72,2% |
| 30 giây đầu | Xác nhận | 1.252,50 | 350,29 | −72,0% |
| 30 giây đầu | Toàn luồng | 2.565,55 | 719,44 | −72,0% |
| 30 giây đầu | Tìm theo cặp điểm và ngày | 1.764,47 | 825,21 | −53,2% |
| 120 giây tiếp theo | Giữ ghế | 15,01 | 15,93 | +6,1% |
| 120 giây tiếp theo | Xác nhận | 11,42 | 11,32 | −0,9% |
| 120 giây tiếp theo | Toàn luồng | 25,49 | 26,68 | +4,7% |
| 120 giây tiếp theo | Tìm theo cặp điểm và ngày | 3,71 | 3,78 | +1,9% |

- B sẵn sàng sau 22,69 giây so với 21,45 giây của A. Mỗi phiên bản hoàn thành 183.600 thao tác ở cửa sổ ổn định. Không ghi nhận HTTP 503 ở cả hai cửa sổ của A và B, nên chưa chứng minh đã loại bỏ lỗi này.
- B cải thiện giữ ghế lúc khởi động ở 3/3 cặp, nhưng P95 vẫn là 802, 275 và 362 ms. Tìm theo cặp điểm vẫn vượt 300 ms trong 30 giây đầu ở cả 3 lượt. Trong 120 giây tiếp theo, toàn luồng B chậm hơn ở 2/3 cặp. Chênh lệch 1,19 ms chưa đủ để kết luận xu hướng dài hạn.
- Ở phiên đo riêng bước làm nóng, P95 giữ ghế 30 giây đầu giảm từ 747 xuống 42 ms. Cùng bản B có độ trễ khác nhau giữa hai phiên. Kết quả chưa đủ để nghiệm thu toàn bộ [ASR-03](../../docs-improvement/02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng).

## Hotspot

Mỗi lượt đo riêng 20 chuyến thường rồi lặp lại cùng lịch trong lúc 160 yêu cầu tranh 40 ghế trên một chuyến. Mỗi cửa sổ dùng một JVM mới. Cả 3 cặp hợp lệ.

| Chỉ số (ms) | A | B | Thay đổi |
|---|---:|---:|---:|
| P95 giữ ghế chuyến thường khi chạy riêng | 45,55 | 40,98 | −10,0% |
| P95 giữ ghế chuyến thường khi tranh ghế | 574,20 | 424,28 | −26,1% |
| P95 xác nhận chuyến thường khi tranh ghế | 165,85 | 125,48 | −24,3% |
| P95 toàn luồng chuyến thường khi tranh ghế | 663,45 | 549,96 | −17,1% |
| P95 toàn luồng thành công trên chuyến nóng | 1.508,56 | 1.180,12 | −21,8% |
| P99 mọi kết quả trên chuyến nóng, gồm thử lại | 1.812,88 | 1.493,29 | −17,6% |
| Thời gian giữ đủ 40 ghế | 1.427,01 | 1.153,83 | −19,1% |

- Mỗi lượt của cả hai bản có 40 phản hồi `201` và 120 phản hồi `409` hết ghế ngay lần đầu. Không có `503` hoặc thử lại. Cả 40 ghế được xác nhận. Tất cả yêu cầu chuyến thường đều thành công.
- Ở B, P95 giữ ghế chuyến thường khi tranh ghế lần lượt là 424, 486 và 354 ms. So với chạy riêng, mức tăng theo cặp là 1.107%, 947% và 764%. Các chuyến vẫn ảnh hưởng đáng kể đến nhau.
- Trong phiên độc lập chỉ thay bước làm nóng, cùng JAR B ghi nhận 510, 585 và 723 ms. Tổng cộng B đạt ngưỡng 500 ms ở 3/6 lượt. **Kết quả ngay sau readiness chỉ dùng để chẩn đoán. Cần đo [ASR-02](../../docs-improvement/02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) sau 30 giây tải Normal**.

## Thay đổi và giới hạn

- [Xác nhận và hủy vé](../../docs-improvement/03-system-architecture.md#343-kiểm-soát-đồng-thời-concurrency-control) kiểm tra quyền và khóa chuyến trước vé trong một câu SQL. Trên local, 60 lần xác nhận giảm từ 180 xuống 60 câu SQL ở bước đọc và khóa. Xác nhận các vé khác nhau có thể chia sẻ khóa chuyến. Hủy vé vẫn khóa để hoàn ghế.
- [Làm nóng](../../docs-improvement/07-deployment-and-operations.md#kiểm-tra-trạng-thái-và-khả-năng-phục-vụ) chuẩn bị đọc theo tuyến, ngày và chi tiết trước khi API sẵn sàng. Bước xử lý đặt vé chuẩn bị thêm bộ chuyển đổi của Spring MVC và bộ đọc JSON. Không tạo vé hoặc đăng nhập thử.
- `2e1a662d` là phương án trung gian vẫn khóa độc quyền chuyến khi xác nhận. Đã loại do một lượt chẩn đoán local gặp 3 lỗi HTTP 500 và sai đối soát. `f3789eda` và `repeat` so sánh A với bản dùng khóa chia sẻ khi xác nhận. `b13d4d65` so sánh bản khóa chia sẻ với B để đo riêng bước làm nóng phía đọc.
- Chỉ so sánh trực tiếp trong từng phiên. Dữ liệu local dùng để chẩn đoán, tách khỏi số liệu Kaggle. Kết quả giới hạn ở một JVM và ba kịch bản, chưa đo lại toàn bộ hành trình USER, độ mới dữ liệu hay tải kéo dài.
