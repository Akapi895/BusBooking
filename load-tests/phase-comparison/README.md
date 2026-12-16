# Kiểm tải đối chiếu Phase 1 và Phase 2

Runner dùng hai JAR trong cùng môi trường với PostgreSQL 16. Mỗi lượt dùng một JVM và một database tạm mới. Mỗi vòng giữ nguyên lịch phát tải, số người dùng và fixture nghiệp vụ. Thứ tự đo luân phiên Phase 1 → Phase 2 rồi Phase 2 → Phase 1. Runner chỉ kết nối PostgreSQL qua `127.0.0.1` và lấy mật khẩu từ `PGPASSWORD`.

| Kịch bản | Tải phát vào | Phạm vi đo |
|---|---:|---|
| `read` | 50 lượt đọc/s | 75% tìm chuyến theo tuyến và ngày, 25% xem chi tiết |
| `write` | 10 lượt đặt/s | Từ lúc gửi yêu cầu đặt đến khi nhận vé `CONFIRMED` |
| `normal` | 50 lượt đọc/s và 1 lượt đặt/s | Đọc và đặt vé đồng thời |
| `high` | 200 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `peak` | 500 lượt đọc/s và 10 lượt đặt/s | Đọc và đặt vé đồng thời |
| `hotspot` | 160 yêu cầu cùng lúc, 40 ghế | Đặt cùng một chuyến và đối soát kết quả với tồn ghế |
| `soak` | 50 lượt đọc/s và 10 lượt đặt/s | Tải hỗn hợp, đặt `--seconds 3600 --rounds 1` để đo 60 phút mỗi bản |

- **Đọc** dùng cùng bộ lọc và kiểm tra tập ID trả về. Fixture có tối đa 6 chuyến cho một tuyến và ngày để cả hai bản trả cùng tập kết quả trong một lần gọi. Payload vẫn phản ánh API gốc của mỗi bản.
- **Đặt vé** dùng một lần gọi ở Phase 1, và giữ ghế rồi xác nhận ở Phase 2. P95 tính trên cả thao tác đặt vé. Runner kiểm tra trạng thái `CONFIRMED`, chủ vé, chuyến, số tiền và tồn ghế trong database.
- **Tranh ghế** đo lần gọi gốc, không thử lại. HTTP 409 `INSUFFICIENT_SEATS` được đếm riêng. HTTP 503 và các lỗi khác được giữ trong báo cáo, kể cả khi tồn ghế đúng. Baseline lịch sử dùng tải và dữ liệu khác.
- **Acceptance riêng của Phase 2** gồm các ca như giữ ghế hết hạn và kiến trúc module. Các ca riêng ấy được chạy theo kế hoạch Phase 2. Runner này chỉ đo kịch bản nghiệp vụ chung.

## Chạy smoke local

1. Build mỗi checkout bằng `mvn -B -DskipTests package` trên JDK 21. Ghi Git SHA của từng checkout cùng SHA-256 của JAR. Có thể dùng lại JAR đã đo khi xác minh được hash.
2. Chuẩn bị một PostgreSQL 16 dành cho kiểm tải, lắng nghe tại `127.0.0.1:55433`. Tài khoản `busbooking_test` cần quyền tạo database tạm. Đặt `PGPASSWORD` trong shell đang chạy và tránh dùng giá trị của môi trường triển khai.
3. Cài phụ thuộc và chạy smoke từ một trong hai checkout.

```powershell
python -m pip install -r load-tests/phase-comparison/requirements.txt
$phase1Jar = 'C:/path/to/phase1.jar'
$phase2Jar = 'C:/path/to/phase2.jar'
python -B load-tests/phase-comparison/run.py --phase1-jar $phase1Jar --phase2-jar $phase2Jar --output target/phase-comparison-smoke --smoke
```

Smoke dùng 200 chuyến, 60 người dùng và một lượt tranh 40 ghế. Đọc `comparison.json`, `environment.json` và `summary.json` từng lượt. Mỗi lượt có `oracle.passed` cho đối soát dữ liệu và `clean_run` cho toàn bộ điều kiện chạy. Chỉ dùng smoke để xác nhận luồng thực thi.

## Chạy trên Kaggle CPU

Đặt hai JAR, thư mục `load-tests/phase-comparison/` và `load-tests/scripts/bbtest/common.py` trong cùng Kaggle Dataset riêng, giữ nguyên cấu trúc đường dẫn. Khởi động PostgreSQL 16 cục bộ trong notebook. Dùng cùng một phiên CPU cho hai bản và ghi lại cấu hình CPU, JVM, phiên bản PostgreSQL cùng hash bộ kiểm tải. Ví dụ, sau khi chuẩn bị JDK 21, Python 3.12 và `PGPASSWORD` trong phiên notebook:

```bash
python -m pip install -r load-tests/phase-comparison/requirements.txt
python -B load-tests/phase-comparison/run.py \
  --phase1-jar /path/to/phase1.jar --phase2-jar /path/to/phase2.jar \
  --output /kaggle/working/phase-comparison --client-cpus 2
```

Mặc định chạy Normal, High, Peak và Hotspot, mỗi bài 3 vòng. Với tải cố định, warm-up 30 giây rồi đo 120 giây. Có thể chỉ định `--profile read write` hoặc `--profile soak --seconds 3600 --rounds 1` và thư mục kết quả mới. `--client-cpus 2` yêu cầu phiên có ít nhất 3 CPU khả dụng. Tùy chọn này phân affinity của bộ phát tải và JVM. Cấu hình CPU của PostgreSQL theo cách nó được khởi động trong notebook.

Đối chiếu P50/P95/P99, số thao tác thành công mỗi giây, lỗi và đối soát DB theo từng kịch bản và vòng. Thông lượng chỉ tính kết quả trả về trong cửa sổ đo. Độ trễ tính theo các thao tác được phát trong cửa sổ đo, kể cả khi hoàn tất sau đó. Kiểm tra `generator_valid`, số lượt đã phát và độ trễ lịch phát trước khi diễn giải năng lực hệ thống. Nếu bộ phát tải chạm giới hạn đang xử lý, nó giữ mẫu đã gửi và đánh dấu lượt chưa đủ điều kiện so sánh.
