# Kiểm thử tải BusBooking (Pha 2)

Để so sánh Phase 1 và Phase 2, chạy cả hai JAR trong một lượt với [bộ kiểm tải A/B chung](phase-comparison/README.md). Các mục bên dưới dùng để nghiệm thu và chẩn đoán Phase 2.

Thư mục này chứa bộ khung kiểm thử hiệu năng và nghiệm thu **Pha 2** (bám theo phân loại **ISTQB CT-PT**). Toàn bộ tài liệu, script, notebook và dữ liệu baseline lịch sử của **Pha 1** (ngày 27/10) được đóng băng riêng tại [`phase1-baseline/`](phase1-baseline/README.md).

## 1. Bản đồ cấu trúc

| Thành phần | Đường dẫn | Vai trò |
|---|---|---|
| Performance Test Plan & hướng dẫn nghiệm thu | [`ACCEPTANCE.md`](ACCEPTANCE.md) | Quy trình `smoke` → `acceptance`, tìm ngưỡng động, concurrency, fault injection |
| Cấu hình SLO & tham số tải | [`config/acceptance.yaml`](config/acceptance.yaml), [`config/smoke.yaml`](config/smoke.yaml) | Ngưỡng p95 đọc ≤ 300 ms, ghi ≤ 500 ms, lỗi ≤ 0,1%, 50.000 chuyến |
| Performance Test Report | [`../docs-improvement/08-verification-and-validation.md`](../docs-improvement/08-verification-and-validation.md) | Kiểm chứng chức năng và baseline hiệu năng của `919bcef` |
| Baseline trước Pha 2 | [`results/phase2-before-after.json`](results/phase2-before-after.json) | Môi trường và kết quả từng lượt của `919bcef` |
| Mã nguồn harness & workload | [`scripts/bbtest/`](scripts/bbtest/), [`scripts/`](scripts/) | Package lõi `bbtest`, Locust workloads, `run_acceptance.py`, `run_soak.py`, `run_hotspot_scaling.py` |
| Notebook chạy nghiệm thu | [`notebook/busbooking-architecture-acceptance.ipynb`](notebook/busbooking-architecture-acceptance.ipynb) | Chạy độc lập `MODE = 'smoke'` hoặc `'acceptance'` |
| Kiểm thử đơn vị cho harness | [`tests/`](tests/) | Unit test Python chạy tự động trên CI |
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

Trên Windows, lệnh `java` trên PATH có thể là launcher của Oracle (`...\Common Files\Oracle\Java\javapath\java.exe`), launcher này chạy JVM thật dưới dạng tiến trình con. Script dừng và gán CPU cho cả cây tiến trình nên không để sót JVM. Muốn chắc dùng đúng JDK 21, đặt `bin` của JDK đó lên đầu PATH trước khi chạy, ví dụ `$env:Path = "D:\Program Files\Java\jdk-21\bin;" + $env:Path`.

Mặc định mỗi client gửi một lần. Dùng `--bursts 5` để đo riêng đợt khởi động và bốn đợt tiếp theo, mỗi đợt trên chuyến mới. `--backends 1` chỉ chạy một JVM. Bỏ cờ này để so sánh một và hai JVM. Dùng `--backends 1 2 3` để đo thêm ba JVM cùng dùng một PostgreSQL. Giữ nguyên JAR, số client, số đợt và môi trường khi đổi tham số.

```powershell
$jar = "target/busbooking-0.0.1-SNAPSHOT.jar"
$bench = "load-tests/scripts/run_hotspot_scaling.py"
python $bench --jar $jar --clients 160 --bursts 5 --backends 1 --max-waiting 32 --wait-ms 200 --output target/queue-32-200
python $bench --jar $jar --clients 160 --bursts 5 --backends 1 --max-waiting 128 --wait-ms 500 --output target/queue-128-500
python $bench --jar $jar --clients 160 --bursts 5 --retry --output target/with-retry
python $bench --jar $jar --clients 160 --bursts 5 --retry --regular-clients 20 --output target/mixed-trips
```

- `--retry` mô phỏng giao diện khi yêu cầu vẫn còn hiệu lực. Sau `503 SERVICE_UNAVAILABLE` có `Retry-After` hợp lệ, client chờ theo header cộng độ trễ giả ngẫu nhiên dưới 500 ms rồi thử lại một lần với cùng nội dung và khóa. Mã `409 INSUFFICIENT_SEATS` kết thúc yêu cầu. `first_status_counts` và `status_counts` lần lượt ghi kết quả lần đầu và lần cuối. `p95_ms` tính cả thời gian chờ thử lại. `success_p95_ms` chỉ tính lượt giữ ghế thành công. `all_seats_held_ms` là thời gian từ lúc phát tải tới phản hồi thành công cuối cùng khi giữ đủ 40 ghế. Vé ở trạng thái `HELD`, chưa thanh toán.
- `--regular-clients 20` thêm 20 yêu cầu trên 20 chuyến khác nhau, rải đều trong một giây. Mỗi đợt đo các chuyến thường riêng (`regular_alone`), sau đó cùng lúc với chuyến nóng (`regular_mixed`). Mỗi lần dùng chuyến mới. Đối chiếu từng phản hồi 201 với bộ `(booking_id, user_id, trip_id, request_key)` đã lưu, rồi kiểm tra số ghế từng chuyến. `pass` xác nhận tính nhất quán và không gặp phản hồi ngoài dự kiến. Cần đọc riêng tỷ lệ từ chối và độ trễ để đánh giá SLO.
- Mỗi JVM có 8 suất giao dịch, tối đa 2 cho mỗi chuyến và tối đa 6 cho các yêu cầu đã phải chờ theo chuyến. Có 168 chỗ chờ chung, trong đó tối đa 160 chỗ chờ ở bước lấy suất theo chuyến trên toàn JVM. Hạn chờ trước giao dịch là 500 ms. Điều chỉnh bằng `booking.max-in-flight-total`, `booking.max-in-flight-per-trip`, `booking.max-waiting` và `booking.admission-wait-ms`.
- `timers` tổng hợp chênh lệch bộ đếm Prometheus giữa hai lần thu thập ngoài khoảng phát tải hỗn hợp. Thời gian trung bình chờ suất, thực hiện giao dịch và lấy kết nối Hikari có mẫu số khác nhau. Số liệu Hikari gồm cả các kết nối ngoài luồng giữ ghế.
- Với `--regular-clients`, `regular_p95_within_budget` kiểm tra P95 ≤ 500 ms ở cả hai nhóm. `regular_p95_growth_pct` chỉ đo mức thay đổi. `pass` của trình phát tải kiểm tra đối soát và phản hồi. Dùng bộ chấm bên dưới để đánh giá SLO.
- Script đọc Prometheus trên loopback trước và sau mỗi đợt nóng, cộng chênh lệch giữa các JVM. `rejections` tính theo lần gọi, gồm cả chuyến thường khi đo hỗn hợp. `unattributed_503` ghi chênh lệch giữa số lần nhận 503 và bộ đếm. Xem `booking_hold_rejections_total` theo nhãn `reason` gồm `queue_full`, `queue_timeout` (chờ chuyến), `global_timeout` (chờ suất chung), `trip_full` và `global_full` (khi tắt chờ), `interrupted`, `db_lock`, `db_timeout`, `db_connection`. Hai timer Micrometer `booking.admission.wait` và `booking.hold.transaction` đo từng lần chờ và thời gian gọi nghiệp vụ có transaction. Không gắn nhãn theo tài khoản hoặc chuyến.

Khi chạy acceptance, `architecture.json` thống kê lớp của 9 module và kiểm tra tham chiếu giữa các package trong JAR. Thiếu module cho kết quả `UNKNOWN`, tham chiếu cấm cho kết quả `FAIL`. Chạy `mvn verify` để kiểm tra đầy đủ các quy tắc Spring Modulith, ArchUnit và đối chiếu quyền sở hữu bảng với schema sau migration.

### Chấm các đợt tranh ghế theo ASR-03

Dùng hai JAR khác nhau trên cùng PostgreSQL thử nghiệm. Khai báo `PGPASSWORD` cho DB local. Đặt đường dẫn bản đối chứng và bản cần đo trong `$jars`. Mỗi lượt dùng một thư mục mới.

- `--isolate` tách CPU cho JVM, tiến trình phát tải nóng và tiến trình phát tải thường. Cần ít nhất 8 CPU logic và hỗ trợ CPU affinity. Docker và hệ điều hành vẫn dùng chung máy.
- Giữ cùng cấu hình JVM, lịch gửi và số đợt cho cả hai bản. Bộ chấm từ chối hai JAR có cùng SHA-256, thiếu mã băm hợp lệ, thiếu hoặc khác danh sách profile, khác chế độ làm nóng HTTP, phân bổ CPU hay cấu hình tiếp nhận.

```powershell
$jars = @{ A = 'target/concurrency-p1/A.jar'; B = 'target/busbooking-0.0.1-SNAPSHOT.jar' }
$out = "target/hotspot-$(Get-Date -Format yyyyMMdd-HHmmss)"
foreach ($v in 'A','B') {
    python load-tests/scripts/run_hotspot_scaling.py --jar $jars[$v] --pg-port 55438 --clients 160 --regular-clients 20 --retry --isolate --request-timing --bursts 7 --backends 1 2 3 --output "$out/$v"
    if ($LASTEXITCODE) { throw "Kiểm tra dữ liệu thất bại ở bản $v" }
}
python load-tests/scripts/assess_hotspot.py "$out/A/summary.json" "$out/B/summary.json" --output "$out/comparison.json"
```

| Kết quả | Cách đọc |
|---|---|
| `burst_checks_pass` | `assess_hotspot.py` trả mã 1 nếu bản B có đợt sai đối soát, thiếu phản hồi, có 503 chưa giải thích, yêu cầu thường không giữ được ghế hoặc P95 thường vượt 500 ms ở nhóm riêng hay hỗn hợp. So sánh cùng số đợt cho 1, 2 và 3 JVM. |
| `failed_bursts` | Các đợt vi phạm theo từng tiêu chí. Đọc cả A và B, kể cả đợt đầu. |
| `shortage_consistent` | Với mỗi yêu cầu một ghế, không hủy hoặc hết hạn trong đợt, phản hồi `409 INSUFFICIENT_SEATS` yêu cầu tồn cuối đợt bằng 0. Từ chối `503` đúng hợp đồng có thể để lại ghế trống. |
| `request_bindings` | Cả ba nhóm phải có `request_bindings_verified=true`. Bộ chấm kiểm tra cả tài khoản, chuyến, khóa gửi lại và ID vé. Chỉ lưu kết quả đối soát trong báo cáo. |
| `diagnostics` | Mức tăng P95 theo cặp, các đợt tăng trên 20%, P99 nóng vượt 2 giây và thời gian giữ đủ ghế. `not_filled` ghi các đợt chưa giữ đủ. Các chỉ số này không quyết định mã thoát. |
| Phạm vi | Báo cáo riêng 503 nóng lần đầu và sau thử lại. Tỷ lệ từ chối theo mức tải và mức tăng thông lượng ASR-05 cần phép thử riêng. |

Để chấm lại báo cáo cũ, truyền hai tệp `summary.json` vào lệnh cuối và chọn tệp đầu ra mới. Công cụ tính lại P95 từ phân vị từng đợt. Báo cáo thiếu bằng chứng đối soát vé theo yêu cầu chỉ dùng để tham khảo và cần đo lại để nghiệm thu. Các công cụ local đọc ngưỡng P95 từ [acceptance.yaml](config/acceptance.yaml).

### Phân tích thời gian giữ ghế của chuyến thường

- `--request-timing` bật profile `request-timing` cùng `dev` để đo các bước giữ ghế trên chuyến thường.
- Dùng lại PostgreSQL thử nghiệm. Thư mục kết quả phải mới.

```powershell
$jar = "target/busbooking-0.0.1-SNAPSHOT.jar"
python load-tests/scripts/run_hotspot_scaling.py --jar $jar --pg-port 55438 --clients 160 --regular-clients 20 --retry --isolate --request-timing --bursts 7 --backends 1 2 3 --output target/timing
python load-tests/scripts/analyze_hold_timing.py target/timing/summary.json --output target/timing/deltas.json
```

| Trường (ms) | Phạm vi |
|---|---|
| `client_ms` | Từ lúc gọi HTTP đến khi đọc xong kết quả, gồm cả thử lại. `launch_lag_ms` đo riêng độ trễ phát tải. |
| `prepare`, `read` | Xử lý phía client trước khi gửi và sau khi có header. |
| `filters`, `jwt`, `principal`, `mvc` | Filter đầu vào, kiểm tra JWT, đọc tài khoản, phân quyền và xử lý MVC trước khi giữ ghế. |
| `principal_pool`, `tx_open_pool` | Lấy kết nối HikariCP. Thời gian này đã loại khỏi giai đoạn bao quanh. |
| `admission`, `tx_open`, `validate` | Tiếp nhận yêu cầu, mở giao dịch và kiểm tra đầu vào. |
| `precheck`, `idempotency`, `inventory`, `insert` | Kiểm tra ghế, xử lý khóa gửi lại, trừ ghế và tạo vé. |
| `commit`, `response` | Kết thúc giao dịch và trả quyền điều khiển cho controller, sau đó xử lý phản hồi đến cuối filter. |
| `residual` | Thời gian HTTP đến khi có header trừ thời gian trong filter. Gồm nhiều chi phí chưa tách được, có thể âm nếu header đến trước khi filter hoàn tất. |

Mỗi cặp dùng request theo thứ hạng P95 thực tế của từng nhóm (thứ 19 trong 20). `pairs_ms` là thời gian chạy cùng trừ chạy riêng, `mean_delta_ms` là trung bình các chênh lệch. Phân tích dừng nếu request P95 có thử lại hoặc lỗi. `--warm-regular` gọi `/readyz` trên từng phiên thường trước khi phát tải, chỉ dùng để chẩn đoán. Không gộp kết quả đó với nghiệm thu.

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

## 5. Tìm chuyến và khởi động nguội

Chạy [run_read_mix.py](scripts/run_read_mix.py) từ thư mục gốc với JAR và PostgreSQL 16 local như mục 3. Tài khoản `busbooking_test` cần quyền tạo DB và cài các extension của Flyway. Khai báo `PGPASSWORD` cho tiến trình thử nghiệm. Mỗi lượt tự tạo và xóa một DB tạm, giữ kết quả trong thư mục `--output` mới.

```powershell
$runner = @("run", "--isolated", "--no-project", "--python", "3.12",
    "--with-requirements", "load-tests/requirements-kaggle.txt", "--with", "aiohttp==3.14.3",
    "python", "-B", "load-tests/scripts/run_read_mix.py",
    "--jar", "target/busbooking-0.0.1-SNAPSHOT.jar", "--pg-port", "55438", "--client-cpus", "4")
uv @runner --output target/read-mix
uv @runner --seconds 0 --read-rate 510 --output target/read-headroom
foreach ($run in 1..3) {
    uv @runner --seconds 0 --output "target/read-cold-$run"
}
```

| Tham số | Ý nghĩa |
|---|---|
| `--client-cpus 4` | Tách 4 CPU logic cuối cho client, JVM dùng phần còn lại. Cần máy có hơn 4 CPU logic và hỗ trợ CPU affinity. Bỏ cờ để hệ điều hành tự lập lịch. |
| `--seconds 120` | Đo 120 giây sau 30 giây đầu ngay khi `/readyz` trả 200. Đặt bằng 0 để chỉ đo khởi động. |
| `--read-rate 50 / 200 / 500` | [Normal, High và Peak](ACCEPTANCE.md#các-mức-tải-phase-2) tương ứng với 1, 10 và 10 lượt giữ ghế/s. Mặc định 500 lượt đọc/s. |
| `--read-rate 510` | Gửi thêm 2% lượt đọc để kiểm tra thông lượng thực nhận. Giữ nguyên ngưỡng 500 lượt đọc và 10 lượt giữ ghế hoàn tất mỗi giây tính trung bình trong cửa sổ. |
| `--pair-only` | Dùng cả điểm đi và đến cho mọi lượt tìm. Mặc định chia đều cho cả cặp, từng đầu tuyến, ngày, không lọc và trang 2.000 không lọc. |
| `--vacuum` | Chạy `VACUUM (ANALYZE) trips` trên DB tạm sau khi nạp dữ liệu để đo riêng ảnh hưởng của bước bảo trì. Mặc định chỉ chạy `ANALYZE`. |

- **Dữ liệu** — 50.000 chuyến, 100 tuyến từ 10 điểm đi đến 10 điểm đến, 40 ghế/chuyến. Mỗi lượt giữ một ghế trên một chuyến riêng.
- **Lịch gửi** — Mặc định mỗi giây có 300 lượt tìm, 100 lượt xem chi tiết, 100 lượt lấy địa điểm và 10 lượt giữ ghế. Tính độ trễ từ lịch gửi tới khi kiểm tra xong phản hồi. Không gọi OpenAPI hay lấy mẫu JVM trong cửa sổ đo.
- **Đồng hồ** — Client kiểm tra lại thời điểm gửi bằng `perf_counter` sau khi chờ. Trên Windows, tiến trình yêu cầu độ phân giải 1 ms trong lúc đo rồi khôi phục khi kết thúc.
- **Kiểm chứng** — Kiểm tra thứ tự ID, tổng số dòng và số trang. Đối soát vé, tiền, khóa idempotency và tồn ghế sau khi dừng JVM.
- **Kết quả** — `summary.json` tách độ trễ theo lịch gửi và số phản hồi hoàn tất trong từng cửa sổ. Phản hồi sát ranh giới có thể hoàn tất ở cửa sổ sau. Mã thoát khác 0 nếu một cửa sổ thiếu thông lượng, vượt P95 đọc 300 ms hoặc giữ ghế 500 ms, thiếu mẫu, có lỗi, bộ tạo tải quá tải hoặc đối soát sai. P99 chỉ dùng để theo dõi.

### So sánh A/B

Dùng hai JAR riêng biệt với cùng hợp đồng API. B phải đọc được dữ liệu của A qua migration tiến tới phiên bản mới. Ví dụ trên máy có 16 CPU logic, với PostgreSQL 16 giới hạn 2 CPU, 2 GiB RAM.

```powershell
uv run --isolated --no-project --python 3.12 --with-requirements load-tests/requirements-kaggle.txt --with aiohttp==3.14.3 python -B load-tests/scripts/run_read_mix.py --jar target/read-ab/A.jar --candidate-jar target/read-ab/B.jar --pg-port 55438 --client-cpus 4 --vacuum --read-rate 500 --seconds 60 --output target/read-ab/paired
```

| Điều kiện | Quy ước |
|---|---|
| Thứ tự | Ba cặp `AB`, `BA`, `AB`. Mỗi lượt khởi động một JVM mới, `-Xmx512m`, múi giờ `Asia/Ho_Chi_Minh`. |
| Dữ liệu | A tạo schema và nạp fixture một lần. B chạy Flyway trên bản sao trước khi bấm giờ. Mỗi lượt dùng DB riêng sao từ mẫu tương ứng. Dùng cùng người dùng, chuyến, khóa idempotency, lịch gửi và cấu hình CPU. |
| Đo lường | Tách 30 giây đầu sau readiness và 60 giây tiếp theo. Ghi thêm thời gian đến readiness và độ trễ 10 lượt giữ ghế đầu theo thứ tự gửi. |
| Báo cáo | Mỗi lượt có `summary.json`. `comparison.json` chứa mã SHA-256, dữ liệu từng lượt và trung vị của các P95/P99 theo từng bản. Không gộp mẫu của các JVM. Kiểm tra `generator_valid`, `latency_pass`, `throughput_pass` và `reconciled` trước khi kết luận. |
| Đối chứng | Ở Peak Load, giữ mục tiêu hoàn tất 500 lượt đọc/s và 10 lượt giữ ghế/s. Đo riêng ở 510 lượt đọc/s nếu cần kiểm tra dư địa tại ranh giới cửa sổ. |

### A/B cho ghi dữ liệu và tranh ghế

Chạy sau khi kết thúc phép đo đọc. Dùng cùng PostgreSQL local và biến `PGPASSWORD` như trên.

```powershell
uv run --isolated --no-project --python 3.12 --with-requirements load-tests/requirements-kaggle.txt --with aiohttp==3.14.3 python -B -u load-tests/scripts/run_write_ab.py --jar target/db-ab/A.jar --candidate-jar target/db-ab/B.jar --pg-port 55438 --output target/db-ab/write
```

| Bước | Điều kiện |
|---|---|
| Chuẩn bị | Ba cặp AB, BA, AB. Mỗi lượt dùng JVM mới, 50.000 chuyến và 10.000 USER trên bản sao PostgreSQL riêng. |
| Ghi | 12 client chạy liên tục. Làm nóng 120 chu kỳ rồi đo 1.200 chu kỳ giữ → xác nhận → hủy, mỗi chu kỳ dùng một chuyến riêng. Chấm P95 ≤ 500 ms cho từng thao tác. Báo cáo chu kỳ/s và P99. |
| Đối soát | So ID, USER, chuyến, số tiền, trạng thái hủy, khóa idempotency và ghế hoàn lại trên DB trước khi đo tranh ghế. |
| Tranh ghế | Trên cùng JVM đã làm nóng, chạy ba đợt, mỗi đợt 160 USER tranh 40 ghế trên một chuyến mới. Gửi một lần, ghi riêng HTTP 201, 409 và 503. Đối soát vé, khóa và tồn ghế từng chuyến. |
| Kết quả | Mỗi lượt có JSON riêng. `comparison.json` lưu SHA-256, số liệu từng lượt và trung vị theo bản. Mã thoát phụ thuộc vào đối soát, phản hồi và P95 của ba thao tác ghi. `hotspot_filled` ghi việc giữ đủ ghế theo đợt. P95 tranh ghế tính trên mọi phản hồi rồi lấy trung vị trong từng JVM và giữa các JVM. |

Để chạy vòng dài trên máy 16 CPU logic, thêm `--warmup 1200 --cycles 4800 --client-cpus 4` và đổi thư mục đầu ra. JVM dùng 12 CPU logic, bộ tạo tải dùng 4 CPU logic. Giới hạn tổng số chu kỳ ở 40.000 để dành các chuyến riêng cho kiểm thử tranh ghế.

Nếu PostgreSQL đã nạp `pg_stat_statements`, script bật extension trên DB tạm và ghi số câu `SELECT` trực tiếp từ `bookings` và `UPDATE bookings` trong toàn bộ chu kỳ, gồm cả phần làm nóng. Bộ đếm theo mẫu SQL không bao gồm câu lệnh bắt đầu với `WITH`.

## Hợp đồng hiện tại

Bộ kiểm tải dùng DB trống với Flyway V1–V13. Fixture tạo tài khoản `USER` và `ADMIN`, băm SHA-256 trước BCrypt. `GUEST` chưa đăng nhập. [Danh sách API](../docs-improvement/05-api-design.md) có 44 thao tác. Bộ kiểm thử đo độ bao phủ của cả 44 thao tác, bao gồm `GET /api/auth/csrf`, `GET /api/admin/dashboard/summary` và `GET /api/admin/audit-logs`. Đăng ký trả `202`, đăng nhập đúng mật khẩu khi email chưa xác minh trả `403`. Phép đo baseline thuộc phiên bản trước. Cần chạy lại bài kiểm tải đầy đủ để đánh giá bản hiện tại.
