# Kiểm thử hiệu năng BusBooking · Hướng dẫn thực thi

- [Mô hình ISTQB và 8 kịch bản kiến trúc](ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc)
- [1. Chọn bài kiểm thử](#1-chọn-bài-kiểm-thử)
  - [Kết quả Kaggle](#kết-quả-kaggle)
- [2. Chạy trên Kaggle](#2-chạy-trên-kaggle)
- [Kiểm thử hiệu năng so sánh (Comparative Performance Testing)](phase-comparison/README.md)

## 1. Chọn bài kiểm thử

[`ACCEPTANCE.md`](ACCEPTANCE.md) quy định mức tải và SLO. [Chương 08](../docs-improvement/08-verification-and-validation.md#84-đánh-giá-hiệu-năng) tổng hợp kết quả và giới hạn phép đo.

**[Nguồn tham chiếu kiểm tải](ACCEPTANCE.md#1-tổng-quan)**

- **Quy trình và thiết kế** · [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) · [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) · [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33)
- **Đo lường và so sánh** · [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) · [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) · [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html)

| Mục tiêu | Chế độ | Đọc kết quả |
|---|---|---|
| Kiểm tra môi trường | `smoke` | `SMOKE_PASS`, không dùng để kết luận hiệu năng |
| So sánh Phase 1 và Phase 2 | [`suite.py`](phase-comparison/README.md#chạy-theo-kịch-bản-kiến-trúc) · S1–S4 | 18 cặp cùng lịch tải, đặt vé đến `CONFIRMED`. Xem `paired_p95` trong `suite.json`. |
| Nghiệm thu giữ ghế trên Phase 2 | `fixed` · S1, S2 | 9 lượt tải cố định và 3 cặp tranh ghế đến `HELD`. Chấm ASR-02 bằng `scenarios.S2.status`. |
| Đo khả năng mở rộng | `scalability` · S8 | [24 lượt User, Transaction, Data](ACCEPTANCE.md#s8--scalability-testing) trong `scenarios.S8.series` |
| Tìm ngưỡng, đo tải dài và phục hồi | `acceptance` · S6, sau đó S5 và S7 tùy chọn | `searches.json`, `stages.json`, `endurance.json`, `recovery.jsonl` |
| So sánh Soak khi cần | `suite.py --group supplementary` | 1 cặp S5, mỗi pha 60 phút |

### Kết quả Kaggle

| Phạm vi | Kết quả | Dữ liệu |
|---|---|---|
| S1–S4 · Hai phiên bản | 15/18 cặp hợp lệ. Phase 1 dừng sớm ở Peak. | [Cặp đo](results/kaggle-1d9940a/pairs.csv) · [P95](results/kaggle-1d9940a/comparison.csv) · [Đối soát](results/kaggle-1d9940a/reconciliation.csv) |
| S1–S2 · Phase 2 | 12/12 lượt đạt, gồm 3/3 cặp ASR-02. | [Fixed](results/kaggle-1d9940a/fixed.csv) · [ADR](results/kaggle-1d9940a/adr.csv) |
| S5–S7 · Phase 2 | Soak 60 phút không lỗi. Chưa chốt ngưỡng S6. Spike vượt SLO tại đỉnh rồi phục hồi. | [Các giai đoạn](results/kaggle-1d9940a/stages.csv) |
| S8 · `007bf3bc` | 24/24 lượt đạt trên ba trục. Ở 200 VU, P95 đọc/ghi 39/49 ms. Không lỗi khi đo, 1 lỗi 503 trước đo. | [Chấm lại](results/kaggle-s8-007bf3bc-evaluation.csv) · [Ba trục](../docs-improvement/08-verification-and-validation.md#s8--khả-năng-mở-rộng) |

<details>
<summary>Tùy chọn chạy và cách đọc báo cáo</summary>

- `python -B load-tests/phase-comparison/suite.py --plan` in lịch mặc định 18 cặp (6 khi smoke). `--group all --diagnostics` mở rộng lên 31 cặp (11 khi smoke). S4 mặc định chạy High, dùng `--journey-levels normal high peak` để đo cả ba mức.
- [Đối chứng ADR](phase-comparison/README.md#kiểm-chứng-adr-trên-phase-2) dùng `adr.py` đo cache và đăng nhập ngoài 18 cặp.
- [S3 `mixed`](extended-scenarios.md) kiểm tra đọc sau ghi trên cùng chuyến. Locust `mixed` kết hợp đọc, giữ ghế, xác nhận, lịch sử và hủy vé.
- Phase 2 dùng `summary.json` và `REPORT.md`. Thiếu ngưỡng S6 cho S5/S7 ghi `NOT_MEASURED`. Bài không chọn ghi `NOT_REQUESTED`.
- Đối chiếu `suite.json` với `preflight.json` và `comparison.json`. `paired_p95` là trung vị tỷ lệ giảm P95 theo cặp hợp lệ.
- ASR-02 chỉ chấm bằng `fixed` tại `scenarios.S2.status`. Dùng `steady-hold` để chẩn đoán.
- `--request-timing` ghép mã `asr02-…` với log `asr02_ns`. Dùng JAR và bộ phát cùng phiên bản.
- Kaggle dùng một JVM. Sau smoke, chạy mỗi chế độ trong một phiên riêng.
- Hotspot trên Windows cần `bin` của JDK 21 ở đầu `PATH`.

</details>

<details>
<summary>Chấm lại S8 từ ZIP gốc</summary>

- [Cách chấm](ACCEPTANCE.md#s8--scalability-testing) · `counts.passed` theo SLO và `counts.strict_passed` theo cách chấm gốc. Tách `early_500`, `early_503` khỏi `measured_errors`.
- `scenarios.S8.series` tổng hợp theo mức tải. Xem từng thao tác tại `result.evaluation` trong `scalability/NN.json`.
- Từ thư mục gốc, dùng ZIP A và B cùng JAR, cấu hình, bộ phát. Chọn tên CSV mới.

```powershell
python load-tests/scripts/evaluate_s8.py session-a.zip session-b.zip --output s8-evaluation.csv
```

CSV ghi `recorded_status` (gốc), `strict_status` (chấm lại theo quy tắc gốc), `slo_status` (SLO ổn định) và `max_error_ratio` (0–1).

[Chấm lại 9e29318b](results/kaggle-s8-9e29318b-evaluation.csv) · [d9549ecd](results/kaggle-s8-d9549ecd-evaluation.csv) · [a59ca155](results/kaggle-s8-a59ca155-evaluation.csv) · [So sánh](results/kaggle-s8-a59ca155-comparison.csv) · [Chẩn đoán](results/kaggle-s8-a59ca155-diagnostics.csv)

</details>

<details>
<summary>Dữ liệu theo phiên bản</summary>

- [Baseline Phase 1](phase1-baseline/README.md) · [Mốc kỹ thuật `919bcef`](results/phase2-before-after.json)
- S8 · [Ban đầu](results/kaggle-1d9940a/scalability.csv) · [`58c295db`](results/kaggle-s8-58c295db.csv) · [`9e29318b`](results/kaggle-s8-9e29318b.csv) · [`d9549ecd`](results/kaggle-s8-d9549ecd.csv)
- [ASR-02 · Ba cặp sau tải Normal](results/asr02-steady-78d0e088.csv)
- [Peak và Hotspot sau khi cải thiện khởi động](results/kaggle-78d0e088.md) · [Hai bản Phase 2](results/kaggle-78d0e088-direct.csv) · [Đối chiếu với Phase 1 và đo bổ sung](results/kaggle-78d0e088.csv)
- [Bảy kịch bản trước khi thay đổi warm-up](results/kaggle-b13d4d65.md) · [CSV từng lượt](results/kaggle-b13d4d65.csv)
- [Kết quả trước tối ưu tại `102b973`](results/kaggle-102b973.md) · [CSV từng lượt](results/kaggle-102b973.csv)
- [Tối ưu đặt vé trong Phase 2](results/booking-optimization.md) · So sánh trước và sau thay đổi ở Write, Peak và Hotspot.
- [Đối chứng kiểm soát tiếp nhận](results/admission-78d0e088.md) · [Các lượt so sánh trước khi tích hợp](results/kaggle-comparison-2026-12.csv)

</details>

## 2. Chạy trên Kaggle

- **Tự động** · [Điều phối nhiều phiên Kaggle](phase-comparison/README.md#điều-phối-kaggle) với cùng cặp JAR, giới hạn số phiên đồng thời và thu bằng chứng sau từng phiên.
- **Thủ công** · Dùng notebook bên dưới để chạy từng chế độ độc lập.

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

| Tùy chọn | Cách dùng |
|---|---|
| `CAPACITY_HINT` | Đường dẫn đến ZIP nghiệm thu Mixed trước trong Kaggle Input. Để trống để bắt đầu từ 20 VU. CLI tương ứng là `run_acceptance.py --capacity-hint PATH`. |
| `searches.json` | Đọc `mixed.start` để biết mức khởi đầu và lý do quay về cấu hình mặc định. `mixed.calibration` ghi số worker, VU và trạng thái hiệu chuẩn. |
| S8 | [Chạy lại có chọn lọc](ACCEPTANCE.md#chạy-lại-có-chọn-lọc-trong-s8) trong cùng phiên. Xem `invalid_attempts` trong `summary.json` và `previous` trong từng kết quả. |

1. Dùng phiên mới, cùng kit. Đặt `MODE = 'acceptance'` rồi Run All từ đầu. Không chạy lại cell thực thi với cùng `RUN`.
2. Kiểm tra [cấu hình](config/acceptance.yaml) và `config.json` đã hợp nhất. Notebook chạy kiểm thử Python trước khi khởi động hệ thống. Ghi nhận cấu hình thực tế trước khi so sánh.
3. Kiểm tra kiến trúc 9 module, Flyway V1–V5 và độ bao phủ API. Xem [danh sách ca](scripts/bbtest/acceptance.py) về nghiệp vụ, phân quyền, đồng thời, rollback, thử lại, gián đoạn SMTP và PostgreSQL. Fault injection chỉ tác động đến dịch vụ tạm của suite.
4. Theo dõi Mixed, sau đó Soak 60 phút khi có ngưỡng Mixed hợp lệ. Tải ZIP checkpoint sau phần chức năng và từng workload.
5. Đối chiếu [cách xác nhận ngưỡng](ACCEPTANCE.md#cách-tìm-ngưỡng-và-đo-tải-dài) và từng trạng thái. Runner có thể tiếp tục thu bằng chứng khi một nhóm thất bại. Ghi riêng các lượt có JFR.

| Phạm vi Phase 2 | Thiết lập trước khi chạy notebook |
|---|---|
| S8 riêng | `MODE = 'scalability'`, giữ `OVERRIDES = {}` và dùng phiên CPU riêng |
| S6 Mixed và S5 mặc định | `MODE = 'acceptance'`, giữ `OVERRIDES = {}` |
| S6 Mixed và Write, sau đó S5 | `OVERRIDES = {'workloads': ['mixed', 'write']}` trong chế độ `acceptance` |
| Chỉ S6 | `OVERRIDES = {'supplementary': ['S6']}` trong chế độ `acceptance` |
| S6 và Spike, bỏ Soak | `OVERRIDES = {'supplementary': ['S6', 'S7']}` trong chế độ `acceptance` |
| Toàn bộ nhóm bổ sung | `OVERRIDES = {'supplementary': ['S6', 'S7', 'S5'], 'workloads': ['mixed', 'write', 'read', 'hotspot']}` trong chế độ `acceptance` |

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
| `SCALABILITY_PASS` | Đủ 24 lượt S8 hợp lệ, đối soát đúng, đạt SLO ổn định và dọn môi trường thành công. Xem thêm kết quả gốc, lỗi khởi động và P99. |
| `SUPPLEMENTARY_PASS` | Đạt trong phạm vi đã chọn. Các bài bỏ qua không được tính là đạt. |
| `PASS_WITH_DECLARED_LIMITATIONS` | Suite acceptance đạt điều kiện tự động trong phạm vi đã công bố. Đọc riêng báo cáo `fixed` và bằng chứng độ mới dữ liệu. |
| `FAIL_OR_INCOMPLETE` hoặc exit 2 | Đọc `fatal.json` nếu có, tìm ca trượt hoặc bằng chứng thiếu. Phân biệt lỗi hệ thống với lỗi môi trường. |

| Bằng chứng notebook | Tệp cần giữ |
|---|---|
| Nhận diện | `environment.json`, `harness-identity.json`, `config.json`, `fixture.json` |
| Nghiệp vụ | `acceptance.json`, `acceptance-http.jsonl`, `endpoint-coverage.json`, `architecture.json`. Xem [20 ca bắt buộc và cách kiểm tra khi có lỗi](ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập). |
| Từng lượt | `stages/*/result.json`, `resources.jsonl`, `worker-*-history.jsonl`, `bookings-*.csv` |
| Ngưỡng và phục hồi | `searches.json`, `recovery.jsonl`, `endurance.json`, `open-model.json` |
| Tổng hợp | `REPORT.md`, `summary.json`, `stage-summary.csv`, `throughput.svg`, `bottlenecks.json` và ZIP |

**Đối soát Locust sau khi dừng**

- Sau khi worker dừng phát và xử lý xong yêu cầu đang chờ, kiểm tra `stats.drained`, `stats.pending` và `oracle.status`.
- So sánh `oracle.committed`, `acknowledged` và `journal_acknowledgements` trên cả lượt, gồm thời gian làm nóng.
- Xem `oracle.idempotency_mismatches`, `oracle.booking_states`, `stats.endpoints` và `error_codes`. Loại lượt dừng sớm khi tính RPS ổn định.

Tải ZIP từ cell cuối hoặc Kaggle Output. Kiểm tra nội dung trước khi chia sẻ. Chuyển các kết luận đã duyệt sang [mẫu báo cáo](ACCEPTANCE.md#mẫu-báo-cáo-kết-thúc). Đồ thị thể hiện RPS hoàn tất, có thể bao gồm phản hồi từ chối. `bottlenecks.json` nêu giả thuyết cần kiểm chứng.

### 2.6. Xử lý gián đoạn

- Nếu thiếu `ensurepip` hoặc `wrapt`, kiểm tra phiên bản kit và [bootstrap](scripts/bootstrap_environment.py). Công cụ tạo venv bằng `with_pip=False` và cài gói vào venv. Kiểm tra import từ interpreter của venv.
- Nếu có nhiều JAR, chọn đúng file thực thi theo hash. Kiểm tra cổng, môi trường và log khởi động trước khi chạy lại. Không dùng `.jar.original`.
- Nếu kernel bị dừng đột ngột, giữ checkpoint cuối. Chỉ xuất lại từ thư mục đã có sau khi runner dừng. Dùng Python của venv và thay đường dẫn bên dưới. Đợt mới phải có thư mục kết quả mới.

```bash
python -B scripts/export_results.py /kaggle/working/acceptance-TEN_LUOT_CHAY
```
