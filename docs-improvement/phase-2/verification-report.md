# Báo cáo kiểm chứng Phase 2

Baseline: `dev` (`919bcef`) → Phase 2 (`e43c7c5`, hiện tại `V1`–`V20`) · Stack: Java 21, PostgreSQL 16, Redis 7, Nginx, Mailpit · Tiêu chí & raw data: [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md), [`phase2-before-after.json`](../../load-tests/results/phase2-before-after.json), [`soak/`](../../load-tests/results/soak/)

Tóm tắt thay đổi xem tại [what-changed.md](what-changed.md); ma trận đối chiếu tiêu chuẩn xem tại [standards-compliance.md](standards-compliance.md).

CI ([`ci.yml`](../../.github/workflows/ci.yml)) chạy trên PostgreSQL 16 và Redis 7 gồm: 20 Flyway migration (`FlywayUpgradeIntegrationTest` kiểm tra DB trống, nâng cấp từ `V16`, schema của 4 file gom bằng schema của 13 file cũ, và script nắn lịch sử cho DB đang ở `V29` cũ), 345 JUnit test (lần chạy cục bộ 09/12/2026, cộng 3 `*IT` smoke test chạy riêng), 24 frontend test (`frontend/app.test.cjs`), 35 load-harness unit test (`load-tests/tests/`), Docker build và Compose validation.

## 1. Kiểm chứng chức năng, dữ liệu và bảo mật

Tổng hợp kết quả đợt kiểm chứng 24–25/11/2026 và integration test hiện hành:

| Hạng mục | Kết quả |
|---|---|
| Idempotency & timeout retry | Giữ row lock chuyến tới khi client timeout: request đầu commit khi nhả lock; retry cùng `Idempotency-Key` trả đúng booking ID, chỉ trừ ghế 1 lần; khác payload trả `409`. |
| Concurrency & rollback | Cạnh tranh ghế cuối, hủy vé lặp lại và đặt vé đồng thời với đổi xe/hủy chuyến đều đạt. Lỗi ghi booking sau khi trừ ghế được rollback hoàn ghế; đối soát `0` lệch ghế và doanh thu. |
| Schedule overlap & trip lifecycle | Integration test xác nhận chặn trùng giờ trên cùng xe (`V17` GiST), cho phép chuyến nối tiếp, chặn đặt chuyến đã khởi hành, khóa tuyến/giờ khi đã có vé và chuyển trạng thái `SCHEDULED → IN_PROGRESS → COMPLETED`. |
| Seat hold & refund flow | Giữ chỗ `HELD → CONFIRMED` (`V17`), quá hạn tự chuyển `EXPIRED` hoàn ghế. Hủy chuyến chuyển vé `CONFIRMED` sang `REFUND_PENDING`, gửi email thông báo và admin đánh dấu `REFUNDED` (`V17`). |
| Load shedding (`BookingAdmission`) | Giữ lock 1 chuyến với 20 request đồng thời: 8 request thành công sau khi nhả lock, 12 request trả `503` + `Retry-After`; DB ghi đúng 8 booking. |
| SMTP outbox recovery | Tắt Mailpit khi đăng ký: API vẫn chấp nhận (đợt 24–25/11 trả `201`; bản hiện tại trả `202 Accepted`) và outbox worker retry; bật lại Mailpit thì email gửi đủ, xác minh thành công. OTP cũ vẫn hợp lệ khi lần gửi lại lỗi. |
| Shared Redis rate limit & proxy | 2 backend + 1 Redis sau Nginx (quota login = 2): 2 request đầu chia sẻ quota qua 2 backend, request thứ 3 trả `429`; giả mạo `X-Forwarded-For` không vượt quota. Dừng Redis thì auth API trả `503` + `Retry-After`, public API vẫn `200`. |
| End-to-end smoke test | Auth flow, CRUD catalogue/booking và 3 Locust workload (`read`, `write`, `mixed` ở 1 VU) đều đạt theo [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md). |
| Architecture boundary check | Quét bytecode constant pool của JAR trên 47 business class: `0` phụ thuộc trực tiếp vào các infrastructure package trong phạm vi kiểm tra. |

Chạy lại Java test suite cục bộ: `mvn -B verify` với PostgreSQL kiểm thử (thêm `TEST_REDIS_PORT` để chạy Redis test).

**Lần chạy gần nhất (09/12/2026, nhánh gom migration):** `mvn -B verify` trên PostgreSQL 16 và Redis cục bộ: **345 test trong 48 class, 0 lỗi, 0 bỏ qua**. Số này gồm `FlywayUpgradeIntegrationTest` (4 file V17–V20 tạo schema giống 13 file cũ; script nắn lịch sử) và 6 test cho các lỗi code ↔ schema M1–M4 ([`db/03`](db/03-code-schema-sync.md#34-lỗi-tìm-thấy-và-đã-sửa)); 6 test này được xác nhận đỏ trên code cũ trước khi sửa. Smoke API trên backend dựng bằng `compose.yaml` (Flyway áp V1–V20 vào DB trống): tìm chuyến, đăng nhập, giữ ghế, gửi lại cùng `Idempotency-Key` trả lại đúng booking, xác nhận, xem vé, hủy hold (`hold_expires_at` thành `NULL`); hủy vé của chuyến còn dưới 30 phút trả `400` đúng BR-12.

## 2. Benchmark trước và sau (`919bcef` → `e43c7c5`)

Testbed: máy Windows 16 luồng, Java 21 (`-Xmx1g`), PostgreSQL 16.15 Docker (`2 CPU`, `2 GiB RAM`). Mỗi bản chạy trên DB sạch gồm `50.000` chuyến tương lai, `100` tuyến, `500` tài khoản tải. Tối ưu chính: partial/lifecycle index (nay ở `V19`), pagination 20 bản ghi (`PageQuery`), `UPDATE ... RETURNING` khi giữ ghế và `BookingAdmission`.

### 2.1 Tìm chuyến có lọc và đặt vé rải đều (40 VU)

Cấu hình: `40 VU`, think time `30–70 ms`, warm-up `8 s`, đo `18 s`, lặp `3` lượt/bản. Giá trị là trung vị 3 lượt (`min–max`).

| Workload | Metric | `dev` (`919bcef`) | Phase 2 (`e43c7c5`) |
|---|---|---:|---:|
| Tìm chuyến có bộ lọc | p95 (ms) | 250 (109–328) | ≤ 16 (16–47) |
| Tìm chuyến có bộ lọc | p99 (ms) | 328 (140–437) | 31 (16–78) |
| Tìm chuyến có bộ lọc | Throughput (2xx/s) | 225,0 (187,0–450,5) | 695,1 (584,2–723,6) |
| Đặt vé rải đều | p95 (ms) | 234 (140–375) | 203 (93–250) |
| Đặt vé rải đều | p99 (ms) | 359 (203–531) | 282 (125–375) |
| Đặt vé rải đều | Throughput (booking/s) | 223,4 (170,1–321,7) | 331,2 (225,2–416,6) |

Tìm chuyến có lọc giảm p95 ở cả 3 lượt. Đặt vé rải đều có trung vị tốt hơn nhưng khoảng dao động chồng nhau khi CPU chạm 100%. Cả hai bản ghi nhận `0` lỗi và `0` booking commit bị mất phản hồi. Hạn mức tổng số booking đồng thời theo instance (`07e13ff`) được bổ sung sau lượt đo này.

### 2.2 Danh sách chuyến không lọc

`1` client tuần tự, `3` lượt warm-up, `12` mẫu đo:

| Metric | `dev` (`919bcef`) | Phase 2 (`e43c7c5`) |
|---|---:|---:|
| Trips / response | 50.000 | 20 |
| Median JSON payload | 23.216.895 byte | 9.180 byte |
| Median latency | 1.812 ms | ≤ 16 ms |

### 2.3 Hotspot contention trên 1 chuyến (20 / 80 / 160 client)

Mỗi lượt dùng 1 chuyến mới `40` ghế, chạy `3` lượt/mức (mỗi client gửi 1 request):

| Client | `dev` (`201` / `409` / `503`) | Phase 2 (`201` / `409` / `503`) | p95 mọi mã HTTP (`dev` → Phase 2) |
|---:|---|---|---:|
| 20 | 20 / 0 / 0 | 9–10 / 0 / 10–11 | 297 → 62 ms |
| 80 | 40 / 40 / 0 | 17–21 / 0 / 59–63 | 907 → 157 ms |
| 160 | 40 / 120 / 0 | 25–28 / 0 / 132–135 | 1.531 → 297 ms |

Phase 2 trả `503` + `Retry-After` khi quá ngưỡng đồng thời thay vì xếp hàng chờ lock. Tính riêng response `201` ở mức 160 client, p95 giảm từ `578 ms` (`437–1.094`) xuống `359 ms` (`343–375`). Mọi lượt đối soát đúng booking, ghế còn lại và tổng tiền.

### 2.4 Client retry sau `503`

`1` lượt/mức trên Phase 2 (DB `100` chuyến): client giữ `Idempotency-Key`, chờ `Retry-After` + `0–400 ms`, retry tối đa `3` lần:

| Client | Booking lần đầu | Booking sau retry | Final `409` / `503` | End-to-end p95 |
|---:|---:|---:|---:|---:|
| 20 | 8 | 20 | 0 / 0 | 1,77 s |
| 80 | 15 | 40 | 40 / 0 | 2,35 s |
| 160 | 24 | 40 | 120 / 0 | 2,54 s |

Retry lấp đủ `40/40` ghế khi đủ nhu cầu và đảm bảo đúng `1` booking mỗi client thành công.

## 3. Query plan của index `V19` (`EXPLAIN (ANALYZE, BUFFERS)`)

Đo lại ngày 09/12/2026 trên DB scratch V1–V20 gồm `49.640` chuyến và khoảng `202.000` booking: mỗi truy vấn chạy với 13 index `V19` rồi `DROP INDEX` chúng trong cùng transaction (tức bộ index upstream) và `ROLLBACK`; 4 lượt, lấy trung vị. Chi tiết kế hoạch thực thi, chi phí ghi và các truy vấn quản trị ở [`db/05-index-performance.md`](db/05-index-performance.md).

| Truy vấn | Plan khi có `V19` | Không có → có `V19` |
|---|---|---:|
| Tìm chuyến theo tuyến và ngày | `Bitmap Index Scan` trên `idx_trips_bookable_route_departure` | 6,4 → 0,35 ms |
| Danh sách chuyến, trang đầu | `Index Scan` trên `idx_trips_bookable_departure`, dừng sau 20 dòng | 80 → 0,57 ms |
| Vé của tôi, trang đầu | `Index Scan` trên `idx_bookings_user_booked_at` | 19 → 0,08 ms |
| Đếm ghế đã bán theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 27 → 0,16 ms |
| Job vòng đời chuyến | `BitmapOr` trên 2 partial index (`SCHEDULED`, `IN_PROGRESS`) | 9,1 → 0,6 ms |
| Worker email hủy chuyến | `Index Scan` trên `idx_bookings_notice_due` | 33 → 0,98 ms |
| Job hết hạn giữ ghế, 2.240 hold cùng hết hạn | Tìm nhanh hơn (34 → 3 ms) nhưng ghi thêm index | 164 → 364 ms |

Lượt đo trước (fixture `50.000` chuyến, `100.000` booking, chỉ bật/tắt 3 index vòng đời) cho kết quả cùng chiều: đếm ghế `5,984 → 0,222 ms`, lọc chuyến tới mốc chuyển trạng thái `3,700 → 0,016 ms`.

## 4. Load test nhiều backend

### 4.1 Soak 30 phút tải hỗn hợp (1 vs 3 backend)

Chạy bằng [`run_soak.py`](../../load-tests/scripts/run_soak.py) sau Nginx + Redis với `300 VU`, `4` Locust worker (search weight `6`, view bookings `1`, hold seats `2` — 15% bỏ không confirm để tự expire, 10% confirmed bị cancel). Phân tích theo giai đoạn xem ở [`load-tests/README.md`](../../load-tests/README.md#4-đo-tải-dài-30-phút-1-và-3-backend).

| Metric | 1 backend | 3 backend |
|---|---:|---:|
| Tổng request (mean req/s) | 1.069.775 (594) | 1.076.843 (598) |
| Locust failure / 5xx ngoài `503` | 0 / 0 | 0 / 0 |
| Hold: `201` / `409` hết ghế / `503` bận | 25.340 / 26.002 / 1.016 | 25.477 / 26.099 / 154 |
| Overall p95 / p99 (Locust) | 69 / 240 ms | 32 / 260 ms |
| Max Hikari pending threads | 52 | 16 |
| PostgreSQL waiting locks (mẫu 5 s) | 0 | 0 |
| req/s mỗi instance | 589 | 194 / 194 / 194 |
| Oracle check (ghế, tiền, expired holds) | PASS (0 lệch) | PASS (0 lệch) |

Trong giai đoạn tải ghi cao (phút 3–15), 3 backend giữ p95 dưới `20 ms` và giảm `503` gấp `6,6×`; khoảng `3.700` hold bỏ dở tự chuyển `EXPIRED` và hoàn ghế chính xác. Nửa sau lượt đo phần lớn chuyến seed đã hết ghế nên thiên về tải đọc + `409`.

### 4.2 Hotspot scaling trên 1 chuyến (1 vs 2 backend)

Ngày 25/11/2026, `1` lượt/cấu hình, `160` client cùng đặt `1` ghế trên `1` chuyến `40` ghế ([`run_hotspot_scaling.py`](../../load-tests/scripts/run_hotspot_scaling.py), luân phiên qua 2 cổng loopback):

| Backend | HTTP `201` | HTTP `503` | Ghế còn lại | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|
| 1 | 8 | 152 | 32 | 1.007,43 | 1.174,14 |
| 2 | 16 | 144 | 24 | 1.254,64 | 1.325,12 |

Cả hai lượt đối soát đúng ghế/booking, nhưng p95 tăng khi thêm backend do `BookingAdmission` giới hạn theo từng instance nên đưa nhiều request hơn vào cùng row lock của chuyến trong PostgreSQL.

### 4.3 Smoke tải sau đợt hardening (1 backend)

Ngày 09/12/2026, sau khi thêm refresh token và TOTP (`V18`). Một backend từ `compose.yaml` trên DB seed mới; generator, backend và PostgreSQL chung một máy Windows (Docker Desktop).

| p95 | 40 user, 3 phút | 100 user, 5 phút | SLO |
|---|---:|---:|---:|
| Đọc (`GET /api/trips?filter`, `GET /api/users/me/bookings`) | 99 / 94 ms | 470 / 460 ms | ≤ 300 ms |
| Ghi (giữ ghế, xác nhận, hủy) | 420–450 ms | 690–700 ms | ≤ 500 ms |
| Lỗi ngoài dự kiến | 0 / 15.844 | 0 / 51.520 | ≤ 0,1% |
| Đối soát ghế, tiền, hold quá hạn | PASS | PASS | PASS |

40 user đạt SLO; 100 user không đạt. Nguyên nhân: mỗi commit trên volume Docker Desktop mất khoảng 140 ms vì `fsync` (0,3 ms khi tắt `synchronous_commit`), làm pool 10 connection bị giữ lâu và request đọc phải chờ. Truy vấn SQL vẫn dưới 1 ms và CPU máy chỉ 10–20%. Chi tiết ở [`db/04` mục 4.3](db/04-requirements-traceability.md#43-lượt-tải-ngắn-so-với-slo).

## 5. Giới hạn phép đo

- **Timer granularity trên Windows:** `GetTickCount64` có bước `15,6 ms`, nên `≤ 16 ms` là ngưỡng đo tối thiểu chứ không phải latency chính xác tuyệt đối.
- **Single-host contention:** load generator, backend và PostgreSQL chạy chung máy (CPU chạm 100% ở nhiều lượt), số liệu có dao động và mỗi cấu hình soak/hotspot chạy 1 lần.
- **Sau refresh token và TOTP (`V18`) mới có smoke tải (mục 4.3):** benchmark mục 2 và soak mục 4.1–4.2 chạy trước đợt này. Smoke 4.3 chạy trên volume Docker Desktop có `fsync` chậm, nên chưa kết luận được SLO ở 100 user; vẫn cần chạy bộ nghiệm thu đầy đủ trên PostgreSQL có đĩa thật (xem [standards-compliance.md](standards-compliance.md#7-remaining-verification)).
