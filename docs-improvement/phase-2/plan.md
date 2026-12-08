# Kế hoạch tối ưu Phase 2 và phân công nhóm

> Kế hoạch ban đầu của Phase 2, giữ để đối chiếu với kết quả thực tế. Cách chạy hiện tại xem [06-running-guide.md](../06-running-guide.md), số liệu đo xem [results.md](results.md), đối chiếu chuẩn xem [standards-compliance.md](standards-compliance.md).

Mốc so sánh: commit `fd6b5f3` (`baseline`). Mục tiêu là giải quyết các bài toán consistency, transaction, concurrency, reliability và scale-out rồi chứng minh bằng test và benchmark trước/sau.

## Khác biệt so với thực tế triển khai

| Trong kế hoạch ban đầu | Thực tế đã làm |
|---|---|
| Bảng `idempotency_keys`, trả `422` khi trùng key khác body | Bảng `booking_idempotency` (V17), trả `409 IDEMPOTENCY_CONFLICT` |
| `outbox_events` + RabbitMQ + consumer riêng | Outbox trên PostgreSQL (`verification_outbox` V19 và thông báo hủy chuyến trên `bookings` V25) dùng `SKIP LOCKED`, không dùng RabbitMQ |
| `compose.observability.yaml`, `compose.scale.yaml`, `nginx/` ở gốc | Observability vào `compose.yaml --profile metrics`; overlay và Nginx gom vào `deploy/` |
| Giữ ghế tạm (`HELD → CONFIRMED/EXPIRED`) chỉ làm nếu còn thời gian | Đã triển khai ở V26 kèm đồng bộ giờ Việt Nam (V27), thu hồi JWT (V23), quên mật khẩu (V24), hoàn tiền hủy chuyến (V25) |
| ADR trong `docs/adr/`, tài liệu ở `docs/` | Tài liệu chia thành `docs-upstream/` và `docs-improvement/` (kèm `diagrams/` và `phase-2/`) |
| Nhánh `<tên>/<loại>/<chủ đề>` | Nhóm dùng nhánh theo người `<tên>/dev` rồi merge vào `dev` |

## 1. Bối cảnh và yêu cầu phi chức năng

Tài liệu Pha 1 đã ghi rõ khoảng trống: [`01` §1.2.2](../01-overview-and-requirements.md) để phân tán tải, message queue và auto-scaling ngoài phạm vi; [`01` §1.7](../01-overview-and-requirements.md) ghi số liệu tải chỉ là baseline tham khảo, chưa có yêu cầu phi chức năng đo được.

| Nhóm | Yêu cầu | Kiểm chứng |
|---|---|---|
| Correctness (bắt buộc) | 0 vé bán vượt ghế; 0 booking trùng cho cùng `Idempotency-Key`; 0 chuyến trùng lịch cùng xe | Script đối soát DB sau mỗi lần chạy tải |
| Performance | Cải thiện p95/p99 `POST /api/bookings` và `GET /api/trips` dưới kịch bản lọc và hotspot | Locust + Grafana, so với `baseline` |
| Reliability | Lỗi SMTP không làm hỏng request; thông báo giao ít nhất một lần và chịu được lỗi tạm thời | Tắt Mailpit rồi bật lại |
| Scalability | Backend stateless; throughput tăng khi thêm instance tới khi DB thành nút cổ chai; rate limit đúng toàn cụm | So 1 vs 3 backend sau Nginx + Redis |
| Observability | Metrics theo endpoint (rate, error, latency), Hikari pool, lock wait PostgreSQL | Dashboard Grafana + Prometheus |

Kiến trúc đích theo kế hoạch ban đầu (sơ đồ thực tế xem tại [`diagrams/system-architecture/`](../diagrams/system-architecture/) và [`diagrams/deployment/`](../diagrams/deployment/)):

```text
Client / Locust
      │
    Nginx  (load balancer)
      │
 ┌────┴─────┬──────────┐
 Backend #1  Backend #2  Backend #3      (stateless, Spring Boot)
 └────┬─────┴──────────┘
      ├── PostgreSQL   nguồn sự thật: ghế, booking, idempotency, outbox
      ├── Redis        rate limit phân tán
      └── outbox relay ──► RabbitMQ (thực tế: worker PostgreSQL SKIP LOCKED) ──► SMTP

Prometheus + Grafana thu metrics từ backend và PostgreSQL
```

| Người | Quyết định kiến trúc chính | Tài liệu / sơ đồ cập nhật |
|---|---|---|
| A | ADR-006 Rate limit phân tán: Redis vs Nginx `limit_req` vs in-memory | Sơ đồ triển khai (`03` §3.7, `diagrams/deployment/`); tổng hợp `results.md` |
| B | ADR-001 Chiến lược khóa đặt vé (`FOR UPDATE` vs `UPDATE ... RETURNING` vs `@Version`); ADR-002 Idempotency ở PostgreSQL vs Redis | Sequence đặt vé (`03` §3.5, `diagrams/sequence/`) |
| C | ADR-003 Chống trùng lịch (service vs exclusion constraint); ADR-004 Vòng đời chuyến (job định kỳ vs suy ra lúc đọc) | State diagram chuyến (`03` §3.5); cập nhật `01` §1.5 |
| D | ADR-005 Giao thông báo (đồng bộ vs `@Async` vs outbox at-least-once) | Luồng đăng ký/hủy chuyến có outbox (`03` §3.5) |

## 2. Các mảng việc (workstreams)

### WS0 — Đo lường & CI (cỡ M, người A)

Hiện trạng ở `baseline`: chưa có Actuator/Micrometer, chưa có GitHub Actions CI, và script Pha 1 ([`post_booking_locust.py`](../../load-tests/phase1-baseline/scripts/post_booking_locust.py)) chỉ đặt tối đa 4 lượt/chuyến với 1 JWT nên chưa đo được tranh chấp.

1. Thêm `spring-boot-starter-actuator`, `micrometer-registry-prometheus`; mở `/actuator/prometheus` nội bộ.
2. Cấu hình Prometheus + Grafana + `postgres-exporter`, bật `log_lock_waits`.
3. Viết kịch bản hotspot nhiều user (JWT riêng) tranh 1 chuyến K ghế kèm script đối soát DB.
4. Dựng `.github/workflows/ci.yml` chạy `./mvnw verify` với PostgreSQL 16 (thực tế có thêm Redis 7, test frontend, test harness và kiểm tra Docker/Compose).
5. Đo baseline trước tối ưu để làm mốc so sánh.

File sở hữu: `pom.xml`, khối `management.*` trong `application.properties`, cấu hình actuator trong `SecurityConfig`, `compose.yaml` (`--profile metrics`), `deploy/observability/**`, `load-tests/**`, `.github/**`.

Xong khi: dashboard có p95/p99, Hikari pending, lock wait; CI xanh; có bộ số liệu trước/sau.

### WS1 — Luồng đặt vé: idempotency và tranh chấp (cỡ L, người B)

Hiện trạng ở `baseline`: `BookingService.create` sinh mã booking mới mỗi lần gọi (retry dễ tạo vé trùng); đặt vé giữ khóa `SELECT FOR UPDATE` suốt transaction; chưa kiểm tra giờ khởi hành; V16 đã bỏ các index phụ trợ.

1. Header `Idempotency-Key` cho `POST /api/bookings` ghi cùng transaction (`booking_idempotency`, V17).
2. Kiểm tra `departure_time > now()` khi đặt; áp dụng mốc hủy vé trước giờ đi.
3. Gộp trừ ghế và đọc giá thành một câu `UPDATE trips ... RETURNING price, departure_time`, kết hợp `BookingAdmission` chặn quá tải sớm.
4. Bổ sung index tìm chuyến, lịch sử và vòng đời (V20, V22), kiểm chứng bằng `EXPLAIN (ANALYZE, BUFFERS)`.

File sở hữu: `BookingService`, `BookingController`, `BookingAdmission`, `api/dto/booking/*`, `BookingRepository` (port + adapter), `SpringDataTripRepository`, migration `V17`, `V20`–`V22`.

Xong khi: gửi trùng key (đồng thời và tuần tự) ra đúng 1 booking; đặt chuyến đã qua giờ trả 4xx; có bảng p95/p99 trước/sau.

### WS2 — Lịch chuyến và vòng đời chuyến (cỡ M, người C)

Hiện trạng ở `baseline`: chưa chặn trùng lịch xe ở service và DB; chưa có job chuyển `SCHEDULED → IN_PROGRESS → COMPLETED`; `update()` cho đổi giờ/tuyến kể cả khi chuyến đã có booking.

1. Kiểm tra trùng lịch trong `TripService` sau khi khóa `vehicle`.
2. Migration `V18`: `btree_gist` + `EXCLUDE USING gist (vehicle_id WITH =, tsrange(departure_time, arrival_time) WITH &&) WHERE (status <> 'CANCELLED')`.
3. Job `@Scheduled` chuyển `SCHEDULED → IN_PROGRESS → COMPLETED` bằng `UPDATE` có điều kiện, an toàn trên nhiều instance.
4. Giữ tuyến và giờ khi chuyến đã bán vé; chỉ cho đổi xe khi sức chứa xe mới không nhỏ hơn số ghế đã bán.

File sở hữu: `TripService`, `SpringDataTripRepository`, migration `V18`.

Xong khi: hai admin tạo chuyến trùng cùng lúc chỉ có 1 thành công; chuyến quá giờ tự đổi trạng thái; xe có chuyến hoàn thành đổi được sức chứa.

### WS3 — Outbox và thông báo (cỡ L, người D)

Hiện trạng ở `baseline`: `EmailVerificationService.register` commit DB rồi gọi SMTP đồng bộ trong request (dual write); chưa có thông báo khi hủy chuyến.

1. Migration `V19`: bảng `verification_outbox` lưu OTP đã mã hóa cùng transaction.
2. Worker `@Scheduled` lấy việc bằng `FOR UPDATE SKIP LOCKED` + lease, gửi SMTP ngoài transaction và retry có backoff.
3. Thông báo hủy chuyến cho booking bị ảnh hưởng (thực tế: V25 chuyển `CONFIRMED` sang `REFUND_PENDING`, `TripCancellationNoticeWorker` gửi email).

File sở hữu: `EmailVerificationService`, `notification/*`, `VerificationOutbox`, `TripCancellationNotices`, migration `V19`, `V25`.

Xong khi: tắt Mailpit tạm thời rồi bật lại vẫn giao đủ email, không làm hỏng request đăng ký.

### WS4 — Chạy nhiều instance (cỡ M, người A)

Hiện trạng ở `baseline`: `AuthRequestRateLimiter` lưu trong RAM nên mỗi instance có quota riêng; `server.forward-headers-strategy=none` làm mọi user sau Nginx dùng chung quota IP của Nginx; đầy `maxKeys` chặn toàn bộ client mới.

1. Rate limit qua Redis (`AUTH_RATE_LIMIT_BACKEND=redis`).
2. Chỉ tin `X-Forwarded-For` từ proxy Nginx tin cậy.
3. Overlay `deploy/compose.scale.yaml` (Nginx + N backend + Redis).
4. Đo tải nhiều backend và kiểm tra quota Redis.

File sở hữu: `security/ratelimit/*`, cấu hình forward-headers/redis trong `application.properties`, `deploy/compose.scale.yaml`, `deploy/nginx/*`.

Xong khi: quota đồng bộ toàn cụm; nhiều instance không bán vượt ghế hay gửi trùng; có số đo so sánh 1 vs nhiều backend.

## 3. Phân công và thứ tự

| Người | Mảng việc | Vai trò | Giai đoạn |
|---|---|---|---|
| A | WS0 + WS4 | Hạ tầng & đo lường: metrics, CI, kịch bản tải, Redis, Nginx, nhiều instance | WS0 ở giai đoạn 1, WS4 ở giai đoạn 2–3 |
| B | WS1 | Luồng đặt vé: idempotency, giờ đi, tranh chấp, index | 1–2 |
| C | WS2 | Lịch chuyến: chống trùng lịch, job vòng đời, khóa sửa chuyến đã bán | 1 (hỗ trợ index nếu xong sớm) |
| D | WS3 | Outbox & thông báo: OTP qua outbox, retry SMTP, thông báo hủy chuyến | 1–2 |

| Giai đoạn | Việc | Cần có trước |
|---|---|---|
| 1 | WS0 dựng metrics, kịch bản hotspot, đo baseline | — |
| 1 (song song) | WS1 idempotency + kiểm tra giờ; WS2 chống trùng lịch + job trạng thái; WS3 outbox OTP | — |
| 2 | WS1 tối ưu tranh chấp + index; WS4 Redis rate limit + overlay scale | Hạ tầng và baseline WS0 |
| 3 | Kiểm chứng trên nhiều backend và tổng hợp báo cáo | WS1–WS4 đã merge |

## 4. Quy ước và điểm chốt ban đầu

- `dev` là nhánh tích hợp chính; `main` chỉ merge từ `dev`; không commit vào bản upstream.
- Migration đặt số nối tiếp (`V17`–`V27`), không sửa file đã áp dụng. File dùng chung (`SpringDataTripRepository`, `BookingService`, `application.properties`) chỉ bổ sung phần mới, tránh sửa chồng.
- Ba điểm đã chốt trước/trong quá trình code: hành khách hủy trước giờ đi 30 phút (admin hủy được tới giờ đi); chuyến đã có booking giữ nguyên tuyến và giờ; kịch bản hotspot và soak dùng 160 client burst (40 ghế) và 300 VU hỗn hợp 30 phút.
- Ngoài phạm vi: microservices, Kafka, Kubernetes, dùng Redis làm nơi giữ số ghế (PostgreSQL vẫn là nguồn sự thật).
