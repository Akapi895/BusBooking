# Kiểm thử hiệu năng BusBooking · Hướng dẫn thực thi

- [Mô hình ISTQB và 7 kịch bản kiến trúc](ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc)
- [1. Chọn bài kiểm thử](#1-chọn-bài-kiểm-thử)
- [2. Chạy trên Kaggle](#2-chạy-trên-kaggle)
- [So sánh Phase 1 và Phase 2](phase-comparison/README.md)

## 1. Chọn bài kiểm thử

Đọc [Performance Test Plan](ACCEPTANCE.md) trước khi chạy. [Chương 08](../docs-improvement/08-verification-and-validation.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) lưu kết quả đã đo. Giữ nguyên [baseline Phase 1](phase1-baseline/README.md) và [mốc kỹ thuật `919bcef`](results/phase2-before-after.json).

Chọn theo [câu hỏi kiến trúc](ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc). S1–S5 dùng 9 bài A/B. S6–S7 dùng riêng `acceptance` của Phase 2. Tên `mixed` của A/B chỉ phép đọc sau ghi trên cùng chuyến. Trong Locust, `mixed` phối hợp đọc, giữ ghế, lịch sử và hủy vé.

| Cần kiểm chứng | Công cụ | Đầu ra chính |
|---|---|---|
| S1–S5 · Đối chứng hai pha | [Bộ kiểm tải A/B](phase-comparison/README.md#chạy-theo-kịch-bản-kiến-trúc) · `suite.py` trên cùng cặp JAR | `suite.json`, `preflight.json` và `comparison.json` |
| Môi trường và luồng tối thiểu | [Notebook](notebook/busbooking-architecture-acceptance.ipynb) · `smoke` | `SMOKE_PASS` |
| S1 · Normal, High, Peak · ASR-03 | Notebook · `fixed` gọi [run_read_mix.py](scripts/run_read_mix.py) | 9 báo cáo, mỗi báo cáo có `cold` và `steady` |
| S2 · Tranh ghế · ASR-02 | Notebook · `fixed` gọi [run_hotspot_scaling.py](scripts/run_hotspot_scaling.py) với `--steady-state` và [assess_hotspot.py](scripts/assess_hotspot.py) | 3 cặp đo sau 30 giây tải Normal mỗi vòng và kết quả đối soát |
| S6 · Tìm ngưỡng và vượt tải | Notebook · `acceptance` | `searches.json`, `stages.json` và `recovery.jsonl` |
| S7 · Spike và phục hồi | Cùng phiên `acceptance`, sau S6 | `endurance.json` ghi tải tham chiếu, ba giai đoạn và kết quả phục hồi trước khi bắt đầu Soak |
| S5 · Endurance Phase 2 | Cùng phiên `acceptance`, sau S7 | `endurance.json` bổ sung kết quả tải dài |
| Tăng tải ghi, đọc sau ghi, hành trình USER và tranh ghế | [Kịch bản bổ sung](extended-scenarios.md) chạy trên cùng cặp JAR với bộ A/B | `summary.json` từng lượt và `comparison.json` |

**Đọc báo cáo**

- Chạy `python -B load-tests/phase-comparison/suite.py --plan` trong repo để xem danh mục S1–S7. Chạy S1–S5 trong kit A/B. Mặc định có 31 cặp đủ tải, gồm một cặp Soak. Smoke gồm 11 cặp rút gọn.
- Trong kit Kaggle Phase 2, đọc `summary.json` theo khóa `scenarios` và đối chiếu `REPORT.md`. `fixed` đo đến HELD. Kết quả A/B đo đến CONFIRMED.
- Với `acceptance`, S7 và S5 cần ngưỡng VU ổn định đã xác nhận từ S6. Thiếu ngưỡng thì ghi `NOT_MEASURED`. Trạng thái từng bài không thay thế `overall_status` hay kết luận toàn bộ ASR.

[ASR-02 · Ba cặp sau tải Normal](results/asr02-steady-78d0e088.csv) · Bộ chấm ghi `asr02_pair_pass`. Khi bật `--request-timing`, dùng JAR và bộ phát cùng phiên bản để ghép mã yêu cầu `asr02-…` với log `asr02_ns`.

[Peak và Hotspot sau khi cải thiện khởi động](results/kaggle-78d0e088.md) · [Hai bản Phase 2](results/kaggle-78d0e088-direct.csv) · [Đối chiếu với Phase 1 và đo bổ sung](results/kaggle-78d0e088.csv)

[Bảy kịch bản trước khi thay đổi warm-up](results/kaggle-b13d4d65.md) · [CSV từng lượt](results/kaggle-b13d4d65.csv)

[Kết quả trước tối ưu tại `102b973`](results/kaggle-102b973.md) · [CSV từng lượt](results/kaggle-102b973.csv)

[Tối ưu đặt vé trong Phase 2](results/booking-optimization.md) · So sánh trước và sau thay đổi ở Write, Peak và Hotspot.

**Notebook Kaggle** — Nghiệm thu Phase 2 với một JVM. Sau smoke, chạy `fixed` và `acceptance` theo từng phiên để lưu báo cáo riêng.

**Hotspot trên Windows** — Đặt thư mục `bin` của JDK 21 lên đầu `PATH`. Nếu `java` khởi chạy JVM qua tiến trình con, `run_hotspot_scaling.py` áp dụng CPU affinity và dừng cả cây tiến trình.

## 2. Chạy trên Kaggle

### 2.1. Chuẩn bị kit

Dùng JDK 21 và Python 3.12 trong môi trường riêng. Tại thư mục gốc repo, kiểm tra từng lệnh và dừng nếu có lỗi. Khi tái lập một bản đã đo, dùng đúng JAR theo SHA-256 thay cho bước build mới.

```powershell
git status --short
git rev-parse HEAD
mvn -B -DskipTests package
$jar = "target/busbooking-0.0.1-SNAPSHOT.jar"
Get-FileHash -Algorithm SHA256 -LiteralPath $jar
python -m pip install -r load-tests/requirements-kaggle.txt
python -B -m unittest discover -s load-tests/tests -v
python -B load-tests/scripts/package_kaggle.py --jar $jar
```

1. Ghi commit và SHA-256. Khi có thay đổi chưa commit, lưu cả diff để nhận diện đúng bản dựng. Unit test Python kiểm tra bộ công cụ. Kiểm tra CI hoặc `mvn verify` riêng cho ứng dụng.
2. Tạo **Private Kaggle Dataset** từ `load-tests/local-runs/busbooking-kaggle-kit.zip`. Kit chứa JAR, notebook, scripts, cấu hình, tests, hướng dẫn và `kit-manifest.json`. Giữ nguyên tên ZIP hoặc giải nén thành thư mục. Không tải `.env`, dump hay kết quả cũ.
3. Import [notebook](notebook/busbooking-architecture-acceptance.ipynb), chọn CPU (Accelerator None), bật Internet cho bootstrap và gắn dataset. Nếu có nhiều bộ dữ liệu, chỉ định `SOURCE_OVERRIDE` và `JAR_OVERRIDE`.
4. Kiểm tra thời gian phiên, CPU, RAM và đĩa. Ghi riêng cấu hình thực tế của từng phiên. Tài liệu dự án và baseline liên kết ngoài kit được đọc trong repo.

### 2.2. Kiểm tra môi trường

- Giữ `MODE = 'smoke'` và `OVERRIDES = {}`. Run All trên kernel mới. Notebook tạo môi trường Python riêng và khởi động PostgreSQL, Mailpit và JAR thuộc lượt thử.
- Kiểm tra đăng ký → OTP → xác minh → đăng nhập, quản lý danh mục, đặt và hủy vé. Chạy read, write, mixed với 1 VU, rồi open-write ở 2 yêu cầu/s. Mỗi bài đo 5 giây.
- Kiểm tra `summary.json` có `overall_status = SMOKE_PASS`, `fatal = null`, `cleanup_status = PASS` và mã thoát 0. `NOT_MEASURED` về năng lực là bình thường ở bước này.
- Đối chiếu `environment.json` với [cấu hình dự kiến](ACCEPTANCE.md#75-môi-trường-kiểm-thử). Nếu cần chọn PostgreSQL 16 đã cài, đặt `OVERRIDES = {"runtime": {"pg_bin": "/usr/lib/postgresql/16/bin"}}` trước khi chạy. Dùng cùng cấu hình cho smoke và acceptance.

### 2.3. Đo tải cố định và tranh ghế

1. Sau `SMOKE_PASS`, đặt `MODE = 'fixed'` rồi Run All từ đầu. Notebook khởi động PostgreSQL và JDK dành cho lượt thử, chạy các bài nối tiếp và tự dừng dịch vụ khi kết thúc.
2. Mỗi vòng chạy Normal, High, Peak và một cặp tranh ghế. Cấu hình gốc chạy 3 vòng, mỗi bài tải cố định có 30 giây đầu và 120 giây tiếp theo. Mỗi lượt dùng một JVM và DB mới.
3. Đọc `fixed-trials.json`, `round-*/{normal,high,peak}/summary.json` và `round-*/hotspot/assessment.json`. `FIXED_PASS` yêu cầu đủ 12 lượt đạt và cleanup đã xác nhận. Khi phát hiện sai dữ liệu, runner dừng, giữ kết quả đã thu và xuất ZIP.
4. Khi cần chẩn đoán một mức, gọi [run_read_mix.py](scripts/run_read_mix.py) trên PostgreSQL tạm. Ví dụ `--read-rate 510` là bài riêng với 510 lượt đọc/s phát vào để kiểm tra dư địa. Ghi riêng cấu hình và kết quả.

### 2.4. Tìm ngưỡng và kiểm tra độ ổn định

1. Dùng phiên mới, cùng kit. Đặt `MODE = 'acceptance'` rồi Run All từ đầu. Không chạy lại cell thực thi với cùng `RUN`.
2. Kiểm tra [cấu hình](config/acceptance.yaml) và `config.json` đã hợp nhất. Notebook chạy kiểm thử Python trước khi khởi động hệ thống. Ghi nhận cấu hình thực tế trước khi so sánh.
3. Kiểm tra kiến trúc 9 module, Flyway V1–V13 và độ bao phủ API. Xem [danh sách ca](scripts/bbtest/acceptance.py) về nghiệp vụ, phân quyền, đồng thời, rollback, thử lại, gián đoạn SMTP và PostgreSQL. Fault injection chỉ tác động đến dịch vụ tạm của suite.
4. Theo dõi lần lượt read, write, mixed, hotspot. Tải ZIP checkpoint sau phần chức năng và sau từng workload. Kiểm tra thời gian còn lại trước spike, phục hồi, soak và bài ghi theo lịch.
5. Đối chiếu [cách xác nhận ngưỡng](ACCEPTANCE.md#cách-tìm-ngưỡng-và-đo-tải-dài) và từng trạng thái. Runner có thể tiếp tục thu bằng chứng khi một nhóm thất bại. Ghi riêng các lượt có JFR.

### 2.5. Đọc và lưu kết quả

| Kết quả | Cách xử lý |
|---|---|
| `SMOKE_PASS` | Môi trường đã qua kiểm tra tối thiểu. Chưa xác nhận năng lực. |
| `generator_valid=false`, `GENERATOR_LIMITED` | Kiểm tra CPU, quota, worker và trễ lịch. Chưa xác định được giới hạn backend. |
| `CORRECTNESS_FAILURE` hoặc đối soát sai | Dừng tăng tải, giữ journal, phản hồi và chỉ số. Không công bố mức đạt. |
| `SLO_BREACH`, `OVERLOAD` | Phân biệt lượt cố ý vượt ngưỡng với lượt nghiệm thu bình thường. Kiểm tra phục hồi trước khi kết luận. |
| Thiếu `throughput_pass` dù `latency_pass=true` | Kiểm tra số yêu cầu hợp lệ sau drain theo nhóm được lên lịch. `wall_clock_throughput_pass` ghi riêng số hoàn tất trước biên cửa sổ. |
| `FIXED_PASS` | Đủ ba vòng Normal, High, Peak và tranh ghế theo tiêu chí tự động. |
| `FIXTURE_EXHAUSTED`, `BUDGET_EXHAUSTED`, `INCOMPLETE`, `UNKNOWN` | Nêu rõ giới hạn. Chưa thể chốt phần thiếu. |
| `PASS_WITH_DECLARED_LIMITATIONS` | Suite acceptance đạt điều kiện tự động trong phạm vi đã công bố. Đọc riêng báo cáo `fixed` và bằng chứng độ mới dữ liệu. |
| `FAIL_OR_INCOMPLETE` hoặc exit 2 | Đọc `fatal.json` nếu có, tìm ca trượt hoặc bằng chứng thiếu. Phân biệt lỗi hệ thống với lỗi môi trường. |

| Bằng chứng notebook | Tệp cần giữ |
|---|---|
| Nhận diện | `environment.json`, `harness-identity.json`, `config.json`, `fixture.json` |
| Nghiệp vụ | `acceptance.json`, `acceptance-http.jsonl`, `endpoint-coverage.json`, `architecture.json` |
| Từng lượt | `stages/*/result.json`, `resources.jsonl`, `worker-*-history.jsonl`, `bookings-*.csv` |
| Ngưỡng và phục hồi | `searches.json`, `recovery.jsonl`, `endurance.json`, `open-model.json` |
| Tổng hợp | `REPORT.md`, `summary.json`, `stage-summary.csv`, `throughput.svg`, `bottlenecks.json` và ZIP |

Tải ZIP từ cell cuối hoặc Kaggle Output. Kiểm tra nội dung trước khi chia sẻ. Chuyển các kết luận đã duyệt sang [mẫu báo cáo](ACCEPTANCE.md#mẫu-báo-cáo-kết-thúc). Đồ thị thể hiện RPS hoàn tất, có thể bao gồm phản hồi từ chối. `bottlenecks.json` nêu giả thuyết cần kiểm chứng.

### 2.6. Xử lý gián đoạn

- Nếu thiếu `ensurepip` hoặc `wrapt`, kiểm tra phiên bản kit và [bootstrap](scripts/bootstrap_environment.py). Công cụ tạo venv bằng `with_pip=False` và cài gói vào venv. Kiểm tra import từ interpreter của venv.
- Nếu có nhiều JAR, chọn đúng file thực thi theo hash. Kiểm tra cổng, môi trường và log khởi động trước khi chạy lại. Không dùng `.jar.original`.
- Nếu kernel bị dừng đột ngột, giữ checkpoint cuối. Chỉ xuất lại từ thư mục đã có sau khi runner dừng. Dùng Python của venv và thay đường dẫn bên dưới. Đợt mới phải có thư mục kết quả mới.

```bash
python -B scripts/export_results.py /kaggle/working/acceptance-TEN_LUOT_CHAY
```
