# Kiểm thử tải BusBooking (Pha 2)

Thư mục này chứa bộ khung kiểm thử hiệu năng và nghiệm thu **Pha 2** (bám theo phân loại **ISTQB CT-PT**). Toàn bộ tài liệu, script, notebook và dữ liệu baseline lịch sử của **Pha 1** (ngày 27/10) được đóng băng riêng tại [`phase1-baseline/`](phase1-baseline/README.md).

## 1. Bản đồ cấu trúc

| Thành phần | Đường dẫn | Vai trò |
|---|---|---|
| Performance Test Plan & hướng dẫn nghiệm thu | [`ACCEPTANCE.md`](ACCEPTANCE.md) | Quy trình `smoke` → `acceptance`, tìm ngưỡng động, concurrency, fault injection |
| Cấu hình SLO & tham số tải | [`config/acceptance.yaml`](config/acceptance.yaml), [`config/smoke.yaml`](config/smoke.yaml) | Ngưỡng p95 đọc ≤ 300 ms, ghi ≤ 500 ms, lỗi ≤ 0,1%, 50.000 chuyến |
| Performance Test Report | [`../docs-improvement/phase-2/verification-report.md`](../docs-improvement/phase-2/verification-report.md) | Kiểm chứng chức năng và baseline hiệu năng của `919bcef` |
| Baseline trước Pha 2 | [`results/phase2-before-after.json`](results/phase2-before-after.json) | Môi trường và kết quả từng lượt của `919bcef` |
| Mã nguồn harness & workload | [`scripts/bbtest/`](scripts/bbtest/), [`scripts/`](scripts/) | Package lõi `bbtest`, Locust workloads, `run_acceptance.py`, `run_soak.py`, `run_hotspot_scaling.py` |
| Notebook chạy nghiệm thu | [`notebook/busbooking-architecture-acceptance.ipynb`](notebook/busbooking-architecture-acceptance.ipynb) | Chạy độc lập `MODE = 'smoke'` hoặc `'acceptance'` |
| Kiểm thử đơn vị cho harness | [`tests/`](tests/) | 39 unit test Python (chạy tự động trên CI) |
| Kế hoạch truy vấn PostgreSQL | [`sql/`](sql/README.md) | Hướng dẫn chạy `EXPLAIN (ANALYZE, BUFFERS)` trên DB tạm dùng Flyway V5 |
| Baseline lịch sử Pha 1 | [`phase1-baseline/`](phase1-baseline/README.md) | Báo cáo, notebook, seed SQL, 2 script Locust và kết quả gốc Pha 1 |

## 2. Bộ nghiệm thu kiến trúc (chạy độc lập trên Kaggle)

- Notebook Run All: [`notebook/busbooking-architecture-acceptance.ipynb`](notebook/busbooking-architecture-acceptance.ipynb).
- Mặc định `MODE = 'smoke'`: tuần tự auth/business + 3 lượt 1 VU + export. Sau `SMOKE_PASS`, đổi `MODE = 'acceptance'` để chạy đầy đủ. Bootstrap venv không phụ thuộc `ensurepip` của Kaggle.
- Upload, cấu hình, phạm vi, tiêu chí và cách đọc kết quả: **[`ACCEPTANCE.md`](ACCEPTANCE.md)**.
- Đóng gói kit sạch từ thư mục gốc repository:
  ```powershell
  python -B load-tests/scripts/package_kaggle.py --jar "PATH_TO_EXECUTABLE.jar"
  ```
- Kiểm thử bộ harness không cần backend:
  ```powershell
  python -m pip install -r load-tests/requirements-kaggle.txt
  python -B -m unittest discover -s load-tests/tests -v
  ```

## 3. So một và hai backend khi tranh ghế

Từ thư mục gốc của repo, build JAR bằng `mvn -B -DskipTests package` và cài các gói trong `load-tests/requirements-kaggle.txt`. Dùng một cụm PostgreSQL 16 kiểm thử ở loopback và tài khoản có quyền `CREATEDB`. Cấp mật khẩu kiểm thử qua biến môi trường `PGPASSWORD`, sau đó chạy:

```powershell
python load-tests/scripts/run_hotspot_scaling.py --jar target/busbooking-0.0.1-SNAPSHOT.jar --output target/hotspot-scaling --clients 160
```

Mỗi cấu hình khởi động từ một DB riêng với cùng cách sinh dữ liệu và một chuyến có 40 ghế. Client gửi yêu cầu qua các cổng loopback luân phiên khi chạy hai JVM. File `summary.json` ghi SHA của JAR, p95/p99, số booking mỗi giây, mã phản hồi và kết quả đối soát booking với số ghế. Một lượt chạy chỉ mô tả kịch bản burst trên máy đang đo. Để so sánh ổn định, lặp lại với các thư mục kết quả mới và cùng cấu hình máy.

Thêm `--bursts 5` để mỗi cấu hình chạy 5 đợt liên tiếp trên cùng JVM, mỗi đợt dùng một chuyến mới và khóa idempotency mới. Đọc riêng đợt đầu vì JVM vừa khởi động. Script gửi một request cho mỗi người mỗi đợt và không tự thử lại.

Mặc định mỗi JVM xử lý tối đa 8 yêu cầu giữ ghế đồng thời, tối đa 8 cho một chuyến, không chờ khi đầy. Để thử giới hạn 4 yêu cầu trên từng chuyến và chờ tối đa 200 ms trước transaction, chạy lại với `--per-trip 4 --wait-ms 200` và thư mục kết quả khác. Giới hạn chung vẫn là 8. Tối đa 32 request được phép chờ trên mỗi JVM. Có thể điều chỉnh bằng `booking.max-in-flight-total`, `booking.max-in-flight-per-trip`, `booking.admission-wait-ms` và `booking.max-waiting`. Nếu hết chỗ chờ hoặc quá hạn, API trả 503. Biểu mẫu đặt vé thử lại một lần theo `Retry-After` cộng thêm độ trễ ngẫu nhiên dưới 500 ms và giữ nguyên khóa idempotency.

Khi chạy acceptance, `architecture.json` thống kê lớp của 8 module và kiểm tra tham chiếu giữa các package trong JAR. Thiếu module cho kết quả `UNKNOWN`, tham chiếu cấm cho kết quả `FAIL`. Chạy `mvn verify` để kiểm tra đầy đủ các quy tắc Spring Modulith, ArchUnit và đối chiếu quyền sở hữu bảng với schema sau migration.

## 4. Đo tải dài 30 phút: 1 và 3 backend

Dựng cụm (thêm `--scale backend=1` hoặc `3`), rồi chạy Locust phân tán qua Nginx. Script đối soát ghế với DB và lấy số liệu từ Prometheus:

```bash
docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile metrics up -d --scale backend=3
docker compose -f compose.yaml -f deploy/compose.scale.yaml restart frontend
cd load-tests/scripts
python run_soak.py --dsn postgresql://busbooking_user:PW@127.0.0.1:5435/busbooking_load_disposable --jwt-secret "$JWT_SECRET" \
    --label 3-backend --minutes 30 --users 300 --spawn-rate 30 --think-min 0.2 --think-max 0.6 --out ../results/soak/3-backend
```

Profile `metrics` chỉ bật Prometheus và postgres-exporter, đủ cho `run_soak.py`. Thay bằng `--profile dashboard` nếu muốn thêm Grafana. Sau khi đo, dừng riêng monitoring bằng `docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile dashboard stop grafana prometheus postgres-exporter`; backend vẫn chạy. Xem [hướng dẫn monitoring](../deploy/observability/README.md).

Kịch bản: 300 người dùng ảo (VU) với vai trò `USER`, nghỉ 0,2–0,6 s giữa các thao tác, 4 tiến trình Locust. Mỗi `USER` thực hiện các thao tác sau.

- tìm chuyến theo tuyến và ngày trong 14 ngày tới (trọng số 6);
- xem vé của mình (trọng số 1);
- giữ ghế (trọng số 2). Sau khi giữ, 15% bỏ không xác nhận để ghế tự hết hạn; số còn lại xác nhận, và 10% trong số đó huỷ.

Mỗi cấu hình chạy trên DB seed mới. Script lưu `summary.json`, `locust_stats*.csv` và `prometheus.json` trong thư mục chỉ định bằng `--out`.

## Hợp đồng hiện tại

Bộ kiểm tải dùng DB trống với Flyway V1–V5. Fixture tạo tài khoản `USER` và `ADMIN`, băm SHA-256 trước BCrypt. `GUEST` chưa đăng nhập. [Danh sách API](../docs-improvement/04-api-design.md) có 43 thao tác. Bộ kiểm thử đo độ bao phủ của cả 43 thao tác, bao gồm `GET /api/auth/csrf` và `GET /api/admin/audit-logs`. Đăng ký trả `202`, đăng nhập đúng mật khẩu khi email chưa xác minh trả `403`. Phép đo baseline thuộc phiên bản trước. Cần chạy lại bài kiểm tải đầy đủ để đánh giá bản hiện tại.
