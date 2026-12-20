# Hiệu năng Phase 2 sau tối ưu so với Phase 1

Đo trên Kaggle ngày 18/12/2026. **Phase 2 có lợi thế rõ khi tìm chuyến, ở tải High và khi nhiều người tranh ghế.** Ở Write và Normal, toàn bộ thao tác đặt vé chậm hơn khoảng 2–3 ms. Khi vừa khởi động, Phase 2 chưa giữ được P95 dưới ngưỡng ở mọi lượt.

| Phiên bản | Nguồn | SHA-256 của JAR |
|---|---|---|
| Phase 1 | `upstream-loadtest` tại `36f6cdb` | `3ad657a93968b385b0be8f65ae01fae86b77d492646aa9626a4d41fae1ec1804` |
| Phase 2 | Bản local [sau tối ưu đặt vé](booking-optimization.md) trên nền `102b973` | `b13d4d6595280dc8065dee735f7352eda0d961f2946025f93cc4150395ab4dde` |

## Bảy kịch bản so sánh

Trung vị P95 từng lượt, đơn vị ms. Mỗi ô ghi Phase 1 → Phase 2. Tìm chuyến theo ngày và cặp điểm. Đặt vé tính từ lịch phát tới `CONFIRMED`. Phase 1 đặt trực tiếp, Phase 2 giữ ghế rồi xác nhận.

| Kịch bản | Cặp hợp lệ | Tìm chuyến | Chi tiết chuyến | Đặt vé | Thay đổi đặt vé |
|---|---:|---:|---:|---:|---:|
| Read | 3/3 | 12,12 → 5,03 | 4,31 → 4,90 | — | — |
| Write | 3/3 | — | — | 17,19 → 20,24 | +17,7% |
| Normal | 3/3 | 13,38 → 5,09 | 4,30 → 4,85 | 24,14 → 26,06 | +8,0% |
| High | 3/3 | 15,47 → 3,92 | 5,14 → 3,57 | 26,52 → 21,52 | −18,8% |
| Peak | 0/3 | — | — | — | — |
| Hotspot · chuyến thường khi tranh ghế | 3/3 | — | — | 3.145,54 → 520,42 | −83,5% |
| Soak · 60 phút mỗi bản | 1/1 | 11,74 → 5,03 | 4,60 → 3,67 | 13,82 → 19,70 | +42,6% |

**16/19 cặp hợp lệ**. Cả 3 cặp bị loại đều ở Peak. Trong Soak, mỗi bản hoàn tất 216.000 thao tác ở 50 lượt đọc và 10 lượt đặt vé mỗi giây, không ghi nhận lỗi. P95 đặt vé tăng 5,88 ms ở Phase 2. Soak chỉ có một cặp nên chưa đánh giá được độ biến thiên giữa các lần chạy.

## Peak và Peak tăng tải ghi

Phase 1 chạm giới hạn 2.000 tác vụ đang chờ của bộ phát tải và dừng sớm cả 3 lượt ở mỗi mức. Các cặp này không có cùng lượng công việc thực tế nên không tính tỷ lệ cải thiện P95.

| Tải mỗi giây | Mục tiêu 3 × 120 giây | Phase 1 đã phát | Phase 2 hoàn tất trong cửa sổ | Phase 2 sau khi nhận đủ phản hồi |
|---|---:|---:|---:|---:|
| 500 đọc + 10 đặt | 183.600 | 14.717 | 183.599 | 183.600 |
| 500 đọc + 25 đặt | 189.000 | 13.521 | 188.997 | 189.000 |

| Phase 2 · P95 (ms) | Tìm chuyến | Giữ ghế | Xác nhận | Cả luồng đặt vé |
|---|---:|---:|---:|---:|
| Peak · 120 giây đo | 3,86 | 15,29 | 11,02 | 25,46 |
| Peak tăng tải ghi · 120 giây đo | 5,42 | 15,77 | 11,86 | 27,60 |

Trong **30 giây đầu** sau readiness, trung vị P95 giữ ghế là 585 ms ở Peak và 1.967 ms khi tăng tải ghi. Tìm chuyến tương ứng là 1.050 và 2.427 ms. Không gặp HTTP 503 ở cả hai cửa sổ của Phase 2. Các lượt này hoàn tất đủ tải nhưng chưa đạt mục tiêu độ trễ lúc khởi động.

## Mixed Read-Write

Cả 3 cặp hợp lệ ở mức 200 lượt đọc và 10 lượt đặt mỗi giây, cộng hai lần đọc kiểm chứng sau mỗi lượt đặt thành công.

| P95 (ms) | Phase 1 | Phase 2 | Thay đổi |
|---|---:|---:|---:|
| Tìm chuyến | 16,83 | 4,43 | −73,7% |
| Chi tiết chuyến | 6,57 | 4,16 | −36,7% |
| Đặt vé | 28,38 | 22,61 | −20,3% |

Mỗi bản có 3.600 lần đặt và 7.200 lượt đọc kiểm chứng trong các cửa sổ đo. Không phát hiện số ghế cũ sau xác nhận. P95 từ xác nhận đến khi nhận được kết quả tìm kiếm đã cập nhật giảm từ 18,70 xuống 4,17 ms, gồm thời gian gọi API.

## Hành trình USER

Chỉ đo trên Phase 2 vì Phase 1 không có bước giữ ghế riêng. Hoàn tất 90/90 hành trình, kiểm tra lịch sử sau từng lần ghi và hoàn đủ ghế khi hủy. Bảng ghi P95 cao nhất trong 3 lượt ở mỗi mức. Với 10 hành trình mỗi lượt, P95 là mẫu lớn nhất.

| Nền tải | Hoàn tất | Đăng nhập (ms) | Giữ ghế (ms) | Xác nhận (ms) | Hủy (ms) | Cả hành trình (ms) |
|---|---:|---:|---:|---:|---:|---:|
| Normal | 30/30 | 147,60 | 19,34 | 14,91 | 22,26 | 274,99 |
| High | 30/30 | 207,37 | 11,85 | 15,97 | 24,71 | 340,62 |
| Peak | 30/30 | 211,95 | 12,01 | 15,12 | 19,15 | 351,13 |

## Hotspot và ASR-02

- **Chuyến nóng** — Trong 3 cặp chính, cả hai bản xác nhận đủ 40 vé và từ chối 120 yêu cầu do hết ghế mỗi lượt. P95 đặt vé thành công trên chuyến nóng giảm từ 2.552,55 xuống 1.139,39 ms. P99 mọi kết quả giảm từ 3.472,99 xuống 1.487,57 ms.
- **Chuyến thường** — Với 20 chuyến khác, P95 giữ ghế của Phase 2 khi tranh ghế lần lượt là 320, 470 và 369 ms. So với chạy riêng, mức tăng theo từng cặp là 806%, 854% và 866%. Trong phiên đối chứng, P95 là 524, 395 và 407 ms. Tổng cộng 5/6 lượt đo đạt mục tiêu giữ ghế.
- **Phạm vi** — [ASR-02](../../docs-improvement/02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) đặt ngưỡng 500 ms cho bước giữ ghế chuyến thường tới `HELD`, cả khi chạy riêng và khi chạy cùng chuyến nóng. P95 toàn luồng 520,42 ms trong bảng so sánh còn bao gồm xác nhận.

| Biến thể Phase 2 | Hợp lệ / đã chạy | Đạt 500 ms / hợp lệ |
|---|---:|---:|
| Ngay sau readiness · chỉ giữ | 6/9 | 6/6 |
| Ngay sau readiness · có xác nhận | 9/9 | 6/9 |
| Sau 30 giây Normal · chỉ giữ | 8/9 | 8/8 |
| Sau 30 giây Normal · có xác nhận | 7/9 | 7/7 |

Ba phiên bổ sung dùng cùng điều kiện. Giữ cả 6 lượt bị loại trong CSV vì bộ phát mất hơn 100 ms để phát 160 yêu cầu. **Sau làm nóng đạt 15/15 lượt hợp lệ**. Khi vừa khởi động và có xác nhận, độ trễ giữ ghế vẫn dao động. Chưa chốt ASR-02 ổn định hay nghiệm thu toàn bộ ASR-03.

## Cách kiểm tra kết quả

- [Bộ kiểm thử so sánh](../phase-comparison/README.md) và [kịch bản bổ sung](../extended-scenarios.md) dùng cùng cặp JAR, 10.000 tài khoản, 50.000 chuyến, 40 ghế/chuyến. Mỗi lượt có JVM mới và bản sao PostgreSQL 16 riêng. Cả hai bản khớp dữ liệu mẫu và kết quả kiểm tra API trước khi đo.
- Mỗi phiên Kaggle có 4 CPU. JVM và bộ phát tải mỗi bên dùng 2 CPU, PostgreSQL cùng máy. Chạy luân phiên A → B, B → A, A → B trong một phiên cho mỗi nhóm. Soak chỉ chạy một cặp. Không suy rộng sang Render hoặc hệ thống nhiều JVM.
- [CSV từng lượt](kaggle-b13d4d65.csv) lưu cả lượt dừng sớm và lượt bị loại. Bảng so sánh lọc `comparable=True`, bỏ `cross` và chọn `measure` hoặc `during`. Mỗi dòng `hot` chứa kết quả đối soát chung với nhóm `during`. Bảng biến thể dùng `bursts`, `cross`, `replica`, lọc `group=hot` và `clean_run=True` trước khi đếm `regular_hold_target`.
- Đối soát 149/149 lần khớp 132.175 bản ghi đặt vé trên các bản sao DB, gồm cả lượt làm nóng, lượt bị loại và đối chứng. Mọi phiên đều dọn xong DB tạm.
- [Đợt đo trước tối ưu](kaggle-102b973.md) sử dụng JAR Phase 2 khác. Chỉ so sánh trực tiếp hai bản trong từng cặp cùng phiên.

### Notebook Kaggle riêng tư

- [Read, Write, Normal](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-fixed-b13d4d65/1) · [High, Peak, Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-stress-b13d4d65/1) · [Soak](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-soak-b13d4d65/1)
- [Peak tăng tải ghi và Mixed Read-Write](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-paired-b13d4d65/1) · [Hành trình USER](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-journeys-b13d4d65/1)
- [Hotspot bổ sung](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-bursts-b13d4d65/1) · [Đối chứng](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-cross-b13d4d65/1) · [Lặp lại](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-replica-b13d4d65/1)
