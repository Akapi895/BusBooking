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

## Chạy smoke local

1. Build mỗi checkout bằng `mvn -B -DskipTests package` trên JDK 21. Ghi Git SHA của từng checkout cùng SHA-256 của JAR. Có thể dùng lại JAR đã đo khi xác minh được hash.
2. Chuẩn bị một PostgreSQL 16 dành cho kiểm tải, lắng nghe tại `127.0.0.1:55433`. Tài khoản `busbooking_test` cần quyền tạo database tạm. Đặt `PGPASSWORD` trong shell đang chạy và tránh dùng giá trị của môi trường triển khai.
3. Cài phụ thuộc và chạy smoke từ một trong hai checkout.

```powershell
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B -m unittest discover -s load-tests/phase-comparison -v
$phase1Jar = 'C:/path/to/phase1.jar'
$phase2Jar = 'C:/path/to/phase2.jar'
python -B load-tests/phase-comparison/run.py --phase1-jar $phase1Jar --phase2-jar $phase2Jar --output target/phase-comparison-smoke --smoke
```

Smoke dùng 200 chuyến, 60 người dùng, 45 yêu cầu tranh 40 ghế và 5 yêu cầu chuyến thường. Đọc `comparison.json`, `environment.json` và `summary.json` từng lượt. `environment.json` ghi cấu hình kịch bản và SHA-256 của harness và hai JAR. Mỗi lượt có `oracle.passed` cho đối soát dữ liệu và `clean_run` cho toàn bộ điều kiện chạy. Chỉ dùng smoke để xác nhận luồng thực thi.

## Chạy trên Kaggle CPU

Đặt hai JAR, thư mục `load-tests/phase-comparison/` và `load-tests/scripts/bbtest/common.py` trong cùng Kaggle Dataset riêng, giữ nguyên cấu trúc đường dẫn. Khởi động PostgreSQL 16 cục bộ trong notebook. Dùng cùng một phiên CPU cho hai bản và ghi lại cấu hình CPU, JVM, phiên bản PostgreSQL cùng hash bộ kiểm tải. Ví dụ, sau khi chuẩn bị JDK 21, Python 3.12 và `PGPASSWORD` trong phiên notebook:

```bash
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B load-tests/phase-comparison/run.py \
  --phase1-jar /path/to/phase1.jar --phase2-jar /path/to/phase2.jar \
  --output /kaggle/working/phase-comparison --client-cpus 2
```

Mặc định chạy Normal, High, Peak và Hotspot, mỗi bài 3 vòng. Với tải cố định, warm-up 30 giây rồi đo 120 giây. Có thể chỉ định `--profile read write` hoặc `--profile soak --rounds 1` và thư mục kết quả mới. `--client-cpus 2` yêu cầu phiên có ít nhất 3 CPU khả dụng. Tùy chọn này phân affinity của bộ phát tải và JVM. Cấu hình CPU của PostgreSQL theo cách nó được khởi động trong notebook.

## Đọc kết quả

| Chỉ số | Cách diễn giải |
|---|---|
| `pairs[].schedule_match` | Đối chiếu lịch phát thực hiện của hai pha theo từng vòng, gồm warm-up và các nhóm Hotspot. Chữ ký ghi thời điểm dự kiến, loại thao tác và dữ liệu đầu vào theo thứ tự phát. |
| `regular_schedule_match` | Kiểm tra chữ ký của nhóm chuyến thường trong hai điều kiện. |
| `business_throughput_ops_s` | Số thao tác đọc thành công và vé đã xác nhận trong cửa sổ đo chia cho số giây. Mỗi vé tính một lần. Lượt hết ghế được ghi riêng. |
| `http_throughput_rps` | Số phản hồi HTTP hoàn tất trong cửa sổ đo chia cho số giây, gồm phản hồi lỗi và lần thử lại. `http_calls` đếm số yêu cầu đã phát theo loại đọc, tạo, xác nhận. `http_status` thống kê mã phản hồi sau khi chờ hết các yêu cầu đã phát. |
| `seconds` | Thời lượng cửa sổ đo. Với Hotspot, mỗi nhóm tính từ lúc bắt đầu đến khi nhóm đó hoàn tất. Số liệu cấp ngoài cùng mô tả riêng chuyến nóng. |

Chỉ so sánh các cặp có lịch phát khớp. Kiểm tra thêm `generator_valid`, `clean_run`, lỗi và đối soát DB. Độ trễ P50/P95/P99 tính trên các thao tác đã phát, kể cả khi hoàn tất sau cửa sổ đo. `scheduler_lag` ghi riêng độ trễ so với lịch phát.
