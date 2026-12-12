# Báo cáo kiểm chứng Phase 2

Baseline: `dev` (`919bcef`) → Phase 2 (`e43c7c5`) → modular monolith (hiện tại `V1`–`V34`) · Stack: Java 21, PostgreSQL 16, Redis 7, Nginx, Mailpit · Tiêu chí & raw data: [`ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md), [`phase2-before-after.json`](../../load-tests/results/phase2-before-after.json), [`soak/`](../../load-tests/results/soak/)

Tóm tắt thay đổi xem tại [what-changed.md](what-changed.md); ma trận đối chiếu tiêu chuẩn xem tại [standards-compliance.md](standards-compliance.md).

CI ([`ci.yml`](../../.github/workflows/ci.yml)) chạy trên PostgreSQL 16 và Redis 7 gồm:

- 34 Flyway migration; `FlywayUpgradeIntegrationTest` kiểm tra cả DB trống và nâng cấp từ `V16`;
- 393 JUnit test mặc định, gồm test kiến trúc module (cộng 2 `*SmokeIT` chạy riêng);
- 33 frontend test (`frontend/app.test.cjs`);
- 35 load-harness unit test (`load-tests/tests/`);
- Docker build và Compose validation.

Các mục 1–5 ghi kết quả đợt Phase 2 trước khi tách module. Mục 6 ghi kết quả sau khi tái cấu trúc thành modular monolith.

## 1. Kiểm chứng chức năng, dữ liệu và bảo mật

Tổng hợp kết quả đợt kiểm chứng 24–25/11/2026 và integration test hiện hành:

| Hạng mục | Kết quả |
|---|---|
| Idempotency & timeout retry | Giữ row lock chuyến tới khi client timeout: request đầu commit khi nhả lock; retry cùng `Idempotency-Key` trả đúng booking ID, chỉ trừ ghế 1 lần; khác payload trả `409`. |
| Concurrency & rollback | Cạnh tranh ghế cuối, hủy vé lặp lại và đặt vé đồng thời với đổi xe/hủy chuyến đều đạt. Lỗi ghi booking sau khi trừ ghế được rollback hoàn ghế; đối soát `0` lệch ghế và doanh thu. |
| Schedule overlap & trip lifecycle | Integration test xác nhận chặn trùng giờ trên cùng xe (`V18` GiST), cho phép chuyến nối tiếp, chặn đặt chuyến đã khởi hành, khóa tuyến/giờ khi đã có vé và chuyển trạng thái `SCHEDULED → IN_PROGRESS → COMPLETED`. |
| Seat hold & refund flow | Giữ chỗ `HELD → CONFIRMED` (`V26`), quá hạn tự chuyển `EXPIRED` hoàn ghế. Hủy chuyến chuyển vé `CONFIRMED` sang `REFUND_PENDING`, gửi email thông báo và admin đánh dấu `REFUNDED` (`V25`). |
| Load shedding (`BookingAdmission`) | Giữ lock 1 chuyến với 20 request đồng thời: 8 request thành công sau khi nhả lock, 12 request trả `503` + `Retry-After`; DB ghi đúng 8 booking. |
| SMTP outbox recovery | Tắt Mailpit khi đăng ký: API vẫn chấp nhận (đợt 24–25/11 trả `201`; bản hiện tại trả `202 Accepted`) và worker retry; bật lại Mailpit thì email gửi đủ, xác minh thành công. (Đợt này đo trên `verification_outbox`; từ V33 hàng đợi là `notification_jobs`, mã mới có hiệu lực ngay khi phát hành.) |
| Shared Redis rate limit & proxy | 2 backend + 1 Redis sau Nginx (quota login = 2): 2 request đầu chia sẻ quota qua 2 backend, request thứ 3 trả `429`; giả mạo `X-Forwarded-For` không vượt quota. Dừng Redis thì auth API trả `503` + `Retry-After`, public API vẫn `200`. |
| End-to-end smoke test | Auth flow, CRUD catalogue/booking và 3 Locust workload (`read`, `write`, `mixed` ở 1 VU) đều đạt theo [`load-tests/ACCEPTANCE.md`](../../load-tests/ACCEPTANCE.md). |
| Architecture boundary check | Quét bytecode constant pool của JAR trên 47 business class: `0` phụ thuộc trực tiếp vào các infrastructure package trong phạm vi kiểm tra. |

Chạy lại Java test suite cục bộ: `mvn -B verify` với PostgreSQL kiểm thử (thêm `TEST_REDIS_PORT` để chạy Redis test).

## 2. Benchmark trước và sau (`919bcef` → `e43c7c5`)

Testbed: máy Windows 16 luồng, Java 21 (`-Xmx1g`), PostgreSQL 16.15 Docker (`2 CPU`, `2 GiB RAM`). Mỗi bản chạy trên DB sạch gồm `50.000` chuyến tương lai, `100` tuyến, `500` tài khoản tải. Tối ưu chính: partial/lifecycle index (`V20`, `V22`), pagination 20 bản ghi (`PageQuery`), `UPDATE ... RETURNING` khi giữ ghế và `BookingAdmission`.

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

## 3. Query plan của index `V22` (`EXPLAIN (ANALYZE, BUFFERS)`)

Fixture riêng `50.000` chuyến và `100.000` booking (bật/tắt 3 index `V22` trong cùng transaction, tách khỏi bộ JSON API `e43c7c5`):

| Truy vấn | Plan khi có `V22` | Execution time (không có → có `V22`) |
|---|---|---:|
| Đếm ghế xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 → 0,222 ms |
| Lọc chuyến tới mốc chuyển trạng thái | `BitmapOr` trên 2 partial index (`SCHEDULED`, `IN_PROGRESS`) | 3,700 → 0,016 ms |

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

## 5. Giới hạn phép đo

- **Timer granularity trên Windows:** `GetTickCount64` có bước `15,6 ms`, nên `≤ 16 ms` là ngưỡng đo tối thiểu chứ không phải latency chính xác tuyệt đối.
- **Single-host contention:** load generator, backend và PostgreSQL chạy chung máy (CPU chạm 100% ở nhiều lượt), số liệu có dao động và mỗi cấu hình soak/hotspot chạy 1 lần.
- **Chưa chạy lại acceptance và soak:** benchmark và soak ở mục 2–4 thực hiện trước khi thêm refresh token (`V28`), TOTP 2FA (`V29`) và tái cấu trúc module. Mục 6 chỉ đo tìm chuyến và bão đăng nhập trong container giới hạn CPU; cần chạy lại acceptance suite đầy đủ (xem [standards-compliance.md](standards-compliance.md#7-remaining-verification)).

## 6. Sau tái cấu trúc modular monolith

### 6.1 Kiểm chứng chức năng

| Kiểm tra | Kết quả |
|---|---|
| `mvnw verify` với PostgreSQL 16 + Redis 7 | 393 test, 0 fail, 0 error, 0 skip (chỉ `*SmokeIT` bị loại theo cấu hình) |
| `ModularityTests` | 8 module, `ApplicationModules.verify()` không có vi phạm |
| `GateRejectsViolationsTest` | 6 fixture cố tình vi phạm đều bị bắt: import `internal` chéo module, dùng hợp đồng ghi khi chỉ được đọc, vòng phụ thuộc, code ở package gốc, `REQUIRES_NEW`, SQL đọc bảng module khác |
| So sánh hộp đen bản phân lớp và bản module | Cùng 120 bước gọi API (auth, danh mục, đặt/xác nhận/hủy vé, quản trị, lỗi), so status, body và header đã che phần thay đổi theo thời gian: 119/120 giống hệt. Bước khác duy nhất là API đổi vai trò đã bị bỏ có chủ đích: trước trả `403`, nay `404`. Bản thêm bản sao danh mục giống bản module 120/120 |
| Smoke trên jar thật (profile `dev`, DB audit riêng, tài khoản ghi chỉ INSERT/SELECT, Mailpit) | Đăng ký → OTP qua mail → xác minh → đăng nhập → giữ 2 ghế → gửi lại cùng `Idempotency-Key` trả đúng booking cũ → xác nhận (ghế 4 → 2) → admin hủy chuyến → `REFUND_PENDING` → mail hủy chuyến tới → hoàn tiền → đăng xuất: tất cả đạt |
| Nhật ký kiểm toán | `audit_log` có `auth.login` (thành công và bị từ chối), `auth.logout`, `trip.cancelled`, `booking.refunded`; không dòng nào chứa email thô; staging xả về 0. Tài khoản ghi chạy `UPDATE`/`DELETE` bị từ chối quyền; chủ DB chạy `DELETE` bị trigger chặn |
| Sink audit lỗi | Thu hồi quyền `INSERT`: sự kiện ở lại staging và có sự kiện `audit.delivery_failed`; cấp lại quyền thì sự kiện được chuyển trong khoảng 2 giây, không trùng `event_id`, có `audit.delivery_recovered` |
| Hết hạn giữ chỗ trên nhiều instance | Test tích hợp chạy job hết hạn từ nhiều instance cùng lúc với các lần xác nhận: mỗi booking kết thúc đúng một trạng thái, ghế được trả đúng một lần |

### 6.2 Hiệu năng tìm chuyến

Điều kiện:

- backend giới hạn `--cpus=2 --memory=1g`, PostgreSQL `--cpus=2`, cùng một DB `50.000` chuyến;
- các phiên bản chạy xen kẽ theo vòng, có warm-up; giá trị là trung vị các vòng;
- tải gồm tìm chuyến (không lọc, theo điểm đi, theo cặp điểm, theo cặp điểm và ngày) và xem chi tiết chuyến;
- máy đo là máy cá nhân, nên chỉ so sánh tương đối giữa các phiên bản.

| Phép đo | Bản phân lớp | Bản module | Bản module + bản sao danh mục |
|---|---:|---:|---:|
| Bão hòa, 30 người dùng không nghỉ: rps / p95 | 310 / 200 ms | 445 / 130 ms | — |
| Bão hòa, đợt đo thứ hai: rps / p95 / p99 | — | 585 / 110 / 180 ms | 1.236 / 55 / 71 ms |
| Tải cố định khoảng 245 rps: p95 | — | 13 ms | 10 ms |
| Tải cố định khoảng 245 rps: CPU PostgreSQL / backend | — | 0,42 / 0,57 core | 0,23 / 0,34 core |

Bản phân lớp chỉ dùng khoảng 0,7 core backend khi bão hòa và bị chặn ở phía DB. Bản module giảm số truy vấn nặng (không còn JOIN năm bảng). Bản sao danh mục bỏ thêm hai đến ba truy vấn mỗi lượt tìm ([ADR-008](adr/ADR-008-catalogue-snapshot.md)). Không lượt nào có lỗi.

### 6.3 Đọc trong lúc bão đăng nhập

Cùng điều kiện container, 40 người đăng nhập liên tục và 20 người tìm/xem chuyến. Hàng "hai giai đoạn" lấy từ hai đợt đo, nên ghi khoảng giá trị:

| Phiên bản | rps tổng | p95 đọc (xem / tìm) | p95 đăng nhập | Lỗi | Request chờ connection (trung bình) |
|---|---:|---:|---:|---:|---:|
| Bản phân lớp | 63 | 960 / 970 ms | 3,8 s | 0 | 10 |
| Bản module, đăng nhập một transaction | 23 | 6,8 / 7,5 s | 4,8 s | 95 (tổng 3 vòng) | 47 |
| Đăng nhập hai giai đoạn | 30–35 | 2,5 / 2,5–3,0 s | 4,1–4,6 s | 0 | 22–24 |
| Hai giai đoạn + bản sao danh mục | 56 | 1,3 / 1,3 s | 3,7 s | 0 | 17 |

Đăng nhập hai giai đoạn ([ADR-009](adr/ADR-009-two-phase-login.md)) bỏ được lỗi và phần lớn hàng chờ connection. Đọc trong lúc bão đăng nhập vẫn chậm hơn bản phân lớp, do BCrypt chiếm hết 2 CPU của backend. Hướng xử lý tiếp theo là giới hạn số phép BCrypt chạy đồng thời.

### 6.4 Chưa chạy

- Acceptance suite và soak 30 phút trên bản module.
- `docker compose up` đầy đủ với service `audit-db` trong đợt kiểm chứng này (cấu hình Compose đã hợp lệ; smoke chạy jar trực tiếp với DB audit riêng).
- Hotspot scaling 1 vs N backend trên bản module.
