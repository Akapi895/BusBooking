# Kết quả kiểm chứng Phase 2

Tài liệu tổng hợp kết quả kiểm chứng chức năng, bảo mật, hiệu năng trước/sau và mở rộng nhiều backend cho BusBooking Phase 2. Tóm tắt thay đổi so với upstream xem ở [what-changed.md](what-changed.md); trạng thái đạt/chưa đạt theo từng tiêu chuẩn xem ở [standards-compliance.md](standards-compliance.md).

Hệ thống hiện có 29 migration Flyway (`V1`–`V29`, đã có `FlywayUpgradeIntegrationTest` cho cả DB trống và nâng cấp từ `V16`). CI ([`ci.yml`](../../.github/workflows/ci.yml)) chạy trên PostgreSQL 16 và Redis 7 với 332 test JUnit mặc định (cộng 3 smoke test `*IT` chạy riêng), 19 test frontend (`frontend/app.test.cjs`), 35 unit test harness kiểm tải (`load-tests/tests/`), build Docker image và kiểm tra file Compose.

## Kiểm chứng chức năng, dữ liệu và bảo mật

Tổng hợp các ca kiểm tra trên Java 21, PostgreSQL 16, Redis 7 và Mailpit (các đợt 24–25/11/2026 và bộ test tích hợp hiện hành):

| Hạng mục | Kết quả |
|---|---|
| Booking và retry | Giữ khóa chuyến tới khi client timeout: request đầu commit khi nhả khóa; retry cùng `Idempotency-Key` trả lại đúng booking ID và chỉ trừ ghế một lần; payload khác cùng key trả `409`. |
| Ghế và rollback | Cạnh tranh ghế cuối, hủy vé lặp lại và đặt vé đồng thời với đổi xe hoặc hủy chuyến đều qua. Ghi booking lỗi sau khi trừ ghế thì transaction hoàn ghế; đối soát 0 sai lệch ghế và tổng tiền. |
| Lịch và vòng đời | Integration test kiểm tra chuyến trùng giờ (V18), chuyến nối tiếp, chặn đặt chuyến đã khởi hành, giữ tuyến/giờ khi đã bán vé và job chuyển `SCHEDULED → IN_PROGRESS → COMPLETED`. |
| Giữ chỗ và hoàn tiền | Giữ ghế tạm `HELD → CONFIRMED` (V26), quá hạn tự chuyển `EXPIRED` và trả ghế. Hủy chuyến chuyển vé `CONFIRMED` sang `REFUND_PENDING` kèm email thông báo, admin đánh dấu `REFUNDED` (V25). |
| Quá tải có kiểm soát | Ca giữ khóa một chuyến với 20 request: 8 request thành công sau khi nhả khóa, 12 request nhận `503` kèm `Retry-After`; DB ghi đúng 8 booking. |
| Phục hồi SMTP | Khi tắt Mailpit, đăng ký vẫn trả `201` và worker lên lịch retry; mở lại Mailpit thì email đến đủ và xác minh thành công. Mã OTP đã gửi trước đó vẫn dùng được khi lần gửi mới lỗi. |
| Rate limit Redis và proxy | Chạy 2 backend + 1 Redis sau Nginx (quota đăng nhập = 2): 2 request đầu qua 2 backend dùng chung quota, request thứ 3 nhận `429`; giả mạo `X-Forwarded-For` không vượt được quota. Khi dừng Redis, API auth trả `503` kèm `Retry-After`, API công khai vẫn trả `200`. |
| Smoke test | Đăng ký/xác minh/đăng nhập, CRUD danh mục/đặt/hủy vé và 3 workload Locust (`read`, `write`, `mixed` ở 1 VU) đều qua. Xem quy trình ở [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md). |
| Ranh giới tầng | Quét constant pool của JAR trên 47 class nghiệp vụ không phát hiện phụ thuộc trực tiếp vào các package hạ tầng thuộc phạm vi kiểm tra. |

Chạy lại bộ test Java bằng `mvn -B verify` với PostgreSQL kiểm thử (và `TEST_REDIS_PORT` cho test Redis).

## Benchmark hiệu năng trước và sau

So sánh `dev` cũ (`919bcef`) với Phase 2 (`e43c7c5`) trên cùng máy Windows 16 luồng (Java 21, heap tối đa 1 GiB) và PostgreSQL 16.15 trong Docker (2 CPU, 2 GiB RAM). Mỗi bản chạy trên DB mới gồm 50.000 chuyến tương lai, 100 tuyến và 500 tài khoản tải. Số liệu từng lượt nằm ở [`phase2-before-after.json`](../../load-tests/results/phase2-before-after.json).

Cách tối ưu chính: index tìm chuyến còn ghế và vòng đời (V20, V22), phân trang mặc định 20 bản ghi (`PageQuery`), trừ ghế và đọc giá trong một câu `UPDATE ... RETURNING`, giới hạn số booking xử lý đồng thời (`BookingAdmission`).

### Tìm chuyến có lọc và đặt vé rải đều

40 VU, nghỉ 30–70 ms, warm-up 8 s, đo 18 s, lặp 3 lượt mỗi bản. Giá trị là trung vị 3 lượt, khoảng trong ngoặc là thấp nhất–cao nhất.

| Kịch bản | Chỉ số | `dev` (`919bcef`) | Phase 2 (`e43c7c5`) |
|---|---|---:|---:|
| Tìm chuyến có bộ lọc | p95 (ms) | 250 (109–328) | ≤ 16 (16–47) |
| Tìm chuyến có bộ lọc | p99 (ms) | 328 (140–437) | 31 (16–78) |
| Tìm chuyến có bộ lọc | Phản hồi thành công/giây | 225,0 (187,0–450,5) | 695,1 (584,2–723,6) |
| Đặt vé rải đều | p95 (ms) | 234 (140–375) | 203 (93–250) |
| Đặt vé rải đều | p99 (ms) | 359 (203–531) | 282 (125–375) |
| Đặt vé rải đều | Booking thành công/giây | 223,4 (170,1–321,7) | 331,2 (225,2–416,6) |

Tìm chuyến có lọc giảm p95 ở cả 3 lượt Phase 2. Đặt vé rải đều có trung vị tốt hơn nhưng khoảng dao động giữa hai bản chồng nhau khi CPU chạm 100%. Cả hai bản có 0 lỗi và 0 booking commit bị mất phản hồi. Giới hạn tổng số booking đồng thời trên mỗi instance (`07e13ff`) được bổ sung sau lượt đo này.

### Danh sách không lọc

1 client tuần tự, 3 lượt làm nóng và 12 mẫu đo:

| Chỉ số | `dev` (`919bcef`) | Phase 2 (`e43c7c5`) |
|---|---:|---:|
| Chuyến trong mỗi phản hồi | 50.000 | 20 |
| Trung vị kích thước JSON | 23.216.895 byte | 9.180 byte |
| Trung vị thời gian nhận phản hồi | 1.812 ms | ≤ 16 ms |

### Tranh ghế cùng một chuyến

Mỗi lượt dùng một chuyến mới 40 ghế, chạy 3 đợt cho từng mức 20, 80, 160 client (mỗi client gửi 1 lần):

| Client | `dev` 201 / 409 / 503 | Phase 2 201 / 409 / 503 | p95 mọi mã HTTP (`dev` → Phase 2) |
|---:|---|---|---:|
| 20 | 20 / 0 / 0 | 9–10 / 0 / 10–11 | 297 → 62 ms |
| 80 | 40 / 40 / 0 | 17–21 / 0 / 59–63 | 907 → 157 ms |
| 160 | 40 / 120 / 0 | 25–28 / 0 / 132–135 | 1.531 → 297 ms |

Phase 2 trả `503` kèm `Retry-After` khi chạm ngưỡng đồng thời thay vì xếp hàng chờ khóa. Tính riêng cho phản hồi thành công ở 160 client (chỉ số công bằng hơn p95 mọi mã), p95 giảm từ 578 ms (437–1.094) xuống 359 ms (343–375). Mọi lượt đối soát đúng số booking, ghế còn lại và tổng tiền.

### Khi client thử lại sau 503

Chạy thêm 1 lượt mỗi mức trên Phase 2 (DB 100 chuyến): client dùng cùng `Idempotency-Key`, chờ `Retry-After` + 0–400 ms, thử lại tối đa 3 lần:

| Client | Booking lần đầu | Booking sau thử lại | Phản hồi cuối 409 / 503 | p95 từ lần đầu tới kết quả cuối |
|---:|---:|---:|---:|---:|
| 20 | 8 | 20 | 0 / 0 | 1,77 giây |
| 80 | 15 | 40 | 40 / 0 | 2,35 giây |
| 160 | 24 | 40 | 120 / 0 | 2,54 giây |

Thử lại lấp đủ 40/40 ghế khi có đủ nhu cầu và giữ đúng 1 booking trên mỗi client thành công.

### Quan sát index V22 (`EXPLAIN (ANALYZE, BUFFERS)`)

Chạy trên fixture riêng 50.000 chuyến và 100.000 booking (bật/tắt 3 index V22 trong cùng transaction kiểm thử, tách khỏi bộ JSON API `e43c7c5`):

| Truy vấn | Kế hoạch khi có V22 | Execution Time không có → có V22 |
|---|---|---:|
| Đếm ghế xác nhận theo chuyến | `Index Scan` qua `idx_bookings_trip_status` | 5,984 → 0,222 ms |
| Lọc chuyến tới mốc chuyển trạng thái | `BitmapOr` qua 2 partial index (`SCHEDULED`, `IN_PROGRESS`) | 3,700 → 0,016 ms |

### Giới hạn phép đo trước/sau

- Đồng hồ đo trên Windows có độ phân giải 15,6 ms (`GetTickCount64`), nên mức `16 ms` là ngưỡng thấp nhất đo được, không phải thời gian chính xác tuyệt đối.
- Tiến trình phát tải, backend và PostgreSQL chạy chung một máy (CPU chạm 100% ở nhiều lượt), nên số liệu dao động lớn giữa các lượt và chỉ áp dụng cho cấu hình local 1 instance.

## Kiểm thử nhiều backend

### Soak 30 phút tải hỗn hợp: 1 vs 3 backend

Chạy bằng [`run_soak.py`](../../load-tests/scripts/run_soak.py) sau Nginx + Redis với 300 VU, 4 tiến trình Locust (tìm chuyến trọng số 6, xem vé 1, giữ ghế 2 — 15% bỏ không xác nhận để tự hết hạn, 10% vé đã xác nhận bị hủy). Dữ liệu gốc và phân tích chi tiết theo từng giai đoạn xem tại [`load-tests/README.md`](../../load-tests/README.md#4-đo-tải-dài-30-phút-1-và-3-backend) và [`load-tests/results/soak/`](../../load-tests/results/soak/):

| Chỉ số | 1 backend | 3 backend |
|---|---:|---:|
| Tổng request (req/s trung bình) | 1.069.775 (594) | 1.076.843 (598) |
| Lỗi Locust / 5xx ngoài 503 | 0 / 0 | 0 / 0 |
| Giữ ghế: 201 / 409 hết ghế / 503 bận | 25.340 / 26.002 / 1.016 | 25.477 / 26.099 / 154 |
| p95 / p99 toàn lượt (Locust) | 69 / 240 ms | 32 / 260 ms |
| Hikari pending tối đa | 52 | 16 |
| Lock PostgreSQL đang chờ (lấy mẫu 5 s) | 0 | 0 |
| req/s mỗi instance | 589 | 194 / 194 / 194 |
| Đối soát ghế, tiền, hold quá hạn (`oracle`) | PASS (0 lệch) | PASS (0 lệch) |

Trong giai đoạn tải ghi cao (phút 3–15), 3 backend giữ p95 dưới 20 ms và giảm số lần trả `503` gấp 6,6 lần so với 1 backend; khoảng 3.700 giữ chỗ bị bỏ tự chuyển `EXPIRED` và hoàn ghế chính xác. Nửa sau lượt đo phần lớn chuyến seed đã hết ghế nên thiên về tải đọc + `409`; mỗi cấu hình chạy 1 lần trên cùng máy.

### Giới hạn khi tranh ghế trên một chuyến duy nhất (1 vs 2 backend)

Ngày 25/11/2026, chạy 1 lượt mỗi cấu hình với 160 client cùng đặt 1 ghế trên 1 chuyến 40 ghế (`run_hotspot_scaling.py`, luân phiên qua 2 cổng loopback):

| Backend | HTTP 201 | HTTP 503 | Ghế còn lại | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|
| 1 | 8 | 152 | 32 | 1.007,43 | 1.174,14 |
| 2 | 16 | 144 | 24 | 1.254,64 | 1.325,12 |

Cả hai lượt đối soát đúng ghế/booking, nhưng p95 tăng khi thêm backend vì `BookingAdmission` tính theo từng instance: thêm backend đưa thêm request vào chờ cùng một khóa dòng của chuyến đó trong PostgreSQL.
