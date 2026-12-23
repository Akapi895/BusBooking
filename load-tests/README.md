# Kiểm thử hiệu năng BusBooking · Hướng dẫn thực thi

- [Mô hình ISTQB và 8 kịch bản kiến trúc](TEST-PLAN.md#ma-trận-kịch-bản-kiến-trúc)
- [1. Chọn bài kiểm thử](#1-chọn-bài-kiểm-thử)
  - [Đọc kết quả](#đọc-kết-quả)
- [2. Chạy trên Kaggle](#2-chạy-trên-kaggle)
- [Kiểm thử hiệu năng so sánh (Comparative Performance Testing)](comparison/README.md)

| Thư mục | Nội dung |
|---|---|
| `config/` · `runner/` | Cấu hình, kịch bản và tiêu chí nghiệm thu Phase 2 |
| `comparison/` | So sánh theo cặp trên hai JAR |
| `tools/` | Đóng gói Kaggle, phân tích, chẩn đoán và diễn tập phục hồi |
| `tests/` | Kiểm thử runner và bộ so sánh |
| `notebook/` · `sql/` | Notebook Kaggle và kiểm tra kế hoạch truy vấn |
| `results/` · `local-runs/` | Bằng chứng đã công bố và đầu ra tạm không đưa vào Git |

## 1. Chọn bài kiểm thử

[`TEST-PLAN.md`](TEST-PLAN.md) quy định mức tải và SLO. [Báo cáo S1–S8](RESULTS.md) trình bày kết quả chi tiết. [Chương 08](../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) kết luận theo từng tiêu chí ASR.

**[Nguồn tham chiếu kiểm tải](TEST-PLAN.md#1-tổng-quan)**

- **Quy trình và thiết kế** · [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) · [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) · [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33)
- **Đo lường và so sánh** · [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) · [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) · [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html)

| Mục tiêu | Chế độ | Đọc kết quả |
|---|---|---|
| Kiểm tra môi trường | `smoke` | `SMOKE_PASS`, không dùng để kết luận hiệu năng |
| So sánh Phase 1 và Phase 2 | [`suite.py`](comparison/README.md#chạy-theo-kịch-bản-kiến-trúc) · S1–S4 | 18 cặp cùng lịch tải, đặt vé đến `CONFIRMED`. Xem `paired_p95` trong `suite.json`. |
| Nghiệm thu giữ ghế trên Phase 2 | `fixed` · S1, S2 | 9 lượt tải cố định và 3 cặp tranh ghế đến `HELD`. Chấm ASR-02 bằng `scenarios.S2.status`. |
| Đo khả năng mở rộng | `scalability` · S8 | [24 lượt User, Transaction, Data](TEST-PLAN.md#s8--scalability-testing) trong `scenarios.S8.series` |
| Tìm ngưỡng, đo tải dài và phục hồi | `acceptance` · S6, sau đó S5 và S7 tùy chọn | `searches.json`, `stages.json`, `endurance.json`, `recovery.jsonl` |
| So sánh Soak khi cần | `suite.py --group supplementary` | 1 cặp S5, mỗi pha 60 phút |

### Đọc kết quả

[Báo cáo S1–S8](RESULTS.md) phân biệt lịch mặc định 18 cặp và chiến dịch 60 cặp. Xem [dữ liệu theo phiên bản](RESULTS.md#dữ-liệu-theo-phiên-bản).

<details>
<summary>Tùy chọn chạy và cách đọc báo cáo</summary>

- `python -B load-tests/comparison/suite.py --plan` in lịch mặc định 18 cặp (6 khi smoke). `--group all --diagnostics` mở rộng lên 31 cặp (11 khi smoke). S4 mặc định chạy High, dùng `--journey-levels normal high peak` để đo cả ba mức.
- [Đối chứng ADR](comparison/README.md#kiểm-chứng-adr-trên-phase-2) dùng `adr.py` đo cache và đăng nhập ngoài 18 cặp.
- [S3 `mixed`](TEST-PLAN.md#biến-thể-trên-cùng-cặp-jar) kiểm tra đọc sau ghi trên cùng chuyến. Locust `mixed` kết hợp đọc, giữ ghế, xác nhận, lịch sử và hủy vé.
- Phase 2 dùng `summary.json` và `REPORT.md`. Thiếu ngưỡng S6 cho S5/S7 ghi `NOT_MEASURED`. Bài không chọn ghi `NOT_REQUESTED`.
- Đối chiếu `suite.json` với `preflight.json` và `comparison.json`. `paired_p95` báo Mean ± Std của P95 từng pha và mức giảm tính riêng từng cặp hợp lệ.
- ASR-02 chỉ chấm bằng `fixed` tại `scenarios.S2.status`. Dùng `steady-hold` để chẩn đoán.
- `--request-timing` ghép mã `asr02-…` với log `asr02_ns`. Dùng JAR và bộ phát cùng phiên bản.
- Kaggle dùng một JVM. Sau smoke, chạy mỗi chế độ trong một phiên riêng.
- Hotspot trên Windows cần `bin` của JDK 21 ở đầu `PATH`.

</details>

<details>
<summary>Chấm lại S8 từ ZIP gốc</summary>

- [Cách chấm](TEST-PLAN.md#s8--scalability-testing) · `counts.passed` theo SLO và `counts.strict_passed` theo cách chấm gốc. Tách `early_500`, `early_503` khỏi `measured_errors`.
- `scenarios.S8.series` tổng hợp theo mức tải. Xem từng thao tác tại `result.evaluation` trong `scalability/NN.json`.
- Từ thư mục gốc, dùng ZIP A và B cùng JAR, cấu hình, bộ phát. Chọn tên CSV mới.

```powershell
python load-tests/tools/analysis/evaluate_s8.py session-a.zip session-b.zip --output s8-evaluation.csv
```

CSV ghi `recorded_status` (gốc), `strict_status` (chấm lại theo quy tắc gốc), `slo_status` (SLO ổn định) và `max_error_ratio` (0–1).

</details>

## 2. Chạy trên Kaggle

- **Tự động** · [Điều phối nhiều phiên Kaggle](comparison/README.md#điều-phối-kaggle) với cùng cặp JAR, giới hạn số phiên đồng thời và thu bằng chứng sau từng phiên.
- **Thủ công** · Dùng notebook bên dưới để chạy từng chế độ độc lập.

### 2.1. Chuẩn bị kit

Dùng JDK 21 và Python 3.12 trong môi trường riêng. Tại thư mục gốc repo, kiểm tra từng lệnh và dừng nếu có lỗi. Khi tái lập một bản đã đo, dùng đúng JAR theo SHA-256 thay cho bước build mới.

```powershell
git status --short
git rev-parse HEAD
mvn -B -DskipTests package
$jar = "target/busbooking-0.0.1-SNAPSHOT.jar"
Get-FileHash -Algorithm SHA256 -LiteralPath $jar
python -m pip install -r load-tests/requirements.txt
python -B -m unittest discover -s load-tests/tests/runner -v
python -B load-tests/tools/kaggle/package_kaggle.py --jar $jar
```

1. Ghi commit và SHA-256. Khi có thay đổi chưa commit, lưu cả diff để nhận diện đúng bản dựng. Unit test Python kiểm tra bộ công cụ. Kiểm tra CI hoặc `mvn verify` riêng cho ứng dụng.
2. Tạo **Private Kaggle Dataset** từ `load-tests/local-runs/busbooking-kaggle-kit.zip`. Kit chứa JAR, notebook, scripts, cấu hình, tests, hướng dẫn và `kit-manifest.json`. Giữ nguyên tên ZIP hoặc giải nén thành thư mục. Không tải `.env`, dump hay kết quả cũ.
3. Import [notebook](notebook/busbooking-architecture-acceptance.ipynb), chọn CPU (Accelerator None), bật Internet cho bootstrap và gắn dataset. Nếu có nhiều bộ dữ liệu, chỉ định `SOURCE_OVERRIDE` và `JAR_OVERRIDE`.
4. Kiểm tra thời gian phiên, CPU, RAM và đĩa. Ghi riêng cấu hình thực tế của từng phiên. Tài liệu dự án và baseline liên kết ngoài kit được đọc trong repo.

### 2.2. Kiểm tra môi trường

- Giữ `MODE = 'smoke'` và `OVERRIDES = {}`. Run All trên kernel mới. Notebook tạo môi trường Python riêng và khởi động PostgreSQL, Mailpit và JAR thuộc lượt thử.
- Kiểm tra đăng ký → OTP → xác minh → đăng nhập, quản lý danh mục, đặt và hủy vé. Chạy read, write, mixed với 1 VU, rồi open-write ở 2 yêu cầu/s. Mỗi bài đo 5 giây.
- Kiểm tra `summary.json` có `overall_status = SMOKE_PASS`, `fatal = null`, `cleanup_status = PASS` và mã thoát 0. `NOT_MEASURED` về năng lực là bình thường ở bước này.
- Đối chiếu `environment.json` với [cấu hình dự kiến](TEST-PLAN.md#75-môi-trường-kiểm-thử). Nếu cần chọn PostgreSQL 16 đã cài, đặt `OVERRIDES = {"runtime": {"pg_bin": "/usr/lib/postgresql/16/bin"}}` trước khi chạy. Dùng cùng cấu hình cho smoke và acceptance.

### 2.3. Đo tải cố định và tranh ghế

1. Sau `SMOKE_PASS`, đặt `MODE = 'fixed'` rồi Run All từ đầu. Notebook khởi động PostgreSQL và JDK dành cho lượt thử, chạy các bài nối tiếp và tự dừng dịch vụ khi kết thúc.
2. Mỗi vòng chạy Normal, High, Peak và một cặp tranh ghế. Cấu hình gốc chạy 3 vòng, mỗi bài tải cố định có 30 giây đầu và 120 giây tiếp theo. Mỗi lượt dùng một JVM và DB mới.
3. Đọc `fixed-trials.json`, `round-*/{normal,high,peak}/summary.json` và `round-*/hotspot/assessment.json`. `FIXED_PASS` yêu cầu đủ 12 lượt đạt và cleanup đã xác nhận. Khi phát hiện sai dữ liệu, runner dừng, giữ kết quả đã thu và xuất ZIP.
4. Khi cần chẩn đoán một mức, gọi [run_read_mix.py](tools/diagnostics/run_read_mix.py) trên PostgreSQL tạm. Ví dụ `--read-rate 510` là bài riêng với 510 lượt đọc/s phát vào để kiểm tra dư địa. Ghi riêng cấu hình và kết quả.

### 2.4. Tìm ngưỡng và kiểm tra độ ổn định

| Tùy chọn | Cách dùng |
|---|---|
| `CAPACITY_HINT` | Đường dẫn đến ZIP nghiệm thu Mixed trước trong Kaggle Input. Để trống để bắt đầu từ 20 VU. CLI tương ứng là `run_acceptance.py --capacity-hint PATH`. |
| `searches.json` | Đọc `mixed.start` để biết mức khởi đầu và lý do quay về cấu hình mặc định. `mixed.calibration` ghi số worker, VU và trạng thái hiệu chuẩn. |
| S8 | [Chạy lại có chọn lọc](TEST-PLAN.md#chạy-lại-có-chọn-lọc-trong-s8) trong cùng phiên. Xem `invalid_attempts` trong `summary.json` và `previous` trong từng kết quả. |

1. Dùng phiên mới, cùng kit. Đặt `MODE = 'acceptance'` rồi Run All từ đầu. Không chạy lại cell thực thi với cùng `RUN`.
2. Kiểm tra [cấu hình](config/acceptance.yaml) và `config.json` đã hợp nhất. Notebook chạy kiểm thử Python trước khi khởi động hệ thống. Ghi nhận cấu hình thực tế trước khi so sánh.
3. Kiểm tra kiến trúc 9 module, Flyway V1–V5 và độ bao phủ API. Xem [danh sách ca](runner/bbtest/acceptance.py) về nghiệp vụ, phân quyền, đồng thời, rollback, thử lại, gián đoạn SMTP và PostgreSQL. Fault injection chỉ tác động đến dịch vụ tạm của suite.
4. Theo dõi Mixed, sau đó Soak 60 phút khi có ngưỡng Mixed hợp lệ. Tải ZIP checkpoint sau phần chức năng và từng workload.
5. Đối chiếu [cách xác nhận ngưỡng](TEST-PLAN.md#cách-tìm-ngưỡng-và-đo-tải-dài) và từng trạng thái. Runner có thể tiếp tục thu bằng chứng khi một nhóm thất bại. Ghi riêng các lượt có JFR.

| Phạm vi Phase 2 | Thiết lập trước khi chạy notebook |
|---|---|
| S8 đầy đủ | `MODE = 'scalability'`, giữ `OVERRIDES = {}` và dùng phiên CPU riêng |
| Chỉ S8 Transaction 20 giữ ghế/s | `MODE = 'scalability'`, `OVERRIDES = {"runtime": {"s8_transaction20": True}}`. Ba lượt, mỗi lượt một JVM mới. |
| S6 Mixed và S5 mặc định | `MODE = 'acceptance'`, giữ `OVERRIDES = {}` |
| S6 Mixed và Write, sau đó S5 | `OVERRIDES = {'workloads': ['mixed', 'write']}` trong chế độ `acceptance` |
| Chỉ S6 | `OVERRIDES = {'supplementary': ['S6']}` trong chế độ `acceptance` |
| S6 và Spike, bỏ Soak | `OVERRIDES = {'supplementary': ['S6', 'S7']}` trong chế độ `acceptance` |
| Toàn bộ nhóm bổ sung | `OVERRIDES = {'supplementary': ['S6', 'S7', 'S5'], 'workloads': ['mixed', 'write', 'read', 'hotspot']}` trong chế độ `acceptance` |

**Đối soát S8** · Dùng `python load-tests/tools/analysis/evaluate_s8.py evidence.zip --output s8-transaction20.csv` cho ZIP chạy riêng. Kiểm tra `scope=transaction20`, ba dòng cùng SHA-256 của JAR, số yêu cầu, hiệu lực, đối soát và lỗi trước đo. `TRANSACTION20_PASS` xác nhận riêng mức này. Xuất phiên đầy đủ ra CSV khác.

**Chạy lại riêng S7 trên Kaggle CPU** · Dùng [run_spike.py](runner/run_spike.py) với cùng JAR và mốc Mixed đã xác nhận. Lượt này chỉ đánh giá S7 ở mốc cũ, không xác nhận lại năng lực S6 trên máy mới.

Tạo `anchor.json` từ ZIP S6 đã đối chiếu SHA-256 với biên nhận hoặc dùng lại `anchor.json` trong ZIP S7.

```python
import hashlib, json, zipfile
from pathlib import Path

source = Path("evidence.zip")
with zipfile.ZipFile(source) as archive:
    anchor = {
        "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
        "config": json.loads(archive.read("config.json")),
        "search": json.loads(archive.read("searches.json"))["mixed"],
        "jar_sha256": json.loads(archive.read("environment.json"))["jar_sha256"],
    }
Path("anchor.json").write_text(json.dumps(anchor), encoding="utf-8")
```

```bash
python runner/run_spike.py --jar ../artifacts/busbooking.jar --anchor anchor.json --output results-s7
```

Đọc `endurance.json` và đối chiếu `requests-*.csv`, `per-second.json`, `recovery-analysis.json` trong thư mục stage. Chấm thời gian phục hồi ≤ 30 giây và P95 sau khi trở về tải nền theo [tiêu chí S7](TEST-PLAN.md#cách-tìm-ngưỡng-và-đo-tải-dài). P95 toàn cửa sổ 120 giây dùng để đối chiếu.

Chấm lại ZIP S7 độc lập có nhật ký từng request và `receipt.json` bên cạnh mỗi ZIP. Chọn tên CSV mới để giữ kết quả gốc.

```bash
python tools/analysis/rescore_spike.py run1/evidence.zip run2/evidence.zip run3/evidence.zip --output s7-reassessment.csv
```

**Xác nhận S7** · Chạy ba phiên độc lập với cùng JAR, mốc S6 và bộ phát đã có tiêu chí phục hồi. Dùng `--confirm` để đối chiếu kết quả trực tiếp với nhật ký từng request. Lệnh từ chối phiên trùng, cấu hình khác nhau hoặc thiếu tiêu chí trực tiếp. Kiểm tra cả ba dòng `original` và `replay` trước khi kết luận. Lệnh xuất CSV thành công chỉ xác nhận tính nhất quán của dữ liệu.

```powershell
python load-tests/tools/analysis/rescore_spike.py --confirm run1/evidence.zip run2/evidence.zip run3/evidence.zip --output s7-confirmation.csv
```

**Xuất S3, S5 và S6** · Đặt `receipt.json` cạnh từng ZIP. Chọn thư mục đầu ra mới.

```powershell
python load-tests/tools/analysis/export_metrics.py --mixed mixed/evidence.zip --acceptance acceptance/evidence.zip --output evidence-csv
```

- S3 tính P95 từ khi nhận xác nhận đến khi đọc được tồn mới. Kiểm tra `comparable`, `fresh`, `reconciled` và số mẫu trước khi tổng hợp.
- S5 so sánh trung bình 600 giây đầu và cuối cửa sổ đo. CPU tính theo một lõi. Mẫu DB thưa hơn mẫu JVM. Ô trống biểu thị thiếu dữ liệu.
- S6 chỉ lấy `final_confirmation=true` để tính Mean ± Std tại hai đầu khoảng đã xác nhận. Giữ các lần xác nhận trước và từng lượt quá tải để đối chiếu.
- S8 có hai bộ đếm tích lũy theo JVM là `jvm_read_queue_timeouts` và `jvm_http_db_timeouts`. Tách khỏi số HTTP 503 trước đo và lỗi khi đo. Không quy lỗi cho từng request chỉ từ các bộ đếm này.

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
| `TRANSACTION20_PASS` | Đạt 3/3 lượt ở 20 giữ ghế/s trong phiên riêng. Giữ nguyên trạng thái phiên S8 đầy đủ. |
| `SCALABILITY_PASS` | Đủ 24 lượt S8 hợp lệ, đối soát đúng, đạt SLO ổn định và dọn môi trường thành công. Xem thêm kết quả gốc, lỗi khởi động và P99. |
| `SUPPLEMENTARY_PASS` | Đạt trong phạm vi đã chọn. Các bài bỏ qua không được tính là đạt. |
| `PASS_WITH_DECLARED_LIMITATIONS` | Suite acceptance đạt điều kiện tự động trong phạm vi đã công bố. Đọc riêng báo cáo `fixed` và bằng chứng độ mới dữ liệu. |
| `FAIL_OR_INCOMPLETE` hoặc exit 2 | Đọc `fatal.json` nếu có, tìm ca trượt hoặc bằng chứng thiếu. Phân biệt lỗi hệ thống với lỗi môi trường. |

| Bằng chứng notebook | Tệp cần giữ |
|---|---|
| Nhận diện | `environment.json`, `harness-identity.json`, `config.json`, `fixture.json` |
| Nghiệp vụ | `acceptance.json`, `acceptance-http.jsonl`, `endpoint-coverage.json`, `architecture.json`. Xem [20 ca bắt buộc và cách kiểm tra khi có lỗi](TEST-PLAN.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập). |
| Từng lượt | `stages/*/result.json`, `resources.jsonl`, `worker-*-history.jsonl`, `bookings-*.csv` |
| Ngưỡng và phục hồi | `searches.json`, `recovery.jsonl`, `endurance.json`, `open-model.json` |
| Tổng hợp | `REPORT.md`, `summary.json`, `stage-summary.csv`, `throughput.svg`, `bottlenecks.json` và ZIP |

**Đối soát Locust sau khi dừng**

- Sau khi worker dừng phát và xử lý xong yêu cầu đang chờ, kiểm tra `stats.drained`, `stats.pending` và `oracle.status`.
- So sánh `oracle.committed`, `acknowledged` và `journal_acknowledgements` trên cả lượt, gồm thời gian làm nóng.
- Xem `oracle.idempotency_mismatches`, `oracle.booking_states`, `stats.endpoints` và `error_codes`. Loại lượt dừng sớm khi tính RPS ổn định.

Tải ZIP từ cell cuối hoặc Kaggle Output. Kiểm tra nội dung trước khi chia sẻ. Chuyển các kết luận đã duyệt sang [mẫu báo cáo](TEST-PLAN.md#mẫu-báo-cáo-kết-thúc). Đồ thị thể hiện RPS hoàn tất, có thể bao gồm phản hồi từ chối. `bottlenecks.json` nêu giả thuyết cần kiểm chứng.

### 2.6. Xử lý gián đoạn

- Nếu thiếu `ensurepip` hoặc `wrapt`, kiểm tra phiên bản kit và [bootstrap](tools/kaggle/bootstrap_environment.py). Công cụ tạo venv bằng `with_pip=False` và cài gói vào venv. Kiểm tra import từ interpreter của venv.
- Nếu có nhiều JAR, chọn đúng file thực thi theo hash. Kiểm tra cổng, môi trường và log khởi động trước khi chạy lại. Không dùng `.jar.original`.
- Nếu kernel bị dừng đột ngột, giữ checkpoint cuối. Chỉ xuất lại từ thư mục đã có sau khi runner dừng. Dùng Python của venv và thay đường dẫn bên dưới. Đợt mới phải có thư mục kết quả mới.

```bash
python -B tools/analysis/export_results.py /kaggle/working/acceptance-TEN_LUOT_CHAY
```
