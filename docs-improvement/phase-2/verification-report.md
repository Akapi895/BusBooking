# Báo cáo kiểm chứng Phase 2

Baseline hiệu năng của `dev` ([`919bcef`](../../load-tests/results/phase2-before-after.json)) · Java 21, PostgreSQL 16, Redis 7, Nginx, Mailpit · [Tiêu chí nghiệm thu](../../load-tests/ACCEPTANCE.md)

Tóm tắt thay đổi xem tại [what-changed.md](what-changed.md); ma trận đối chiếu tiêu chuẩn xem tại [standards-compliance.md](standards-compliance.md).

CI ([`ci.yml`](../../.github/workflows/ci.yml)) chạy trên PostgreSQL 16 và Redis 7 gồm:

- 34 Flyway migration; `FlywayUpgradeIntegrationTest` kiểm tra cả DB trống và nâng cấp từ `V16`;
- 393 JUnit test mặc định, gồm test kiến trúc module (cộng 2 `*SmokeIT` chạy riêng);
- 33 frontend test (`frontend/app.test.cjs`);
- 35 load-harness unit test (`load-tests/tests/`);
- Docker build và Compose validation.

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
| End-to-end smoke test | Auth flow và CRUD catalogue/booking đều đạt. |
| Architecture boundary check | Quét bytecode constant pool của JAR trên 47 business class: `0` phụ thuộc trực tiếp vào các infrastructure package trong phạm vi kiểm tra. |

Chạy lại Java test suite cục bộ: `mvn -B verify` với PostgreSQL kiểm thử (thêm `TEST_REDIS_PORT` để chạy Redis test).

## 2. Baseline hiệu năng (`919bcef`)

Testbed: máy Windows 16 luồng, Java 21 (`-Xmx1g`), PostgreSQL 16.15 Docker (`2 CPU`, `2 GiB RAM`). Baseline chạy trên DB sạch gồm `50.000` chuyến tương lai, `100` tuyến, `500` tài khoản tải.

### 2.1 Tìm chuyến có lọc và đặt vé rải đều (40 VU)

Cấu hình: `40 VU`, think time `30–70 ms`, warm-up `8 s`, đo `18 s`, lặp `3` lượt. Giá trị là trung vị 3 lượt (`min–max`).

| Workload | Metric | `dev` (`919bcef`) |
|---|---|---:|
| Tìm chuyến có bộ lọc | p95 (ms) | 250 (109–328) |
| Tìm chuyến có bộ lọc | p99 (ms) | 328 (140–437) |
| Tìm chuyến có bộ lọc | Throughput (2xx/s) | 225,0 (187,0–450,5) |
| Đặt vé rải đều | p95 (ms) | 234 (140–375) |
| Đặt vé rải đều | p99 (ms) | 359 (203–531) |
| Đặt vé rải đều | Throughput (booking/s) | 223,4 (170,1–321,7) |

Cả hai workload ghi nhận `0` lỗi và `0` booking đã commit bị mất phản hồi.

### 2.2 Danh sách chuyến không lọc

`1` client tuần tự, `3` lượt warm-up, `12` mẫu đo:

| Metric | `dev` (`919bcef`) |
|---|---:|
| Trips / response | 50.000 |
| Median JSON payload | 23.216.895 byte |
| Median latency | 1.812 ms |

### 2.3 Hotspot contention trên 1 chuyến (20 / 80 / 160 client)

Mỗi lượt dùng 1 chuyến mới `40` ghế, chạy `3` lượt/mức (mỗi client gửi 1 request):

| Client | `201` / `409` / `503` | p95 mọi mã HTTP (ms) |
|---:|---|---:|
| 20 | 20 / 0 / 0 | 297 |
| 80 | 40 / 40 / 0 | 907 |
| 160 | 40 / 120 / 0 | 1.531 |

Ở mức 160 client, p95 riêng cho phản hồi `201` là `578 ms` (`437–1.094`). Mọi lượt đối soát đúng booking, ghế còn lại và tổng tiền.

Máy Windows chạy đồng thời bộ tạo tải, backend và PostgreSQL. Đồng hồ đo có độ phân giải 15,6 ms. Các số liệu này chỉ mô tả bản `919bcef`.

## 3. Query plan của index `V22` (`EXPLAIN (ANALYZE, BUFFERS)`)

Fixture riêng `50.000` chuyến và `100.000` booking (bật/tắt 3 index `V22` trong cùng transaction, tách khỏi bộ JSON API `e43c7c5`):

| Truy vấn | Plan khi có `V22` | Execution time (không có → có `V22`) |
|---|---|---:|
| Đếm ghế xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 → 0,222 ms |
| Lọc chuyến tới mốc chuyển trạng thái | `BitmapOr` trên 2 partial index (`SCHEDULED`, `IN_PROGRESS`) | 3,700 → 0,016 ms |

## 4. Sau tái cấu trúc modular monolith

### 4.1 Kiểm chứng chức năng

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

### 4.2 Chưa chạy

- Acceptance suite và soak 30 phút trên bản module.
- `docker compose up` đầy đủ với service `audit-db` trong đợt kiểm chứng này (cấu hình Compose đã hợp lệ; smoke chạy jar trực tiếp với DB audit riêng).
- Hotspot scaling 1 vs N backend trên bản module.
