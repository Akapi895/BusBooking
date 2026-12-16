# Kiểm tải đối chiếu Phase 1 và Phase 2

Chạy một lần từ `upstream-loadtest` hoặc `dev` với cả hai JAR. Runner sử dụng PostgreSQL 16 tại `127.0.0.1` và lấy mật khẩu từ `PGPASSWORD`. Mỗi lượt chạy trên một JVM và một bản sao database riêng. Thứ tự đo luân phiên Phase 1 → Phase 2 rồi Phase 2 → Phase 1.

## Kiểm tra trước khi phát tải

1. Tạo database mẫu cho từng JAR theo cùng lịch khởi hành ở múi giờ `Asia/Ho_Chi_Minh`. Phase 1 lưu thời gian UTC theo cấu hình Hibernate. Phase 2 lưu giờ địa phương. Ví dụ, chuyến 00:00 ngày 15/01 ở Việt Nam tương ứng với 17:00 UTC ngày 14/01.
2. So sánh SHA-256 của danh sách người dùng và lịch chuyến theo giờ Việt Nam. Kiểm tra API địa điểm, chi tiết và ba bộ lọc tìm kiếm trên bản sao riêng. Mẫu gồm các tuyến, chuyến ở hai phía của mốc nửa đêm nếu có và ngày cuối. Đối chiếu ID, giờ đi, giờ đến, số ghế, giá và trạng thái.
3. Đọc `preflight.json`. Runner chỉ phát tải khi cả hai pha vượt qua kiểm tra. Các lượt gọi kiểm tra tách khỏi số liệu đo.

## Kịch bản chung

| Kịch bản | Tải phát vào | Phạm vi đo |
|---|---:|---|
| `read` | 50 lượt đọc/s | 20% tra cứu địa điểm, 20% xem chi tiết, 60% tìm chuyến có bộ lọc |
| `write` | 10 lượt đặt/s | Từ lúc gửi yêu cầu đặt đến khi nhận vé `CONFIRMED` |
| `normal` | 50 lượt đọc/s và 1 lượt đặt/s | Đọc và đặt vé đồng thời |
| `high` | 200 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `peak` | 500 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `hotspot` | 160 yêu cầu tranh 40 ghế và 20 yêu cầu chuyến thường | Đo chuyến thường riêng, rồi đo chuyến thường khi có tranh ghế |
| `soak` | 50 lượt đọc/s và 10 lượt đặt/s | Duy trì tải hỗn hợp 60 phút mỗi bản |

- **Đọc** luân phiên năm thao tác. Tìm chuyến dùng ngày cùng điểm đi và điểm đến, chỉ điểm đi hoặc chỉ điểm đến. Mỗi truy vấn khớp tối đa 6 chuyến để cả hai bản trả cùng tập ID trong một lần gọi. Các tuyến dùng để đo đọc có tồn ghế cố định. Payload phản ánh API gốc của mỗi bản.
- **Đặt vé** dùng một lần gọi ở Phase 1, và giữ ghế rồi xác nhận ở Phase 2. P95 tính trên cả thao tác đặt vé. Runner kiểm tra trạng thái `CONFIRMED`, chủ vé, chuyến, số tiền và tồn ghế trong database.
- **Tranh ghế** dùng cùng 20 tài khoản, chuyến thường, khóa đặt vé và lịch gửi trong một giây cho hai nhóm `regular_alone` và `regular_during_hotspot`. Mỗi nhóm bắt đầu từ bản sao riêng của cùng database mẫu. Lượt thứ hai bổ sung nhóm tranh 40 ghế trên một chuyến khác. Cả hai pha thử lại tối đa một lần khi bước tạo booking trả HTTP 503 `SERVICE_UNAVAILABLE` kèm `Retry-After` hợp lệ. Độ trễ bao gồm thời gian chờ thử lại.
- **Acceptance của Phase 2** tiếp tục kiểm tra các khả năng riêng như giữ ghế hết hạn, phân trang sâu, và cấu trúc module. Kết quả acceptance và baseline lịch sử dùng kịch bản khác với phép đo A/B này.

## Đóng gói và chạy smoke local

1. Chuẩn bị Git, Maven, JDK 21 và Python 3.12. Chạy từ thư mục gốc repo có cả hai nhánh local. Có thể chỉ định hai commit bằng `--phase1 <SHA>` và `--phase2 <SHA>`.
2. `build_kit.py` đối chiếu các tệp A/B đã commit, build từng backend trong thư mục tạm và tạo ZIP riêng. ZIP chứa runner, kiểm thử, hai JAR và `phase-comparison-manifest.json` ghi commit và SHA-256. Các thay đổi chưa commit không đi vào gói. Dùng `--output` để chọn tên ZIP mới cho mỗi lần build.
3. Chuẩn bị PostgreSQL 16 tại `127.0.0.1:55433`. Tài khoản `busbooking_test` cần quyền tạo database tạm. Đặt `PGPASSWORD` trong shell và chỉ dùng thông tin đăng nhập dành cho kiểm thử.

```powershell
python -B load-tests/phase-comparison/build_kit.py
Expand-Archive load-tests/local-runs/busbooking-phase-comparison.zip -DestinationPath target/phase-kit
Set-Location target/phase-kit
python -B load-tests/phase-comparison/build_kit.py --verify
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B -m unittest discover -s load-tests/phase-comparison -v
python -B load-tests/phase-comparison/run.py --output ../phase-comparison-smoke --smoke
```

Runner trong ZIP kiểm tra manifest trước khi tạo DB và tự chọn JAR theo pha. Khi chạy từ mã nguồn ngoài ZIP, truyền cả `--phase1-jar` và `--phase2-jar`. Giữ ZIP cùng báo cáo để có thể chạy lại đúng hai bản đã đo.

Smoke dùng 200 chuyến, 60 người dùng, 45 yêu cầu tranh 40 ghế và 5 yêu cầu chuyến thường. Đọc `comparison.json`, `environment.json` và `summary.json` từng lượt. `environment.json` ghi cấu hình kịch bản và SHA-256 của harness và hai JAR. Mỗi lượt có `oracle.passed` cho đối soát dữ liệu và `clean_run` cho toàn bộ điều kiện chạy. Chỉ dùng smoke để xác nhận luồng thực thi.

## Chạy trên Kaggle CPU

Gắn ZIP A/B dưới dạng Kaggle Dataset riêng. Chạy trong thư mục đã giải nén, có `phase-comparison-manifest.json`. Dùng cùng một phiên CPU cho cả hai bản. Chuẩn bị JDK 21, Python 3.12, PostgreSQL 16 local và `PGPASSWORD` như khi chạy smoke.

```bash
python -B load-tests/phase-comparison/build_kit.py --verify
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B load-tests/phase-comparison/run.py \
  --output /kaggle/working/phase-comparison --client-cpus 2
```

Mặc định chạy Normal, High, Peak và Hotspot, mỗi bài 3 vòng. Với tải cố định, warm-up 30 giây rồi đo 120 giây. Có thể chỉ định `--profile read write` hoặc `--profile soak --rounds 1` và thư mục kết quả mới. `--client-cpus 2` yêu cầu phiên có ít nhất 3 CPU khả dụng. Tùy chọn này phân affinity của bộ phát tải và JVM. Cấu hình CPU của PostgreSQL theo cách nó được khởi động trong notebook.

## Đọc kết quả

| Chỉ số | Cách diễn giải |
|---|---|
| `pairs[].schedule_match` | Đối chiếu lịch phát thực hiện của hai pha theo từng vòng, gồm warm-up và các nhóm Hotspot. Chữ ký ghi thời điểm dự kiến, loại thao tác và dữ liệu đầu vào theo thứ tự phát. |
| `pairs[].comparable` | Lịch khớp và cả hai lượt đều đạt `clean_run`, gồm kiểm tra bộ phát tải và đối soát DB. |
| `scheduler_lag` | Độ trễ bắt đầu từng thao tác so với lịch, gồm cả nhóm tranh ghế. |
| `dispatch_lag`, `dispatch_span_ms` | Hotspot đo khi client phát header HTTP đầu tiên của mỗi khóa đặt vé. Ghi độ trễ so với đầu đợt và khoảng cách giữa lượt đầu và cuối. Loại lần thử lại và bước xác nhận. |
| `latency_all` | P50/P95/P99 và số mẫu theo loại thao tác, gồm lỗi, timeout, hết ghế và thao tác hoàn tất sau cửa sổ đo. Mỗi thao tác tính một lần, gồm cả thời gian thử lại. |
| `latency` | Phân vị thao tác thành công theo loại. Trường `sold_out` thống kê riêng các lượt hết ghế. |
| `oracle.capacity_source` | Phase 1 dùng `vehicles.seat_capacity`, Phase 2 dùng `trips.seat_capacity`. Kiểm tra sức chứa theo mẫu 40 ghế và tổng tồn cộng số ghế đã sử dụng. |
| `regular_schedule_match` | Kiểm tra chữ ký của nhóm chuyến thường trong hai điều kiện. |
| `business_throughput_ops_s` | Số thao tác đọc thành công và vé đã xác nhận trong cửa sổ đo chia cho số giây. Mỗi vé tính một lần. Lượt hết ghế được ghi riêng. |
| `http_throughput_rps` | Số phản hồi HTTP hoàn tất trong cửa sổ đo chia cho số giây, gồm phản hồi lỗi và lần thử lại. `http_calls` đếm số yêu cầu đã phát theo loại đọc, tạo, xác nhận. `http_status` thống kê mã phản hồi sau khi chờ hết các yêu cầu đã phát. |
| `seconds` | Thời lượng cửa sổ đo. Với Hotspot, mỗi nhóm tính từ lúc bắt đầu đến khi nhóm đó hoàn tất. Số liệu cấp ngoài cùng mô tả riêng chuyến nóng. |

Chỉ so sánh các cặp có `comparable=true`. Bộ phát tải phải ghi đủ mẫu và tối đa 1% lượt được trễ hơn 100 ms. Với Hotspot, áp dụng thêm giới hạn này cho thời điểm phát header đầu tiên và yêu cầu `dispatch_span_ms ≤ 100`. Đây là ngưỡng kiểm tra bộ phát tải phía client. Thời điểm nhận tại server có thể khác.
