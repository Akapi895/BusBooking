# Monitoring local

Chạy các lệnh từ thư mục gốc repository. Monitoring không cần thiết để ứng dụng hoạt động.

| Chế độ | Lệnh | Dịch vụ bổ sung |
|---|---|---|
| Chạy ứng dụng | `docker compose up -d --build` | Không |
| Thu metrics kiểm tải | `docker compose --profile metrics up -d` | Prometheus, postgres-exporter |
| Xem dashboard kiểm tải | `docker compose --profile dashboard up -d` | Prometheus, postgres-exporter, Grafana |

## Luôn có sẵn

- Actuator health: <http://127.0.0.1:8087/actuator/health>. Endpoint `metrics` và `prometheus` vẫn có trên cổng quản trị để đọc khi cần; không có collector chạy mặc định.
- Console log: `docker compose logs --tail 100 backend`.
- Audit log cho đăng nhập và thay đổi quyền: `/var/log/busbooking/security-audit.log`, lưu trong volume `audit_logs`, xoay vòng hằng ngày và giữ tối đa 90 ngày với tổng dung lượng tối đa 1 GiB. Cấu hình tại `src/main/resources/logback-spring.xml`.
- PostgreSQL ghi các lần chờ khóa dài qua `log_lock_waits`.

## Khi kiểm tải

Prometheus ở <http://127.0.0.1:9090>, thu metrics mỗi 5 giây từ mọi backend qua DNS và từ postgres-exporter. `run_soak.py` dùng Prometheus để xuất kết quả; không cần Grafana. Không thay đổi chu kỳ thu metrics hoặc dữ liệu benchmark cũ trong lần tinh gọn này.

Grafana chỉ bật với profile `dashboard`, ở <http://127.0.0.1:3000>, dashboard **BusBooking**, quyền xem ẩn danh trên loopback. Profile này tự bật cả hai dịch vụ metrics; không cần thêm `--profile metrics`.

Chạy nhiều backend:

```powershell
docker compose -f compose.yaml -f deploy/compose.scale.yaml --profile metrics up -d --scale backend=3
docker compose -f compose.yaml -f deploy/compose.scale.yaml restart frontend
```

Thay `metrics` bằng `dashboard` nếu cần giao diện Grafana. Sau khi đổi số replica, restart frontend để Nginx phân giải lại danh sách backend. Overlay scale bỏ cổng publish của backend; truy cập API qua <http://localhost:5173/api>.

## Tắt monitoring sau khi đo

Chạy lại `docker compose up -d` không tự dừng các dịch vụ tùy chọn đã bật. Dừng riêng chúng để ứng dụng tiếp tục hoạt động:

```powershell
docker compose --profile dashboard stop grafana prometheus postgres-exporter
```

Nếu dùng overlay scale/TLS, thêm cùng các cờ `-f` đã dùng khi khởi chạy. Lệnh `stop` giữ nguyên dữ liệu Prometheus/Grafana, database và audit log.

## Phạm vi

Loki/Promtail và datasource Loki đã được bỏ khỏi stack local; audit log vẫn được lưu và xoay vòng. Không xóa volume cũ khi cập nhật cấu hình. Nếu từng tự bật các container Loki/Promtail, dừng đúng các container đó trước khi chuyển cấu hình.

`alerts.yml` chứa các rule hỗ trợ phân tích trong Prometheus. Stack này chưa cấu hình gửi thông báo cho người vận hành; triển khai phục vụ người dùng thật cần bổ sung nơi nhận cảnh báo.
