# Phase 2 · Báo cáo kiểm chứng

[CI trên `dev` tại `48477a5`](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) đã đạt cả ba nhóm kiểm tra. **Khả năng chịu tải của bản modular monolith vẫn cần được đo lại.** Các số liệu hiệu năng API dưới đây thuộc bản `919bcef` ngày 24/11/2026.

[Phạm vi](#1-phạm-vi-kiểm-chứng) · [Nghiệp vụ](#2-nghiệp-vụ-và-tính-nhất-quán) · [Kiến trúc](#3-kiến-trúc-và-kiểm-toán) · [Baseline](#4-baseline-hiệu-năng-api) · [Truy vấn SQL](#5-kế-hoạch-truy-vấn-sql) · [Kiểm tra tiếp](#6-việc-cần-kiểm-chứng-và-cách-chạy-lại)

## 1. Phạm vi kiểm chứng

| Mốc | Bằng chứng | Phạm vi kết luận |
|---|---|---|
| `dev` tại `48477a5`, schema `V35` | [GitHub Actions](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) | Kiểm tra tự động, đóng gói và cấu hình triển khai |
| Sau khi tách 8 module, schema `V34` | [Đối chiếu hai phiên bản và chạy JAR](#3-kiến-trúc-và-kiểm-toán) | Hợp đồng API, ranh giới module và ghi nhận sự kiện audit |
| Đợt 24–25/11/2026 và các kiểm thử tích hợp | [Kịch bản nghiệp vụ](#2-nghiệp-vụ-và-tính-nhất-quán) | Đặt vé đồng thời, hoàn ghế, gửi email và giới hạn tần suất |
| `919bcef` | [Dữ liệu baseline](../../load-tests/results/phase2-before-after.json) | Độ trễ và thông lượng API trong môi trường đo cũ |
| Chỉ mục `V22` | [Phép đo SQL độc lập](#5-kế-hoạch-truy-vấn-sql) | Thời gian thực thi hai truy vấn trên bộ dữ liệu riêng |

### Kiểm tra local ngày 13/12/2026

Khi gộp Flyway, 450 test Maven và 2 smoke test HTTP/SMTP đã đạt. Kiểm tra 312 lớp trong JAR không phát hiện vi phạm ranh giới module. JAR chứa đúng năm migration có phiên bản.

Sau khi thêm màn hình Nhật ký kiểm toán, 451 test Maven và 78 test frontend đã đạt. Trên PostgreSQL riêng, Chromium đặt múi giờ New York đã đăng nhập bằng ADMIN sau khi thiết lập 2FA và lọc theo giờ Việt Nam. Với hai sự kiện lúc 00:00 và 00:01, khoảng từ 00:00 đến trước 00:01 chỉ trả về sự kiện đầu. Đã kiểm tra chi tiết, phân trang, xóa bộ lọc, xử lý lỗi và bố cục màn hình hẹp bằng dữ liệu kiểm thử.

Bộ Flyway gồm năm migration theo module. `FlywaySchemaIntegrationTest` kiểm tra thứ tự migration, tính nhất quán của thời gian tạo tài khoản, chuyến, đặt vé và hoàn tiền. Test ghi dữ liệu sai trực tiếp vào PostgreSQL xác nhận các ràng buộc tiền vé, giữ ghế và hoàn tiền trong V3. `AdminEnrollmentIntegrationTest` kiểm tra quyền tra cứu audit và phân trang. `MigrationPreflightIntegrationTest` kiểm tra hàm V5 dọn tối đa 1.000 sự kiện mỗi lượt, giữ lại bản ghi mới và chặn xóa trực tiếp.

Trên DB tạm, profile `prod` chạy 5 migration và chỉ tạo 2 vai trò. Không có tài khoản, chuyến hay vé mẫu. Test `dev` chạy lại seed cùng ngày và sau 1, 7, 30 ngày. Lịch đã có không bị nhân đôi. Chuyến mới theo đúng sức chứa xe. Tổng ghế và số tiền vé khớp.

Kiểm tra sau khi khởi tạo lại Compose ngày 13/12/2026 ghi nhận 152 tài khoản, 13.539 chuyến và 2.277 vé. Không có cặp chuyến trùng tuyến và giờ, không có sai lệch tồn ghế, sức chứa hoặc tổng tiền. Khởi động lại giữ nguyên số dòng. Dữ liệu mẫu phụ thuộc ngày chạy.

Trên DB tạm, các lệnh `grant`, `recover` và `revoke` trong `deploy/admin-account.sql` đều tạo sự kiện tương ứng. Các script `scale-explain-data.sql`, `explain-phase2-indexes.sql` và `explain-admin-and-fk-queries.sql` chạy thành công trên bản sao kiểm thử. Đây là xác nhận script hoạt động, chưa phải phép đo khả năng chịu tải.

### CI trên nhánh dev

Theo [cấu hình CI](../../.github/workflows/ci.yml), ba nhóm kiểm tra có phạm vi khác nhau.

| Job | Nội dung | Kết quả tại `48477a5` |
|---|---|---|
| `verify` | Maven với PostgreSQL 16 và Redis 7, kiểm tra ranh giới trong JAR, hai bài kiểm thử HTTP và SMTP, kiểm thử frontend và Chromium | Đạt |
| `load-harness` | Kiểm thử bộ công cụ tạo tải và xử lý báo cáo bằng Python | Đạt |
| `docker-image` | Build image và kiểm tra cấu hình Compose mặc định, `metrics` và `dashboard` | Đạt |

Job `load-harness` kiểm tra chính bộ công cụ. Để xác nhận SLO của ứng dụng cần chạy [bộ nghiệm thu](../../load-tests/ACCEPTANCE.md) trên phiên bản và môi trường cần đánh giá.

### Nâng cấp cơ sở dữ liệu và quyền quản trị

| Bài kiểm thử | Điều kiện được kiểm tra |
|---|---|
| [`MigrationPreflightIntegrationTest`](../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Sai mật khẩu runtime, thiếu quyền migration, dùng chung tài khoản ở production và cấp thừa quyền sửa audit đều bị từ chối. |
| [`FlywaySchemaIntegrationTest`](../../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. |
| [`AdminEnrollmentIntegrationTest`](../../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. Số lần thử thiết lập được giới hạn theo tài khoản. |

## 2. Nghiệp vụ và tính nhất quán

Các kết quả dưới đây tổng hợp đợt kiểm chứng ngày 24–25/11/2026 và các bài kiểm thử tích hợp. Những hành vi đã thay đổi theo phiên bản được ghi riêng.

### Đặt vé và quản lý chuyến

| Tình huống | Kết quả quan sát |
|---|---|
| Client hết thời gian chờ khi dòng chuyến bị khóa | Khi nhả khóa, yêu cầu đầu tiên hoàn tất. Gửi lại cùng `Idempotency-Key` nhận đúng mã booking và chỉ trừ ghế một lần. Đổi nội dung nhưng giữ khóa trả `409`. |
| Tranh ghế cuối, hủy lặp hoặc đặt vé đồng thời với đổi xe và hủy chuyến | Đối soát không phát hiện chênh lệch ghế hoặc doanh thu. Nếu ghi booking lỗi sau khi trừ ghế, giao dịch hoàn lại ghế. |
| Hai chuyến dùng cùng xe | GiST ở `V3` chặn lịch chồng lấn và cho phép hai chuyến nối tiếp. Tuyến và giờ bị khóa khi đã có vé. |
| Chuyến khởi hành | Chuyến đi qua `SCHEDULED → IN_PROGRESS → COMPLETED`. Hệ thống chặn đặt vé khi chuyến đã khởi hành. |
| Giữ chỗ rồi xác nhận hoặc hết hạn | `HELD` chuyển sang `CONFIRMED` khi xác nhận. Quá hạn, vé sang `EXPIRED` và ghế được trả lại (`V3`). |
| Job hết hạn chạy trên nhiều instance trong lúc `USER` xác nhận | Mỗi booking kết thúc ở đúng một trạng thái. Vé hết hạn chỉ hoàn ghế một lần. |
| Hủy chuyến đã có vé xác nhận | Vé sang `REFUND_PENDING`, `USER` nhận email và `ADMIN` đánh dấu `REFUNDED` sau khi hoàn tiền (`V3`). |
| Giữ khóa một chuyến và gửi 20 yêu cầu đồng thời | `BookingAdmission` trả `503` kèm `Retry-After` cho 12 yêu cầu. Khi nhả khóa, 8 yêu cầu thành công và DB ghi đúng 8 booking. |

### Email, xác thực và giới hạn tần suất

- **SMTP gián đoạn.** Khi tắt Mailpit, yêu cầu đăng ký vẫn được chấp nhận. Worker thử lại và gửi đủ email sau khi Mailpit hoạt động trở lại. `GUEST` xác minh email thành công.
- **Hạn mức dùng chung.** Hai backend sau Nginx dùng chung Redis với hạn mức 2 yêu cầu đăng nhập. Hai yêu cầu đầu dùng chung hạn mức, yêu cầu thứ ba nhận `429`. Thay đổi `X-Forwarded-For` từ client không vượt được giới hạn.
- **Redis gián đoạn.** API xác thực trả `503` kèm `Retry-After`. API công khai vẫn trả `200`.
- **Luồng đầu cuối.** Đợt này đã kiểm tra thành công luồng xác thực, các thao tác với danh mục và quy trình đặt vé.

> Lần đo SMTP trước đây dùng API đăng ký trả `201`. API hiện tại trả `202 Accepted` và ghi `notification_jobs`. OTP mới có hiệu lực ngay khi phát hành.

## 3. Kiến trúc và kiểm toán

### Trước và sau khi tách module

Đợt quét JAR ban đầu kiểm tra bảng hằng trong bytecode của 47 lớp nghiệp vụ. Trong phạm vi đó, không tìm thấy phụ thuộc trực tiếp vào các package hạ tầng.

Tại mốc `V34`, `mvnw verify` với PostgreSQL 16 và Redis 7 chạy thành công 393 bài JUnit, không bỏ qua bài nào. Hai bài `*SmokeIT` chạy riêng. Hồ sơ cùng đợt ghi nhận 33 bài frontend và 35 bài kiểm thử bộ công cụ tạo tải.

| Phép kiểm tra | Kết quả |
|---|---|
| `ModularityTests` | `ApplicationModules.verify()` kiểm tra cả 8 module và không phát hiện vi phạm. |
| `GateRejectsViolationsTest` | Phát hiện đủ 6 vi phạm chủ động đưa vào bộ thử. |
| Bản phân lớp so với bản module | 119/120 bước cho phản hồi giống nhau. Khác biệt duy nhất là API đổi vai trò đã bị xóa, mã phản hồi đổi từ `403` sang `404`. |
| Bản module trước và sau khi thêm bản sao danh mục | 120/120 bước cho phản hồi giống nhau. |

Sáu vi phạm gồm truy cập `internal` của module khác, dùng hợp đồng ghi khi chỉ được đọc, phụ thuộc vòng, đặt mã ở package gốc, dùng `REQUIRES_NEW` và truy vấn SQL vào bảng của module khác.

Phép so sánh 120 bước bao gồm xác thực, danh mục, đặt vé, xác nhận, hủy vé, quản trị và phản hồi lỗi. Mỗi bước đối chiếu mã HTTP, nội dung và header sau khi che các giá trị thay đổi theo thời gian.

### Luồng đầu cuối trên JAR

Kiểm tra Docker với PostgreSQL 16, Mailpit, Nginx và Chrome. Backend dùng tài khoản riêng với Flyway, ghi trực tiếp vào `audit.audit_log`.

1. **Tài khoản.** Đăng ký, nhận OTP qua email, xác minh và đăng nhập.
2. **Đặt vé.** Giữ 2 ghế, gửi lại cùng `Idempotency-Key` và nhận booking cũ. Sau khi xác nhận, số ghế trống giảm từ 4 xuống 2.
3. **Hoàn tiền.** `ADMIN` hủy chuyến, vé sang `REFUND_PENDING`, `USER` nhận email hủy chuyến. Hoàn tất ghi nhận hoàn tiền rồi đăng xuất.

### Tính toàn vẹn của nhật ký kiểm toán

| Tình huống | Kết quả |
|---|---|
| Ghi nhật ký | PostgreSQL nhận `auth.login`, `auth.logout`, `trip.cancelled` và `booking.refunded`. |
| [Quyền trên bảng](../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](../../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](../../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

## 4. Baseline hiệu năng API

**Phiên bản đo** [`919bcef`, ngày 24/11/2026](../../load-tests/results/phase2-before-after.json). Máy Windows chạy đồng thời công cụ tạo tải, backend và PostgreSQL. Độ phân giải đồng hồ khoảng 15,6 ms. Chỉ dùng các số liệu này để tham chiếu cho môi trường và phiên bản đã đo.

| Thành phần | Cấu hình |
|---|---|
| Máy và JVM | Windows, 16 luồng, Java 21, `-Xmx1g` |
| PostgreSQL | 16.15 trong Docker, 2 CPU, 2 GiB RAM |
| Dữ liệu | DB sạch với 50.000 chuyến tương lai, 100 tuyến và 500 tài khoản kiểm tải |

### Tìm chuyến có lọc và đặt vé rải đều

Mỗi kịch bản chạy 3 lượt với 40 người dùng ảo (VU) với vai trò `USER`, nghỉ 30–70 ms giữa các thao tác. Mỗi lượt khởi động 8 giây và đo 18 giây. Bảng ghi trung vị của 3 lượt, kèm khoảng nhỏ nhất–lớn nhất trong ngoặc.

| Kịch bản | p95 (ms) | p99 (ms) | Thông lượng |
|---|---:|---:|---:|
| Tìm chuyến có bộ lọc | 250 (109–328) | 328 (140–437) | 225,0 (187,0–450,5) phản hồi 2xx/s |
| Đặt vé rải đều | 234 (140–375) | 359 (203–531) | 223,4 (170,1–321,7) booking/s |

Cả hai kịch bản đều không ghi nhận lỗi. Không có trường hợp DB đã lưu booking nhưng client mất phản hồi.

### Danh sách chuyến không lọc

Một client gửi yêu cầu tuần tự, khởi động 3 lượt và thu 12 mẫu đo.

| Số chuyến mỗi phản hồi | Dung lượng JSON trung vị | Độ trễ trung vị |
|---:|---:|---:|
| 50.000 | 23.216.895 byte | 1.812 ms |

### Nhiều USER tranh ghế trên cùng một chuyến

Mỗi lượt dùng một chuyến mới có 40 ghế. Mỗi client gửi một yêu cầu. Mỗi mức đồng thời chạy 3 lượt.

| Client đồng thời | HTTP `201` | HTTP `409` | HTTP `503` | p95 mọi phản hồi (ms) |
|---:|---:|---:|---:|---:|
| 20 | 20 | 0 | 0 | 297 |
| 80 | 40 | 40 | 0 | 907 |
| 160 | 40 | 120 | 0 | 1.531 |

Ở mức 160 client, p95 riêng của phản hồi `201` là **578 ms** (437–1.094 ms). Tất cả các lượt đều đối soát đúng số booking, số ghế còn lại và tổng tiền.

## 5. Kế hoạch truy vấn SQL

Phép đo `EXPLAIN (ANALYZE, BUFFERS)` dùng bộ dữ liệu riêng gồm 50.000 chuyến và 100.000 booking. Ba chỉ mục `V22` được bật và tắt trong cùng giao dịch. Thời gian dưới đây chỉ tính thực thi SQL, tách biệt với phép đo API.

| Truy vấn | Kế hoạch khi có chỉ mục `V22` | Không có `V22` | Có `V22` |
|---|---|---:|---:|
| Đếm ghế đã xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 ms | 0,222 ms |
| Lọc chuyến đến mốc chuyển trạng thái | `BitmapOr` trên 2 chỉ mục một phần cho `SCHEDULED` và `IN_PROGRESS` | 3,700 ms | 0,016 ms |

## 6. Việc cần kiểm chứng và cách chạy lại

| Hạng mục | Cần kiểm chứng thêm |
|---|---|
| Hiệu năng bản module | Chạy bộ nghiệm thu đầy đủ và kiểm tra SLO đọc sau khi bổ sung truy vấn `COUNT` cho trang tìm kiếm đầy. |
| Tải kéo dài | Chạy soak 30 phút trên bản module theo [kịch bản kiểm tải](../../load-tests/README.md). |
| Tranh chấp ghế | So sánh một và nhiều backend khi nhiều `USER` đặt cùng chuyến trên bản module. |
| Triển khai cloud | Đã chạy profile `prod` trên Docker local. Chưa xác nhận trên Render hay Neon. |

### Chạy lại các kiểm tra tự động

Dùng PostgreSQL kiểm thử theo [hướng dẫn chạy hệ thống](../06-running-guide.md). Đặt `TEST_REDIS_PORT` để chạy các bài kiểm thử Redis. Bộ kiểm thử Python dùng các gói trong [`requirements-kaggle.txt`](../../load-tests/requirements-kaggle.txt).

```sh
mvn -B verify
mvn -B -Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT test
python -B -m unittest discover -s load-tests/tests -v
```

**Tài liệu liên quan** · [Thay đổi Phase 2](what-changed.md) · [Đối chiếu tiêu chuẩn](standards-compliance.md) · [Tiêu chí nghiệm thu](../../load-tests/ACCEPTANCE.md)
