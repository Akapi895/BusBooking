# Kết quả kiểm chứng Phase 2

Kiểm tra ngày 24/11/2026 trên Java 21, PostgreSQL 16 và Mailpit. PostgreSQL dùng cho kiểm tra được tách khỏi dữ liệu đang phục vụ. Flyway đã nâng cấp một DB kiểm thử từ V16 lên V21 và khởi tạo một DB trống đến V21.

| Hạng mục | Kết quả kiểm tra |
|---|---|
| Booking và retry | Ca HTTP giữ khóa chuyến cho tới khi client timeout. Request đầu commit khi nhả khóa. Retry cùng key trả lại cùng booking ID và số ghế chỉ giảm một lần. Payload khác cùng key bị từ chối. |
| Ghế và rollback | Ca cạnh tranh ghế cuối, hủy lặp và booking đồng thời với đổi xe hoặc hủy chuyến đều qua. Khi ghi booking thất bại sau khi cập nhật ghế, transaction hoàn lại thay đổi. Đối soát các ca này ghi nhận 0 sai lệch ghế và tổng tiền. |
| Lịch và vòng đời | Integration test kiểm tra chuyến trùng giờ, chuyến nối tiếp, chuyến đã qua giờ khởi hành và giới hạn thay đổi giờ/tuyến khi đã bán vé. Test chuyển trạng thái chạy trên PostgreSQL. |
| Quá tải có kiểm soát | Trong ca giữ khóa một chuyến với 20 yêu cầu, 8 yêu cầu đặt vé thành công sau khi nhả khóa và 12 yêu cầu nhận `503` kèm `Retry-After`. Kiểm tra DB ghi nhận đúng 8 booking. Đây là ca kiểm tra hành vi khi có tranh chấp khóa. |
| Phục hồi SMTP | Trong lúc tắt Mailpit, đăng ký trả `201` và worker ghi lịch retry. Sau khi mở lại Mailpit, người dùng nhận được mã và xác minh thành công. Integration test cũng kiểm tra mã đã gửi trước đó vẫn dùng được khi lần gửi mới lỗi. |
| Smoke test | Ca đăng ký/xác minh/đăng nhập và ca CRUD danh mục/đặt/hủy vé đều qua. Ba workload Locust read, write và mixed đều qua ở 1 VU. |
| Ranh giới tầng | Bộ kiểm tra constant pool của JAR quét 47 class nghiệp vụ và không phát hiện phụ thuộc trực tiếp vào các package hạ tầng thuộc phạm vi kiểm tra. |

Chạy lại test Java bằng `mvn -B verify` với PostgreSQL kiểm thử. Xem cách chạy smoke và acceptance trong [hướng dẫn kiểm thử tải](../load-tests/ACCEPTANCE.md).

## Tóm tắt cải tiến theo ISO/IEC 25010

Tóm tắt các cải tiến theo đặc tính chất lượng ISO/IEC 25010. Số đo hiệu năng so bản `dev` cũ (`919bcef`) với Phase 2 (`e43c7c5`) và được tính lại từ dữ liệu đo gốc [`phase2-before-after.json`](../load-tests/results/phase2-before-after.json): trung vị của ba lượt, khoảng trong ngoặc là thấp nhất–cao nhất. Mô tả tính năng được đối chiếu với mã nguồn, migration và test của nhánh `dev` hiện tại, gồm cả thay đổi sau Phase 2. Trạng thái đạt/chưa đạt theo từng chuẩn nằm ở [đối chiếu tiêu chuẩn](09-standards-compliance.md).

### Hiệu năng

| Chỉ số | Trước | Sau |
|---|---:|---:|
| Tìm chuyến có lọc, p95 | 250 ms (109–328) | ≤ 16 ms (16–47) |
| Tìm chuyến có lọc, phản hồi thành công/giây | 225 (187–450) | 695 (584–724) |
| Danh sách không lọc, trung vị thời gian nhận | 50.000 chuyến, 23 MB, 1,8 s | 20 chuyến, 9 KB, ≤ 16 ms (phân trang) |
| Tranh ghế 160 client, p95 của phản hồi thành công | 578 ms (437–1.094) | 359 ms (343–375) |

Đồng hồ đo có độ phân giải 15,6 ms (`GetTickCount64` trên Windows), nên "16 ms" là mức thấp nhất đo được, không phải giá trị chính xác. Tỉ lệ cải thiện của các dòng này chỉ nên đọc là "nhanh hơn ít nhất ngần ấy lần". Công cụ phát tải chạy chung máy với backend và CPU máy chạm 100% ở nhiều lượt của cả hai bản, nên số đo giữa các lượt dao động lớn.

Cách làm: index cho tìm chuyến và vòng đời chuyến (V20, V22); trừ ghế và đọc giá trong một câu `UPDATE … RETURNING`; phân trang mặc định 20 chuyến; giới hạn số yêu cầu đặt vé xử lý cùng lúc cho mỗi chuyến. Repo chưa có dữ liệu gốc cho phép đo `EXPLAIN` của index V22 nêu ở mục [kiểm tra bổ sung](#kiểm-tra-bổ-sung-về-bảo-mật-và-dữ-liệu), nên con số đó không đưa vào bảng.

Khi tranh ghế, Phase 2 từ chối sớm bằng `503` thay vì xếp hàng chờ khóa. Ở 160 client, lần gửi đầu chỉ đặt được 25–28 vé và các yêu cầu còn lại nhận `503`. Vì vậy p95 tính trên mọi phản hồi giảm từ 1.531 xuống 297 ms, nhưng con số công bằng hơn là p95 của riêng phản hồi thành công ở bảng trên. Client thử lại theo `Retry-After` vẫn lấp đủ ghế (mục [khi client thử lại](#khi-client-thử-lại-sau-503)).

Đặt vé rải đều có trung vị tốt hơn (p95 234 → 203 ms, 223 → 331 booking/giây), nhưng khoảng dao động giữa hai bản chồng lên nhau. Giới hạn tổng số booking xử lý cùng lúc trên mỗi instance (`07e13ff`) có sau lần đo này.

### Độ tin cậy và tính đúng

- Gửi lại cùng `Idempotency-Key` không tạo booking trùng và chỉ trừ ghế một lần. Cùng key với nội dung khác bị từ chối.
- Không bán quá số ghế. Ràng buộc DB chặn một xe bị xếp hai chuyến trùng giờ (V18). Không đặt được chuyến đã khởi hành. Chuyến tự chuyển `SCHEDULED` → `IN_PROGRESS` → `COMPLETED`.
- Hủy vé lặp lại chỉ hoàn ghế một lần. Khách hủy được tới trước giờ khởi hành 30 phút, admin hủy được tới lúc xe chạy.
- Giữ ghế tạm trước khi xác nhận (`HELD` → `CONFIRMED`, V26); hết hạn tự chuyển `EXPIRED` và trả lại ghế.
- Khi admin hủy chuyến, các vé đã xác nhận chuyển sang `REFUND_PENDING` và khách nhận email thông báo. Admin hoàn tiền bên ngoài hệ thống rồi đánh dấu vé `REFUNDED` (V25).
- SMTP lỗi không làm đăng ký thất bại: email được gửi lại qua outbox, và mã OTP đã gửi trước đó vẫn dùng được khi lần gửi mới lỗi.
- Quá tải trả `503` kèm `Retry-After` thay vì treo kết nối.
- Mọi lượt benchmark tranh ghế đều đối soát đúng số vé, số ghế còn lại và tổng tiền.

### Bảo mật

- Rate limit cho API auth dùng chung toàn cụm qua Redis và chỉ tin địa chỉ IP do Nginx chuyển tiếp. Khi Redis dừng, API auth trả `503` kèm `Retry-After`, còn API đọc danh mục công khai vẫn trả `200`.
- Giới hạn đăng nhập theo tài khoản để chặn đoán mật khẩu từ nhiều IP.
- Logout, đổi mật khẩu và đặt lại mật khẩu thu hồi mọi JWT cũ (`token_version`, V23).
- Đổi mật khẩu, quên mật khẩu bằng mã gửi qua email (V24); chặn mật khẩu phổ biến.
- Log `security.audit` cho đổi quyền và các sự kiện auth (đăng nhập, logout, đổi và đặt lại mật khẩu).
- Actuator chỉ mở trên cổng quản trị loopback.

### Khả năng mở rộng

Backend không giữ trạng thái nên chạy được nhiều instance sau Nginx. Rate limit (Redis) và các outbox (`SKIP LOCKED`) vẫn đúng khi nhiều instance cùng chạy.

Giới hạn còn lại: đặt vé cho một chuyến đông khách bị nghẽn ở khóa dòng của chuyến đó trong PostgreSQL. Thêm backend không làm phần này nhanh hơn: giới hạn xử lý cùng lúc tính riêng cho từng instance, nên mỗi backend thêm vào lại đưa thêm yêu cầu vào chờ cùng một khóa. Với tải hỗn hợp 300 VU trong 30 phút (soak 1 vs 3 backend tại [`load-tests/results/soak/1-backend/summary.json`](../load-tests/results/soak/1-backend/summary.json) và [`load-tests/results/soak/3-backend/summary.json`](../load-tests/results/soak/3-backend/summary.json)), p95 tổng giảm từ 69 ms xuống 32 ms (`GET /api/trips?filter` từ 59 ms xuống 21 ms) với 0 lỗi ngoài dự kiến và 0 sai lệch ghế/tiền (`oracle: PASS`). Các số của [lượt chạy thử với một và hai backend](#lượt-chạy-thử-với-một-và-hai-backend) bên dưới là bài thử tranh ghế riêng trên một chuyến duy nhất.

### Khả năng bảo trì và vận hành

- CI ([`ci.yml`](../.github/workflows/ci.yml)) chạy test với PostgreSQL 16 và Redis 7. Số phương thức test JUnit tăng từ 282 lên 327 (không gồm 3 smoke test `*IT` chạy riêng), cộng thêm 19 test frontend (`frontend/app.test.cjs`).
- Có test nâng cấp Flyway từ V16 (`FlywayUpgradeIntegrationTest`) và bước quét constant pool kiểm tra code nghiệp vụ không phụ thuộc thẳng vào hạ tầng.
- Có bộ load test Locust và kịch bản chạy trên Kaggle ([`load-tests/`](../load-tests/)).
- Actuator cung cấp health và metric (`hikaricp.*`, Prometheus); `compose.yaml --profile metrics` bổ sung Prometheus, Grafana (dashboard "BusBooking") và `postgres-exporter` ([`deploy/observability/`](../deploy/observability/)).

### Giao diện người dùng

- Danh sách chuyến hiển thị dạng vé: nhà xe, mốc giờ đi, thời gian đi, giờ đến và cuống vé ghi giá. Chuyến được nhóm theo ngày khởi hành.
- Luồng tài khoản: đăng ký → kích hoạt bằng mã OTP (có gửi lại mã), quên và đặt lại mật khẩu. Lỗi hiện ngay trong form.
- Khách chưa đăng nhập chọn chuyến thì được đưa sang đăng nhập, sau đó quay lại đặt đúng chuyến đó. Thông tin hành khách điền sẵn từ tài khoản. Đặt xong hiện mã vé.
- Profile `dev` nạp dữ liệu mẫu qua Flyway ([`R__demo_catalogue.sql`](../src/main/resources/db/catalogue/R__demo_catalogue.sql) và [`R__dev_seed_data.sql`](../src/main/resources/db/seed/R__dev_seed_data.sql)): khoảng 13.600 chuyến, 152 tài khoản và 2.300 vé.

### Trạng thái các hạng mục bổ sung sau Phase 2

Các hạng mục từng liệt kê trong [kế hoạch](07-optimization-team-plan.md) gồm Prometheus/Grafana (`compose.yaml --profile metrics`, [`deploy/observability/`](../deploy/observability/)), giữ ghế tạm `HELD` → `CONFIRMED` (V26) và đo tải kéo dài 1 vs 3 backend ([`load-tests/scripts/run_soak.py`](../load-tests/scripts/run_soak.py), [`load-tests/results/soak/`](../load-tests/results/soak/)) đều đã được triển khai. Danh sách các việc còn lại theo chuẩn bảo mật và nghiệm thu nằm ở [mục 7 của đối chiếu tiêu chuẩn](09-standards-compliance.md#7-việc-còn-lại).

Số liệu hiệu năng đo trên một máy local, ba lượt cho mỗi bản.

## Benchmark trước và sau

Bản trước là `dev` tại `919bcef`. Bản sau là Phase 2 tại `e43c7c5`. Hai JAR chạy lần lượt trên cùng máy Windows 16 luồng, với cùng Java 21, heap tối đa 1 GiB và cấu hình PostgreSQL 16.15 trong Docker giới hạn 2 CPU và 2 GiB RAM. Mỗi bản dùng một DB mới với cùng cách sinh dữ liệu gồm 50.000 chuyến tương lai, 100 tuyến và 500 tài khoản tải.

- Tìm chuyến dùng cùng bộ lọc điểm đi, điểm đến và ngày khởi hành. Đặt vé rải đều gửi một ghế mỗi yêu cầu với `Idempotency-Key` riêng. Hai kịch bản chạy 40 người dùng ảo, nghỉ ngẫu nhiên 30–70 ms giữa các yêu cầu, khởi động tải 8 giây và đo 18 giây mỗi lượt. Mỗi bản lặp ba lần.
- Danh sách không lọc dùng một client gửi tuần tự với ba lượt làm nóng và 12 mẫu đo. Đo số chuyến, số byte JSON và thời gian nhận đủ phản hồi.
- Tranh ghế dùng một chuyến mới có 40 ghế mỗi lượt. Chạy ba đợt cho từng mức 20, 80 và 160 client. Đếm mã HTTP, ghi độ trễ rồi đối soát số booking và ghế trong PostgreSQL.

### Tìm chuyến và đặt vé rải đều

Các giá trị là trung vị của ba lượt. Khoảng trong ngoặc là giá trị thấp nhất và cao nhất đo được.

| Kịch bản | Chỉ số | `dev` | Phase 2 |
|---|---|---:|---:|
| Tìm chuyến có bộ lọc | p95 (ms) | 250 (109–328) | 16 (16–47) |
| Tìm chuyến có bộ lọc | p99 (ms) | 328 (140–437) | 31 (16–78) |
| Tìm chuyến có bộ lọc | Phản hồi thành công/giây | 225,0 (187,0–450,5) | 695,1 (584,2–723,6) |
| Đặt vé rải đều | p95 (ms) | 234 (140–375) | 203 (93–250) |
| Đặt vé rải đều | p99 (ms) | 359 (203–531) | 282 (125–375) |
| Đặt vé rải đều | Booking thành công/giây | 223,4 (170,1–321,7) | 331,2 (225,2–416,6) |

Tìm chuyến có cùng bộ lọc có p95 thấp hơn trong cả ba lượt Phase 2. Đặt vé rải đều cho trung vị tốt hơn nhưng khoảng dao động giữa hai bản chồng lên nhau và CPU máy đo chạm 100% ở một số lượt. Cả hai bản trả thành công mọi yêu cầu đo được trong hai kịch bản này, với 0 booking đã commit mà client chưa nhận biết.

### Danh sách không lọc

| Chỉ số | `dev` | Phase 2 |
|---|---:|---:|
| Chuyến trong mỗi phản hồi | 50.000 | 20 |
| Trung vị kích thước JSON | 23.216.895 byte | 9.180 byte |
| Trung vị thời gian nhận phản hồi | 1.812 ms | 16 ms |

Khác biệt này đo số dữ liệu mà client phải nhận khi mở danh sách lần đầu. Phase 2 chỉ trả trang đầu mặc định.

### Tranh ghế cùng một chuyến

Bảng ghi số phản hồi theo khoảng của ba lượt và p95 của mọi mã HTTP theo trung vị, với mỗi client chỉ gửi một lần.

| Client | `dev` 201 / 409 / 503 | Phase 2 201 / 409 / 503 | p95 `dev` → Phase 2 |
|---:|---|---|---:|
| 20 | 20 / 0 / 0 | 9–10 / 0 / 10–11 | 297 → 62 ms |
| 80 | 40 / 40 / 0 | 17–21 / 0 / 59–63 | 907 → 157 ms |
| 160 | 40 / 120 / 0 | 25–28 / 0 / 132–135 | 1.531 → 297 ms |

Phase 2 trả `503` kèm `Retry-After` khi chạm giới hạn theo chuyến, kể cả khi chuyến còn ghế. Ở 160 client, p95 riêng cho phản hồi thành công giảm từ 578 xuống 359 ms. Tất cả các lượt đối soát đúng số vé đã xác nhận, ghế còn lại và tổng tiền.

### Khi client thử lại sau 503

Chạy thêm một lượt mỗi mức trên Phase 2 với DB riêng có 100 chuyến. Mỗi client chỉ thử lại sau `503`, dùng cùng key, chờ `Retry-After` cộng 0–400 ms và thử lại tối đa ba lần.

| Client | Booking ở lần gửi đầu | Booking sau thử lại | Phản hồi cuối 409 / 503 | p95 từ lần gửi đầu đến kết quả cuối |
|---:|---:|---:|---:|---:|
| 20 | 8 | 20 | 0 / 0 | 1,77 giây |
| 80 | 15 | 40 | 40 / 0 | 2,35 giây |
| 160 | 24 | 40 | 120 / 0 | 2,54 giây |

Các lượt thử lại lấp đủ 40 ghế khi có đủ nhu cầu và giữ đúng một booking trên mỗi client thành công. Thời gian chờ thử lại được tính trong độ trễ cuối.

### Giới hạn phép đo

Hai JAR chạy theo thứ tự `dev` rồi Phase 2 trên máy dùng chung với tiến trình phát tải. Đồng hồ của benchmark chính có độ phân giải khoảng 16 ms trên Windows. Mức 40 người dùng ảo là kịch bản đo tải cố định, còn các đợt 160 client có yêu cầu bắt đầu rải trong tối đa khoảng 0,3 giây. Kết quả phần này áp dụng cho cấu hình local 1 instance; đo tải kéo dài nhiều instance (soak 1 vs 3 backend trong 30 phút) đã được chạy bổ sung sau đó ở [`load-tests/results/soak/`](../load-tests/results/soak/).

[Số liệu theo từng lượt và cấu hình đo](../load-tests/results/phase2-before-after.json)

## Kiểm tra bổ sung về bảo mật và dữ liệu

Hai backend và một Redis chạy trong Compose kiểm thử. Với quota đăng nhập đặt là 2, hai yêu cầu từ cùng nguồn qua hai backend đều qua bộ giới hạn, còn yêu cầu thứ ba nhận `429`. Qua Nginx, thay đổi giá trị `X-Forwarded-For` do client gửi vẫn dùng chung quota của địa chỉ kết nối thực tế. Khi Redis dừng, yêu cầu auth trả `503` kèm `Retry-After` và yêu cầu đọc danh mục công khai vẫn trả `200`.

Flyway đã chạy V22 trên DB kiểm thử có V21 và khởi tạo một DB trống đến V22. Bộ Maven chạy 293 test với PostgreSQL và Redis, bao gồm cạnh tranh ghế cuối, rollback giữ ghế khi insert booking thất bại và chia sẻ quota với hai kết nối Redis.

Dùng `EXPLAIN (ANALYZE, BUFFERS)` trên bộ dữ liệu riêng gồm 50.000 chuyến và 100.000 booking. Hai truy vấn được chạy có và không có ba index V22 trong cùng transaction kiểm thử.

| Truy vấn | Kế hoạch khi có V22 | Execution Time không có → có V22 |
|---|---|---:|
| Đếm ghế xác nhận theo chuyến | `Index Scan` qua `idx_bookings_trip_status` | 5,984 → 0,222 ms |
| Lọc các chuyến tới mốc chuyển trạng thái | `BitmapOr` qua hai partial index | 3,700 → 0,016 ms |

Các thời gian trên là quan sát của từng query plan trên fixture này. Phần benchmark API trước/sau ở trên dùng bản Phase 2 tại `e43c7c5`.

## Lượt chạy thử với một và hai backend

Ngày 25/11/2026, chạy một lượt cho mỗi cấu hình với 160 client cùng đặt một ghế trên chuyến có 40 ghế. Hai lượt dùng cùng JAR, cấu hình mặc định và dữ liệu được tạo lại trên PostgreSQL 16. Với hai backend, client chia yêu cầu luân phiên qua hai cổng loopback.

| Backend | HTTP 201 | HTTP 503 | Ghế còn lại | p95 (ms) | p99 (ms) |
|---|---:|---:|---:|---:|---:|
| 1 | 8 | 152 | 32 | 1007,43 | 1174,14 |
| 2 | 16 | 144 | 24 | 1254,64 | 1325,12 |

Cả hai lượt đều đối soát đúng booking thành công và số ghế. Độ trễ bao gồm phản hồi thành công lẫn phản hồi từ chối có kiểm soát. Mỗi cấu hình mới có một mẫu, dùng để kiểm chứng kịch bản chạy và đối soát trên máy local.
