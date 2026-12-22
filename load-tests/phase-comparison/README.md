# Kiểm thử hiệu năng so sánh (Comparative Performance Testing)

**So sánh theo cặp (Paired Comparison)** ghép một lượt Phase 1 với một lượt Phase 2 có cùng kịch bản, cấu hình tải và vòng đo. Mặc định có 6 cấu hình × 3 vòng = 18 cặp. Chỉ tổng hợp P95 từ các cặp hợp lệ có lịch tải khớp.

Chạy từ `upstream-loadtest` hoặc `dev` với cả hai JAR. Runner sử dụng PostgreSQL 16 tại `127.0.0.1` và lấy mật khẩu từ `PGPASSWORD`. Mỗi lượt chạy trên một JVM và một bản sao database riêng. Vòng 1 và 3 chạy Phase 1 trước, vòng 2 chạy Phase 2 trước.

Trong kết quả `--plan` và `suite.json`, `comparison.objective` ghi mục đích kiểm thử và `comparison.method` ghi phương pháp. Smoke chỉ kiểm tra luồng thực thi.

## Chạy theo kịch bản kiến trúc

Chạy từ thư mục gốc của kit đã giải nén, sau khi cài phụ thuộc và chuẩn bị PostgreSQL theo hướng dẫn bên dưới.

```bash
python -B load-tests/phase-comparison/suite.py --plan
python -B load-tests/phase-comparison/suite.py --smoke --output ../paired-smoke
python -B load-tests/phase-comparison/suite.py --scenario S2 S3 --output ../paired-selected
python -B load-tests/phase-comparison/suite.py --output ../paired-core
python -B load-tests/phase-comparison/suite.py --group supplementary --output ../paired-soak
python -B load-tests/phase-comparison/suite.py --group all --diagnostics --output ../paired-expanded
```

| Nhóm | Mã | Cấu hình | Cặp đủ tải |
|---|---|---|---:|
| Core Architecture Verification | S1 | `normal`, `high`, `peak` | 9 |
| Core Architecture Verification | S2 | `hotspot` đến CONFIRMED | 3 |
| Core Architecture Verification | S3 | `mixed` đọc sau ghi | 3 |
| Core Architecture Verification | S4 | `journey-high` | 3 |
| Supplementary Testing | S5 | `soak` tùy chọn, 60 phút mỗi pha | 1 |
| Scalability Evaluation | S8 | User, Transaction, Data trên Phase 2 | — |

- Mặc định `--group core` chạy 18 cặp đo hoặc 6 cặp smoke. `--plan` chỉ in kế hoạch. Mỗi lượt chạy cần một thư mục đầu ra mới.
- `--group supplementary` chỉ chạy S5 trong bộ kiểm thử so sánh. `--group all` gộp S1–S5 thành 19 cặp.
- `--journey-levels normal high peak` mở rộng S4 lên ba mức, đưa S1–S4 về 24 cặp. Dùng `--scenario S4 --journey-levels peak` để đo riêng Peak.
- `--diagnostics` cần S1, thêm `read` và `write` riêng và mở đủ các mức S4 nếu có S4 và chưa chỉ định mức. `--group all --diagnostics` chạy 31 cặp hoặc 11 cặp smoke.
- `suite.json` ghi nhóm, mã, OP, LP, ASR, `phase2_adrs` (quyết định Phase 2 liên quan đến phạm vi đo), số cặp và đường dẫn tới `comparison.json`. `PAIRS_COMPARABLE` xác nhận đủ cặp so sánh. `SMOKE_PASS` xác minh luồng chạy. Kiểm tra SLO và đối soát riêng.
- Kit Phase 2 trên `dev` chạy `fixed` để đo đến HELD, `acceptance` cho S6, S5 và S7 tùy chọn, `scalability` cho S8. Các phép đo này nằm ngoài số cặp đo.

## Kiểm tra trước khi phát tải

Mỗi lần mở JVM, runner chờ Phase 1 trả HTTP 200 tại `/api/locations` và Phase 2 trả HTTP 200 kèm `status=UP` tại `/readyz`. Phase 1 chưa có readiness probe. Phase 2 phải hoàn tất các bước khởi động và kiểm tra DB trước khi phát tải. Thời gian chờ này nằm ngoài cửa sổ warm-up và đo.

1. Tạo database mẫu cho từng JAR theo cùng lịch khởi hành ở múi giờ `Asia/Ho_Chi_Minh`. Phase 1 lưu thời gian UTC theo cấu hình Hibernate. Phase 2 lưu giờ địa phương. Ví dụ, chuyến 00:00 ngày 15/01 ở Việt Nam tương ứng với 17:00 UTC ngày 14/01.
2. So sánh SHA-256 của danh sách người dùng và lịch chuyến theo giờ Việt Nam. Kiểm tra API địa điểm, chi tiết và ba bộ lọc tìm kiếm trên bản sao riêng. Mẫu gồm các tuyến, chuyến ở hai phía của mốc nửa đêm nếu có và ngày cuối. Đối chiếu ID, giờ đi, giờ đến, số ghế, giá và trạng thái.
3. Đọc `preflight.json`. Runner chỉ phát tải khi cả hai pha vượt qua kiểm tra. Các lượt gọi kiểm tra tách khỏi số liệu đo.

## Cấu hình tải so sánh

| Kịch bản | Tải phát vào | Phạm vi đo |
|---|---:|---|
| `read` | 50 lượt đọc/s | 20% tra cứu địa điểm, 20% xem chi tiết, 60% tìm chuyến có bộ lọc |
| `write` | 10 lượt đặt/s | Từ lúc gửi yêu cầu đặt đến khi nhận vé `CONFIRMED` |
| `normal` | 50 lượt đọc/s và 1 lượt đặt/s | Đọc và đặt vé đồng thời |
| `high` | 200 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `peak` | 500 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `hotspot` | 160 yêu cầu tranh 40 ghế và 20 yêu cầu chuyến thường | Đo chuyến thường riêng, rồi đo chuyến thường khi có tranh ghế |
| `soak` | 50 lượt đọc/s và 10 lượt đặt/s | Duy trì tải hỗn hợp 60 phút mỗi bản |
| Mixed Read-Write (`mixed`) | 200 lượt đọc/s và 10 lượt đặt/s trên cùng nhóm chuyến | Kiểm tra số ghế sau ghi qua tìm kiếm và chi tiết |
| User Journey (`journey-normal`, `journey-high`, `journey-peak`) | 10 hành trình trên mỗi mức tải nền | Đăng nhập, tìm chuyến, xem chi tiết, đặt vé, kiểm tra lịch sử và hủy |

`run.py` chạy S1 (Normal, High, Peak), S2 (Hotspot), S5 (Soak) và hai tải chẩn đoán Read, Write. [extended.py](extended.py) mặc định chạy S3 và S4 trên nền High. [Hướng dẫn bổ sung](../extended-scenarios.md) mô tả biến thể Peak tăng ghi và phép đo riêng của Phase 2.

**ASR-02** chỉ nghiệm thu bằng `fixed` trên Phase 2, đo đến `HELD` sau 30 giây Normal. Kịch bản `hotspot` so sánh hai phiên bản đến `CONFIRMED` vì Phase 1 đặt trực tiếp. Các biến thể như `steady-hold` dùng JVM riêng cho từng nhóm và chỉ phục vụ chẩn đoán.

- **Đọc** luân phiên năm thao tác. Tìm chuyến dùng ngày cùng điểm đi và điểm đến, chỉ điểm đi hoặc chỉ điểm đến. Mỗi truy vấn khớp tối đa 6 chuyến để cả hai bản trả cùng tập ID trong một lần gọi. Các tuyến dùng để đo đọc có tồn ghế cố định. Payload phản ánh API gốc của mỗi bản.
- **Đặt vé** dùng một lần gọi ở Phase 1, và giữ ghế rồi xác nhận ở Phase 2. P95 tính trên cả thao tác đặt vé. Runner kiểm tra trạng thái `CONFIRMED`, chủ vé, chuyến, số tiền và tồn ghế trong database.
- **Tranh ghế** dùng cùng 20 tài khoản, chuyến thường và lịch gửi trong một giây cho `regular_alone` và `regular_during_hotspot`. Mỗi lượt dùng một JVM và bản sao DB riêng. Lượt thứ hai bổ sung 160 người tranh 40 ghế trên một chuyến khác.
- **Acceptance của Phase 2** tiếp tục kiểm tra các khả năng riêng như giữ ghế hết hạn, phân trang sâu, và cấu trúc module. Kết quả acceptance và baseline lịch sử dùng kịch bản khác với phép đo theo cặp này.

## Quy trình Hotspot

1. Trước mỗi lượt, mở kết nối bằng 180 lượt đọc `GET /api/locations` đồng thời (Smoke dùng 50). Loại các lượt này khỏi thời gian đo, thông lượng và số lần gọi nghiệp vụ.
2. Chuẩn bị toàn bộ tác vụ và đồng bộ mốc bắt đầu. Nhóm nóng phát cùng lúc. Lượt thường thứ `i` (từ 0) có lịch riêng tại `i/20` giây, hoặc `i/5` khi chạy Smoke.
3. Ghi số liệu trên từng nhóm. Đối chiếu chính xác tập ID chuyến trước và sau, số vé, chủ vé, chuyến, số tiền và tồn ghế. Chỉ ghép các lượt chạy bằng cùng một phiên bản bộ kiểm thử. Tiền tố khóa chống trùng `pc-` tham gia tính chữ ký lịch tải, nên chữ ký có thể khác giữa các phiên bản công cụ.

| Đặc điểm | Phase 1 | Phase 2 |
|---|---|---|
| Đặt vé | Đặt trực tiếp | Giữ ghế và xác nhận |
| Khóa chống trùng | N/A | Kiểm tra `booking_idempotency` theo mã vé, người dùng và khóa đã gửi. Thử lại dùng cùng khóa. |
| Thử lại khi giữ ghế | N/A | Tối đa một lần khi tạo vé trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After` từ 1–3 giây. Cộng độ trễ 0–499 ms xác định theo thứ tự người dùng để tái lập phép đo. |
| Chuyến thường | Mọi `503` làm lượt đo không đạt | Mọi `503` làm lượt đo không đạt, kể cả khi thử lại thành công |

## Đóng gói và chạy smoke local

1. Chuẩn bị Git, Maven, JDK 21 và Python 3.12. Chạy từ thư mục gốc repo có cả hai nhánh local. Có thể chỉ định hai commit bằng `--phase1 <SHA>` và `--phase2 <SHA>`.
2. `build_kit.py` đối chiếu các tệp dùng chung đã commit, build từng backend trong thư mục tạm và tạo ZIP riêng. ZIP chứa runner, kiểm thử, hai JAR và `phase-comparison-manifest.json` ghi commit và SHA-256. Các thay đổi chưa commit không đi vào gói. Dùng `--output` để chọn tên ZIP mới cho mỗi lần build.
3. Chuẩn bị PostgreSQL 16 tại `127.0.0.1:55433`. Tài khoản `busbooking_test` cần quyền tạo database tạm. Đặt `PGPASSWORD` trong shell và chỉ dùng thông tin đăng nhập dành cho kiểm thử.

```powershell
python -B load-tests/phase-comparison/build_kit.py
Expand-Archive load-tests/local-runs/busbooking-phase-comparison.zip -DestinationPath target/phase-kit
Set-Location target/phase-kit
python -B load-tests/phase-comparison/build_kit.py --verify
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B -m unittest discover -s load-tests/phase-comparison -v
python -B load-tests/phase-comparison/suite.py --smoke --output ../paired-smoke
```

Runner trong ZIP kiểm tra manifest trước khi tạo DB và tự chọn JAR theo pha. Chỉ `run.py` hỗ trợ truyền trực tiếp `--phase1-jar` và `--phase2-jar` ngoài ZIP. Giữ ZIP cùng báo cáo để có thể chạy lại đúng hai bản đã đo.

Nếu chọn thêm S5, smoke rút ngắn Soak còn 3 giây đo. Bộ cơ bản dùng 200 chuyến, 60 người dùng, 45 yêu cầu tranh 40 ghế và 5 yêu cầu chuyến thường. Đọc `comparison.json`, `environment.json` và `summary.json` từng lượt. `environment.json` ghi cấu hình kịch bản và SHA-256 của harness và hai JAR. Mỗi lượt có `oracle.passed` cho đối soát dữ liệu và `clean_run` cho toàn bộ điều kiện chạy. Chỉ dùng smoke để xác nhận luồng thực thi.

## Kiểm chứng ADR trên Phase 2

Chạy [adr.py](adr.py) trong kit đã giải nén với PostgreSQL local như bước smoke. Mỗi phép đo dùng một JAR Phase 2, một JVM mới và một bản sao dữ liệu riêng cho từng lượt. Các lượt này nằm ngoài S1–S8 và tổng số cặp so sánh hai phiên bản.

```powershell
python -B load-tests/phase-comparison/adr.py --experiment all --plan
python -B load-tests/phase-comparison/adr.py --experiment all --smoke --output ../adr-smoke
python -B load-tests/phase-comparison/adr.py --experiment cache --output ../adr-cache
python -B load-tests/phase-comparison/adr.py --experiment login --output ../adr-login
```

| Thí nghiệm | A | B | Đọc kết quả |
|---|---|---|---|
| `cache` · ADR-008 trên luồng ADR-002 | TTL `0` | TTL `30s` | Kiểm tra số cache hit trong cửa sổ đo bằng 0 ở A và dương ở B. So P95 từng kiểu tìm chuyến, số lượt lấy connection và thời gian chờ trung bình. |
| `login` · ADR-009 | High | High + 2 đăng nhập/s | Dùng 240 USER riêng, mỗi người đăng nhập thành công một lần. Đọc P95 đăng nhập so với 500 ms và mức ảnh hưởng lên tìm chuyến, đặt vé. |

- Tải nền S1 High gồm 200 đọc/s và 10 đặt vé/s. Làm nóng 30 giây, đo 120 giây theo thứ tự A → B, B → A, A → B. Tải đăng nhập chỉ chạy trong cửa sổ đo. Mức 2/s là giả định thử nghiệm. Cả hai lượt `login` đặt `AUTH_RATE_LOGIN_LIMIT=150` mỗi phút trên IP loopback của JVM thử nghiệm để tránh giới hạn 10/phút. Giữ nguyên giới hạn tài khoản.
- `adr.json` ghi thứ tự, SHA-256, số cặp hợp lệ và chênh lệch P95 **B − A**. Số dương nghĩa là chậm hơn. Chỉ tính trung vị khi đủ ba cặp. Smoke dùng một cặp rút gọn, chỉ kiểm tra luồng. Mã thoát 0 xác nhận đủ cặp hợp lệ, cần đọc riêng `login_within_500ms` ở từng cặp.
- `preflight.json` và `summary.json` từng lượt ghi dữ liệu đối chiếu, lịch tải nền, lỗi, kết quả kiểm tra vé và số đo. Loại cặp nếu khác dữ liệu kiểm tra hoặc lịch tải, thiếu mẫu, phát trễ quá mức, gặp lỗi kể cả 429, sai đối soát hoặc sai trạng thái cache.
- `metrics` lấy chênh lệch bộ đếm Prometheus sau warm-up đến khi hoàn tất các yêu cầu. `sql_calls` đếm lệnh trên cả DB thử nghiệm, gồm cả ghi và công việc nền. Giá trị `null` khi thiếu `pg_stat_statements` hoặc bộ đếm không dùng được. Không suy ra SQL riêng của một truy vấn.
- Chỉ thay TTL hoặc tải đăng nhập. Muốn tách riêng chi phí ghép dữ liệu theo ADR-002 hay lợi ích của xác thực hai giai đoạn theo ADR-009 cần đối chứng khác.

## Chạy trên Kaggle CPU

Gắn ZIP của bộ kiểm thử so sánh dưới dạng Kaggle Dataset riêng. Chạy trong thư mục đã giải nén, có `phase-comparison-manifest.json`. Dùng cùng một phiên CPU cho cả hai bản. Chuẩn bị JDK 21, Python 3.12, PostgreSQL 16 local và `PGPASSWORD` như khi chạy smoke.

```bash
python -B load-tests/phase-comparison/build_kit.py --verify
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B load-tests/phase-comparison/suite.py --output /kaggle/working/paired-core --client-cpus 2
```

Mặc định chạy S1–S4, ba vòng mỗi cấu hình. Với tải cố định, warm-up 30 giây rồi đo 120 giây. Khi gọi trực tiếp `run.py`, có thể chỉ định `--profile read write` hoặc `--profile soak --rounds 1` và thư mục kết quả mới. `--client-cpus 2` yêu cầu phiên có ít nhất 3 CPU khả dụng. Tùy chọn này phân affinity của bộ phát tải và JVM. Cấu hình CPU của PostgreSQL theo cách nó được khởi động trong notebook.

## Đọc kết quả

| Chỉ số | Cách diễn giải |
|---|---|
| `pairs[].schedule_match` | Đối chiếu lịch phát thực hiện của hai pha theo từng vòng, gồm warm-up và các nhóm Hotspot. Chữ ký ghi thời điểm dự kiến, loại thao tác và dữ liệu đầu vào theo thứ tự phát. |
| `pairs[].comparable` | Lịch khớp và cả hai lượt đều đạt `clean_run`, gồm kiểm tra bộ phát tải và đối soát DB. |
| `scheduler_lag` | Độ trễ bắt đầu từng thao tác so với lịch, gồm cả nhóm tranh ghế. |
| `prepare_lag`, `dispatch_lag`, `response_headers` | Thời gian từ lịch riêng của mỗi lượt đến trước khi ghi JSON, sau khi client chuyển dữ liệu cho tầng truyền tải, và khi nhận header phản hồi. Chỉ đo POST đầu tiên trên cả ba nhóm Hotspot. |
| `dispatch_span_ms`, `reused_connections` | Khoảng cách giữa lần phát đầu và cuối của nhóm, số lần tạo vé đầu tiên dùng kết nối có sẵn. |
| `first_http_status`, `unexpected_regular_503` | Mã phản hồi POST đầu và số lần chuyến thường bị từ chối với 503 ngay lần đầu. |
| `latency_first_attempt` | Hotspot đo từ lịch gửi đến kết quả lần thử đầu, gồm xác nhận khi giữ ghế thành công. |
| `hold_latency` | Chỉ Phase 2. Từ lịch gửi gốc tới khi đọc và kiểm tra xong phản hồi `201 HELD`, gồm thời gian chờ thử lại. Vẫn ghi nhận nếu xác nhận sau đó lỗi. Đánh giá cùng số lượt giữ thành công, lỗi và đối soát DB. |
| `confirm_latency` | Chỉ Phase 2. Từ lúc nhận và kiểm tra xong `HELD` tới khi kiểm tra xong `CONFIRMED`. Không cộng hai P95 để suy ra P95 toàn trình. |
| `all_seats_held_ms` | Thời gian đến khi nhận đủ 40 lượt giữ ghế trên chuyến nóng của Phase 2. Chỉ xuất khi giữ đủ. |
| `latency_all` | Từ lịch gửi đến kết quả cuối cùng. P50/P95/P99 và số mẫu theo loại thao tác, gồm lỗi, timeout, hết ghế, thời gian chờ và thử lại. Mỗi thao tác tính một lần kể cả khi hoàn tất sau cửa sổ đo. |
| `latency` | Phân vị thao tác thành công theo loại. Trường `sold_out` thống kê riêng các lượt hết ghế. |
| `oracle.capacity_source` | Phase 1 dùng `vehicles.seat_capacity`, Phase 2 dùng `trips.seat_capacity`. Kiểm tra sức chứa theo mẫu 40 ghế và tổng tồn cộng số ghế đã sử dụng. |
| `regular_schedule_match` | Kiểm tra chữ ký của nhóm chuyến thường trong hai điều kiện. |
| `business_throughput_ops_s` | Số thao tác đọc thành công và vé đã xác nhận trong cửa sổ đo chia cho số giây. Mỗi vé tính một lần. Lượt hết ghế được ghi riêng. |
| `http_throughput_rps` | Số phản hồi HTTP hoàn tất trong cửa sổ đo chia cho số giây, gồm phản hồi lỗi và lần thử lại. `http_calls` đếm số yêu cầu đã phát theo loại đọc, tạo, xác nhận. `http_status` thống kê mã phản hồi sau khi chờ hết các yêu cầu đã phát. |
| `seconds` | Thời lượng cửa sổ đo. Với Hotspot, mỗi nhóm tính từ lúc bắt đầu đến khi nhóm đó hoàn tất. Số liệu cấp ngoài cùng mô tả riêng chuyến nóng. |

Khi đủ lịch chạy và ngoài chế độ smoke, `suite.json` ghi `scenarios.<mã>.paired_p95` theo từng profile, nhóm đo và thao tác.

- Chỉ ghép hai pha cùng vòng có `schedule_match=true` và `comparable=true`. Dùng `latency` của thao tác thành công, loại `sold_out` và warm-up. Với hành trình USER, so sánh `journey.end_to_end` và tách riêng tải nền.
- Mỗi cặp có P95 Phase 1 dương đóng góp một tỷ lệ `100 × (A − B) / A`, với A là P95 Phase 1, B là P95 Phase 2. Giá trị dương nghĩa là giảm độ trễ.
- `pairs` giữ P95 hai pha và tỷ lệ từng vòng. `count` đếm cặp đủ dữ liệu cho chỉ số. Báo Mean ± Std qua các trường `mean_*` và `sd_*` của `phase1_ms`, `phase2_ms` và `reduction_pct`. Std dùng mẫu số n − 1, trả `null` khi chỉ có một cặp. Giữ `median_reduction_pct` để đối chiếu báo cáo cũ. Một cặp chỉ mô tả lượt quan sát.

Chỉ so sánh các cặp có `comparable=true`. Bộ phát tải phải ghi đủ mẫu và tối đa 1% lượt được trễ hơn 100 ms. Với Hotspot, áp dụng giới hạn này cho cả thời điểm bắt đầu và ghi dữ liệu ở từng nhóm. Mọi lượt tạo vé đầu tiên phải dùng kết nối có sẵn. Chỉ nhóm nóng cần `dispatch_span_ms ≤ 100` vì nhóm thường được phát trong một giây. Mốc ghi tại client không xác định chính xác thời điểm server nhận yêu cầu.

## Điều phối Kaggle

[Điều phối tự động](campaign.py) dùng một tài khoản Kaggle CLI và hai gói đã kiểm tra SHA-256. Chạy từ thư mục gốc của một trong hai nhánh. Gói so sánh cần cả hai nhánh local. Gói nghiệm thu riêng Phase 2 được tạo trên `dev` từ chính JAR Phase 2 trong gói so sánh.

| Phiên | Điều kiện | Phạm vi |
|---|---|---|
| `smoke` | Chạy đầu tiên | Chỉ mở hàng đợi khi đạt `SMOKE_PASS`, mã thoát 0 và cleanup đạt |
| `acceptance` | Sau smoke | Hiệu chuẩn bộ phát, chạy S6 Mixed. S7 và S5 dùng chung ngưỡng S6 ổn định đã xác nhận trong phiên |
| `scalability` | Sau smoke | 24 lượt S8, giữ bằng chứng từng lần thử |
| `s12`, `s34` | Sau smoke | 12 và 6 cặp đo. Hai phiên bản trong mỗi cặp luôn chạy lần lượt trên cùng máy |
| `fixed`, `adr` | Sau smoke | 12 lượt tải cố định và tranh ghế, 6 cặp đối chứng ADR |

### Chuẩn bị trên máy local

1. Tạo gói so sánh theo [hướng dẫn đóng gói](#đóng-gói-và-chạy-smoke-local). Giải nén vào `target/phase-kit`.
2. Trên `dev`, đóng gói đúng JAR đã giải nén. Đặt tên dataset mới trong tài khoản của người chạy. Dùng thư mục đầu ra chưa tồn tại.

```powershell
$jobs = 'load-tests/local-runs/campaign-01'
$cli = 'load-tests/phase-comparison/campaign.py'
python -B load-tests/scripts/package_kaggle.py --jar target/phase-kit/artifacts/phase2.jar
python -B $cli prepare --output $jobs --dataset yourname/busbooking-campaign-01 `
  --comparison load-tests/local-runs/busbooking-phase-comparison.zip `
  --phase2 load-tests/local-runs/busbooking-kaggle-kit.zip
```

Có thể thêm `--capacity-hint PATH_TO_ACCEPTANCE_ZIP` vào `prepare`. Dùng ZIP bằng chứng của một lần chạy Mixed trước. Chỉ trích thông tin môi trường, cấu hình và số liệu kiểm tra cần thiết để chọn mức bắt đầu. Giữ nguyên thông số nghiệm thu.

### Gửi và theo dõi

`prepare` chỉ tạo tệp local. Kiểm tra nội dung thư mục `dataset` rồi tạo dataset riêng tư. Hai lệnh sau cần Kaggle CLI đã đăng nhập, quyền tạo dataset và chạy phiên CPU có Internet.

```powershell
kaggle datasets create -p "$jobs/dataset"
# Khi dataset đã sẵn sàng
python -B $cli run --output $jobs --slots 2 --interval 45
```

- `--slots` giới hạn số job của đợt này đang chờ hoặc chạy. Chọn theo số phiên CPU còn trống. Mỗi job dùng riêng PostgreSQL và JVM. Không giả định Kaggle cấp máy vật lý riêng.
- Giữ tiến trình điều phối hoạt động. Khi gián đoạn, dùng lại lệnh `run` trên cùng thư mục. Chỉ chạy một tiến trình điều phối mỗi đợt. Nếu lệnh gửi bị ngắt, kiểm tra trạng thái job đã lưu trước khi gửi mới.
- `campaign.json` lưu trạng thái và chỉ số từng job. Mỗi thư mục `results` giữ `receipt.json` và `evidence.zip`. Đối chiếu mã đợt và SHA-256 trước khi ghi nhận. Mã thoát 2 báo có lượt trượt, chưa đủ bằng chứng hoặc smoke chặn các phiên sau.
- Kết quả `pass` của phiên so sánh chỉ xác nhận đủ cặp hợp lệ. Nghiệm thu từng ASR vẫn dựa vào các tiêu chí của bộ kiểm tải. Không gộp số liệu từ các đợt khác nhau.
