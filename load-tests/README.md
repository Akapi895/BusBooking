# Kiểm thử tải BusBooking (Pha 2)

Thư mục này chứa bộ khung kiểm thử hiệu năng và nghiệm thu **Pha 2** (bám theo phân loại **ISTQB CT-PT**). Toàn bộ tài liệu, script, notebook và dữ liệu baseline lịch sử của **Pha 1** (ngày 27/10) được đóng băng riêng tại [`phase1-baseline/`](phase1-baseline/README.md).

## 1. Bản đồ cấu trúc

| Thành phần | Đường dẫn | Vai trò |
|---|---|---|
| Performance Test Plan & hướng dẫn nghiệm thu | [`ACCEPTANCE.md`](ACCEPTANCE.md) | Quy trình `smoke` → `acceptance`, tìm ngưỡng động, concurrency, fault injection |
| Cấu hình SLO & tham số tải | [`config/acceptance.yaml`](config/acceptance.yaml), [`config/smoke.yaml`](config/smoke.yaml) | Ngưỡng p95 đọc ≤ 300 ms, ghi ≤ 500 ms, lỗi ≤ 0,1%, 50.000 chuyến |
| Performance Test Report | [`../docs-improvement/phase-2/verification-report.md`](../docs-improvement/phase-2/verification-report.md) | Báo cáo trước/sau Phase 2 và tóm tắt soak 1 vs 3 backend |
| Dữ liệu đo gốc Pha 2 | [`results/phase2-before-after.json`](results/phase2-before-after.json), [`results/soak/`](results/soak/) | Số liệu từng lượt, CSV Locust, Prometheus JSON và Oracle đối soát |
| Mã nguồn harness & workload | [`scripts/bbtest/`](scripts/bbtest/), [`scripts/`](scripts/) | Package lõi `bbtest`, Locust workloads, `run_acceptance.py`, `run_soak.py`, `run_hotspot_scaling.py` |
| Notebook chạy nghiệm thu | [`notebook/busbooking-architecture-acceptance.ipynb`](notebook/busbooking-architecture-acceptance.ipynb) | Chạy độc lập `MODE = 'smoke'` hoặc `'acceptance'` |
| Kiểm thử đơn vị cho harness | [`tests/`](tests/) | 35 unit test Python (chạy tự động trên CI) |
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

Kịch bản: 300 khách ảo, nghỉ 0,2–0,6 s giữa các thao tác, 4 tiến trình Locust. Mỗi khách:

- tìm chuyến theo tuyến và ngày trong 14 ngày tới (trọng số 6);
- xem vé của mình (trọng số 1);
- giữ ghế (trọng số 2). Sau khi giữ, 15% bỏ không xác nhận để ghế tự hết hạn; số còn lại xác nhận, và 10% trong số đó huỷ.

Mỗi cấu hình chạy trên DB seed mới. Số liệu gốc nằm trong [`results/soak/`](results/soak/): `summary.json`, `locust_stats*.csv` và `prometheus.json`.

| Chỉ số | 3 backend | 1 backend |
|---|---|---|
| Request (req/s trung bình) | 1.076.843 (598) | 1.069.775 (594) |
| Request lỗi theo Locust / 5xx ngoài 503 | 0 / 0 | 0 / 0 |
| Giữ ghế: 201 / 409 hết ghế / 503 bận | 25.477 / 26.099 / 154 | 25.340 / 26.002 / 1.016 |
| Đối soát ghế, tiền, hold quá hạn | PASS (0 lệch) | PASS (0 lệch) |
| Vé cuối lượt: CONFIRMED / EXPIRED / CANCELLED / HELD | 19.426 / 3.749 / 2.184 / 119 | 19.349 / 3.694 / 2.194 / 103 |
| p95 / p99 toàn lượt (Locust) | 32 / 260 ms | 69 / 240 ms |
| Hikari pending tối đa | 16 | 52 |
| Lock PostgreSQL đang chờ (lấy mẫu 5 s) | 0 | 0 |
| req/s mỗi instance | 194 / 194 / 194 | 589 |

p95 (ms) theo từng giai đoạn, lấy trung vị các mẫu trong cửa sổ trượt của Locust:

| Giai đoạn | Giữ ghế: 3 backend | Giữ ghế: 1 backend | Tìm chuyến: 3 backend | Tìm chuyến: 1 backend |
|---|---|---|---|---|
| 0–3 phút: JVM khởi động, khoảng 100 lượt giữ ghế/s | 210 | 150 | 140 | 130 |
| 3–15 phút: 12–47 lượt giữ ghế/s | 10–18 | 25–95 | 9–15 | 22–75 |
| 15–30 phút: hầu hết chuyến đã hết ghế | 9–10 | 10–12 | 8–9 | 10 |

Nhận xét:

- Khi tải ghi còn nhiều (phút 3–15), 3 backend giữ p95 dưới 20 ms. 1 backend lên tới 95 ms, hàng chờ Hikari tối đa 52 và trả 503 nhiều gấp 6,6 lần.
- Khi chủ yếu là đọc, hai cấu hình như nhau.
- Ba phút đầu, 3 backend chậm hơn một chút vì cả ba JVM đều đang khởi động. Vì phần lớn lượt giữ ghế dồn vào giai đoạn này, p95 giữ ghế tính cả lượt của 3 backend (270 ms) cao hơn của 1 backend (180 ms).
- Hold hết hạn trả ghế đúng như thiết kế. Khoảng 3.700 vé bị bỏ đã chuyển sang EXPIRED, và số ghế được trả lại khớp với DB. Lượng giữ ghế tăng lại ở phút 9–15 vì chỗ của các vé bị bỏ ở phút 0–3 đã được trả. Không có hold nào quá hạn mà vẫn ở trạng thái HELD.
- Nginx chia đều tải cho 3 instance. Heap không tăng dần trong 30 phút; chừng đó chưa đủ để kết luận về rò rỉ bộ nhớ.

Giới hạn của lượt đo:

- Tải ghi chỉ kéo dài khoảng 15 phút. Dữ liệu seed hết ghế: khi lượt 1 backend kết thúc, 2.295 trên 2.459 chuyến trong 14 ngày đã bán hết. Nửa sau là tải đọc cộng với các lượt 409 nên không phải soak ghi 30 phút.
- Máy phát tải, PostgreSQL và các backend chạy chung một máy, nên 1 và 3 backend được so trên cùng một CPU.
- Mỗi cấu hình chỉ chạy một lần.

## Current V30 contract note (11/12/2026)

Runtime roles chỉ ADMIN/USER. Fixtures không tạo legacy privileged principal. Không có role-granting API; denial checks được giữ, role-reload tests dùng operator-side SQL fixture. Inventory gồm 42 operations, có refresh và TOTP status/setup/enable/disable. Registration dùng 202; unverified correct-password login dùng 403; login rate limit có IP và account quota. Historical results/phase1 artifacts giữ nguyên. Full adaptive acceptance chưa được tuyên bố chạy lại sau V30; xem `docs-improvement/phase-2/admin-console-verification.md`.
