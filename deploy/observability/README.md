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
- **Nhật ký kiểm toán** nằm trong `audit.audit_log` của PostgreSQL. [Tra cứu bằng SQL](../../docs-improvement/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) để xác nhận giao dịch đã commit, kể cả thay đổi quyền `ADMIN` qua script.
- **Log vận hành** do logger `security.audit` của Java ghi ra console và `/var/log/busbooking/security-audit.log` trong volume `audit_logs`. Log có thể xuất hiện trước khi giao dịch rollback. Script quản trị chạy trực tiếp bằng SQL nên không ghi file này.
- [Logback](../../src/main/resources/logback-spring.xml) xoay file hằng ngày. Mặc định giữ tối đa 90 ngày (`SECURITY_AUDIT_RETENTION_DAYS`). Các file nén có thể bị dọn sớm hơn khi tổng dung lượng vượt 1 GiB. Thay đổi biến này không ảnh hưởng đến [thời hạn bảo vệ bản ghi trong DB](../../docs-improvement/adr/ADR-006-isolate-audit-schema.md#quyền-và-thời-hạn-lưu).
- PostgreSQL ghi các lần chờ khóa dài qua `log_lock_waits`.
- [Giám sát tác vụ nền](../../docs-improvement/07-deployment-and-operations.md#giám-sát-tác-vụ-nền) ghi log khi worker gửi thư hoặc thu hồi ghế ngừng chạy và phục hồi.

## Khi kiểm tải

Prometheus ở <http://127.0.0.1:9090>, thu metrics mỗi 5 giây từ mọi backend qua DNS và từ postgres-exporter. `run_soak.py` dùng Prometheus để xuất kết quả; không cần Grafana. Không thay đổi chu kỳ thu metrics hoặc dữ liệu benchmark cũ trong lần tinh gọn này.

[Quy tắc cảnh báo](alerts.yml) gồm `BackgroundWorkerStalled`, `HoldExpiryDelayed` và `TripNoticeNeedsReview`. Xem trạng thái tại <http://127.0.0.1:9090/alerts>. Cấu hình local chưa gửi cảnh báo đến người trực.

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

Nếu dùng overlay scale/TLS, thêm cùng các cờ `-f` đã dùng khi khởi chạy. Lệnh `stop` giữ nguyên dữ liệu Prometheus/Grafana, database và file log vận hành.

## Phạm vi

Stack local đã bỏ Loki/Promtail và datasource Loki. Logback vẫn xoay file `security-audit.log`. Không xóa volume cũ khi cập nhật cấu hình. Nếu từng tự bật các container Loki/Promtail, dừng đúng các container đó trước khi chuyển cấu hình.

`alerts.yml` chứa các rule hỗ trợ phân tích trong Prometheus. Stack này chưa cấu hình gửi thông báo cho người vận hành; triển khai phục vụ người dùng thật cần bổ sung nơi nhận cảnh báo.
