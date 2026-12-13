# Phase 2 · Báo cáo kiểm chứng

[CI trên `dev` tại `48477a5`](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) đã đạt cả ba nhóm kiểm tra. **Khả năng chịu tải của bản modular monolith vẫn cần được đo lại.** Số liệu baseline ở mục 4 thuộc bản `919bcef` ngày 24/11/2026.

[Phạm vi](#1-phạm-vi-kiểm-chứng) · [Nghiệp vụ](#2-nghiệp-vụ-và-tính-nhất-quán) · [Kiến trúc](#3-kiến-trúc-và-kiểm-toán) · [Java và schema](#đối-chiếu-java-với-schema) · [Truy vết FR/BR](#truy-vết-yêu-cầu-đến-dữ-liệu) · [Baseline](#4-baseline-hiệu-năng-api) · [Truy vấn SQL](#5-kế-hoạch-truy-vấn-sql) · [Kiểm tra tiếp](#6-việc-cần-kiểm-chứng-và-cách-chạy-lại)

## 1. Phạm vi kiểm chứng

| Mốc | Bằng chứng | Phạm vi kết luận |
|---|---|---|
| Flyway V1–V5 theo module | [Kiểm tra local](#kiểm-tra-local-ngày-13122026) và [truy vết yêu cầu](#truy-vết-yêu-cầu-đến-dữ-liệu) | Khởi tạo từ DB trống, seed, ràng buộc dữ liệu, quyền và tra cứu nhật ký |
| `dev` tại `48477a5`, schema `V35` | [GitHub Actions](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) | Kiểm tra tự động, đóng gói và cấu hình triển khai |
| Sau khi tách 8 module, schema `V34` | [Đối chiếu hai phiên bản và chạy JAR](#3-kiến-trúc-và-kiểm-toán) | Hợp đồng API, ranh giới module và ghi nhận sự kiện audit |
| Đợt 24–25/11/2026 và các kiểm thử tích hợp | [Kịch bản nghiệp vụ](#2-nghiệp-vụ-và-tính-nhất-quán) | Đặt vé đồng thời, hoàn ghế, gửi email và giới hạn tần suất |
| `919bcef` | [Dữ liệu baseline](../../load-tests/results/phase2-before-after.json) | Độ trễ và thông lượng API trong môi trường đo cũ |
| Chỉ mục `V22` | [Phép đo SQL độc lập](#5-kế-hoạch-truy-vấn-sql) | Thời gian thực thi hai truy vấn trên bộ dữ liệu riêng |

Các mốc V22, V34 và V35 thuộc lịch sử Flyway trước khi gộp. [Bộ migration hiện hành](adr/ADR-010-module-schema.md) bắt đầu lại từ V1 và kết thúc ở V5.

### Kiểm tra local ngày 13/12/2026

Khi gộp Flyway, 450 test Maven và 2 smoke test HTTP/SMTP đã đạt. Kiểm tra 312 lớp trong JAR không phát hiện vi phạm ranh giới module. JAR chứa đúng năm migration có phiên bản.

Sau khi thêm màn hình Nhật ký kiểm toán, 451 test Maven và 78 test frontend đã đạt. Trên PostgreSQL riêng, Chromium đặt múi giờ New York đã đăng nhập bằng ADMIN sau khi thiết lập 2FA và lọc theo giờ Việt Nam. Với hai sự kiện lúc 00:00 và 00:01, khoảng từ 00:00 đến trước 00:01 chỉ trả về sự kiện đầu. Đã kiểm tra chi tiết, phân trang, xóa bộ lọc, xử lý lỗi và bố cục màn hình hẹp bằng dữ liệu kiểm thử.

Khi đối chiếu lại DDL trên hai DB PostgreSQL 16 tạm, bản gốc có 9 bảng, bản hiện tại có 14 bảng. Tên của 106 cột hiện hành khớp với các bản [DBML, Mermaid và PlantUML](diagrams/erd/README.md). Xem [bảng so sánh chi tiết](adr/ADR-010-module-schema.md#thay-đổi-so-với-bản-gốc).

Bộ Flyway gồm năm migration theo module. `FlywaySchemaIntegrationTest` kiểm tra thứ tự migration, tính nhất quán của thời gian tạo tài khoản, chuyến, đặt vé và hoàn tiền. Test ghi dữ liệu sai trực tiếp vào PostgreSQL xác nhận các ràng buộc tiền vé, giữ ghế và hoàn tiền trong V3. `AdminEnrollmentIntegrationTest` kiểm tra quyền tra cứu audit và phân trang. `MigrationPreflightIntegrationTest` kiểm tra hàm V5 dọn tối đa 1.000 sự kiện mỗi lượt, giữ lại bản ghi mới và chặn xóa trực tiếp.

Trên DB tạm, profile `prod` chạy 5 migration và chỉ tạo 2 vai trò. Không có tài khoản, chuyến hay vé mẫu. Test `dev` chạy lại seed cùng ngày và sau 1, 7, 30 ngày. Lịch đã có không bị nhân đôi. Chuyến mới theo đúng sức chứa xe. Tổng ghế và số tiền vé khớp.

Kiểm tra sau khi khởi tạo lại Compose ngày 13/12/2026 ghi nhận 152 tài khoản, 13.539 chuyến và 2.277 vé. Không có cặp chuyến trùng tuyến và giờ, không có sai lệch tồn ghế, sức chứa hoặc tổng tiền. Khởi động lại giữ nguyên số dòng. Dữ liệu mẫu phụ thuộc ngày chạy.

Trên DB tạm, các lệnh `grant`, `recover` và `revoke` trong `deploy/admin-account.sql` đều tạo sự kiện tương ứng. Các [script SQL dùng schema V5](../../load-tests/sql/README.md) chạy thành công trên bản sao kiểm thử. Đây là xác nhận script hoạt động, chưa phải phép đo khả năng chịu tải.

### Hợp đồng OpenAPI của luồng xác thực

Sau khi bổ sung kiểm tra đồng bộ OpenAPI và [các trường bắt buộc của phản hồi xác thực](../04-api-design.md#45-openapi-swagger), `mvn -B verify` đạt 453 bài, không bỏ qua bài nào. Hai smoke test HTTP và SMTP đạt khi chạy riêng. Kiểm tra 313 lớp trong JAR không phát hiện vi phạm ranh giới module.

Trên PostgreSQL 16 tạm với dữ liệu demo, cả `POST /api/auth/login`, `GET /api/auth/csrf`, `POST /api/auth/refresh` và `POST /api/auth/2fa/setup` trả `200` với JSON khớp schema từ `/v3/api-docs`. Login và refresh đặt cookie `HttpOnly`.

[Kiểm thử đồng bộ](../06-running-guide.md#đồng-bộ-openapi) báo `OpenAPI drift` khi bản trong repo thiếu danh sách `required` của ba schema và đạt sau khi xuất lại từ Springdoc. Kiểm tra bằng JSON Schema Draft 2020-12 xác nhận `LoginResponse`, `CsrfResponse` và `TotpSetupResponse` đều từ chối `{}`. Cả tám trường hợp bỏ lần lượt một trường bắt buộc đều bị từ chối.

### Dashboard, kiểm tra sẵn sàng và giới hạn giữ ghế

- [Bản OpenAPI](../openapi.json) có 44 thao tác. Chromium kiểm tra màn hình tổng quan chỉ gọi một API quản trị, hiển thị đúng cả trạng thái có 0 bản ghi và giữ bộ lọc khi chuyển trang danh sách chuyến. Kiểm thử tích hợp đối chiếu các số đếm với PostgreSQL và kiểm tra quyền ADMIN có 2FA.
- [Kiểm thử đặt vé](../../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) chiếm 4 suất xử lý của một chuyến. Yêu cầu tiếp theo trên chuyến đó nhận `503` kèm `Retry-After: 1`, trong khi một chuyến khác vẫn nhận `201`.
- [Kiểm thử Actuator](../../src/test/java/com/example/busbooking/api/ActuatorIntegrationTest.java) xác nhận `GET /readyz` trả trạng thái trên cổng API và các đường dẫn `/actuator/*` vẫn tách riêng.

Kiểm tra local ngày 13/12/2026 trên JAR sau thay đổi với PostgreSQL 16 tạm và 13.539 chuyến giả lập. Phản hồi tổng quan có 239 byte JSON. Với `size=20`, các trang 0, 676 và 677 lần lượt trả 20, 19 và 0 chuyến, cùng tổng số 13.539. Khi ngắt rồi khôi phục kết nối DB, `/readyz` chuyển từ `200 UP` sang `503 DOWN` và trở lại `200 UP`.

Trước khi tối ưu, thử 4 đợt, mỗi đợt 160 client cùng giữ ghế trên một chuyến mới có 40 ghế, một JVM, giới hạn 4 yêu cầu mỗi chuyến và chờ 200 ms. Đợt đầu có 4 lượt giữ ghế thành công. Ba đợt tiếp theo có 21, 17 và 24 lượt thành công, các yêu cầu còn lại nhận `503`. Cả 4 đợt đều đối soát đúng số ghế. Kịch bản gửi một lần, không thử lại. Kết quả cho thấy tỷ lệ từ chối vẫn cao và chưa đủ để kết luận hệ thống đạt SLO.

### Đo tranh ghế trên local ngày 13/12/2026

Dùng [kịch bản hotspot](../../load-tests/README.md#3-so-một-và-hai-backend-khi-tranh-ghế) trên Windows, Java 21, heap tối đa 512 MiB mỗi JVM, PostgreSQL 16 trong Docker. Mỗi cấu hình chạy 5 đợt trên cùng máy với bộ tạo tải. Tách đợt đầu để tránh gộp chi phí khởi động. Bốn đợt sau có tổng cộng 640 yêu cầu ban đầu, mỗi đợt 160 người giữ một ghế trên cùng một chuyến mới có 40 ghế. Độ trễ trong bảng là trung vị của p95 từng đợt. Mỗi JVM cho tối đa 4 giao dịch cho một chuyến và 8 giao dịch trên tất cả các chuyến.

**Chọn hàng đợi.** Một JVM, chưa thử lại, chưa gộp SQL. Đếm số phản hồi theo mã HTTP trên 4 đợt sau khởi động.

| Chỗ chờ | Hạn chờ | 201 giữ ghế | 409 hết ghế | 503 bận | p95 (ms) |
|---:|---:|---:|---:|---:|---:|
| 32 | 200 ms | 95 | 0 | 545 | 321 |
| 64 | 300 ms | 160 | 63 | 417 | 435 |
| 64 | 500 ms | 160 | 115 | 365 | 573 |
| 128 | 500 ms | 160 | 397 | 83 | 502 |
| 128 | 1.000 ms | 160 | 393 | 87 | 585 |

Với hàng đợi 32, trong 545 lần từ chối có 469 lần hết chỗ và 76 lần hết thời gian chờ. Không ghi nhận lỗi DB trong số này. Chọn 128 chỗ và 500 ms vì đã giữ đủ 40 ghế mỗi đợt, tăng lên 1.000 ms không giảm thêm số lần bị từ chối trong phép đo này.

**Sau khi gộp SQL.** Giữ nguyên 128 chỗ, 500 ms và một JVM. Trong 640 yêu cầu gửi một lần có 160 phản hồi `201`, 404 phản hồi `409` và 76 phản hồi `503`, tất cả do hàng đợi đầy. Trung vị p95 là 497 ms. Với cấu hình 32 chỗ và 200 ms, tổng lượt giữ ghế tăng từ 95 lên 160 sau thay đổi SQL. Thời gian đo ngắn và môi trường dùng chung nên chưa đủ để kết luận mức tăng ổn định.

**Đo với một lần thử lại như giao diện.** Chạy riêng chuyến nóng trên một JVM. Client giữ nguyên nội dung và khóa idempotency, chờ theo `Retry-After` cộng độ trễ ngẫu nhiên dưới 500 ms. Thời gian tính đến khi giữ đủ ghế là trung vị thời gian nhận phản hồi `201` thứ 40 mỗi đợt. Các booking đang ở trạng thái `HELD`, chưa thanh toán.

| Phiên bản | 201 lần đầu | 503 lần đầu | 201 / 409 / 503 cuối | Đủ 40 ghế | p95 giữ thành công | p95 mọi kết quả |
|---|---:|---:|---:|---:|---:|---:|
| Trước tối ưu, 32 chỗ / 200 ms | 78 | 562 | 160 / 454 / 26 | 1.439 ms | 1.384 ms | 1.792 ms |
| Bản cuối, 128 chỗ / 500 ms | 160 | 73 | 160 / 480 / 0 | 329 ms | 295 ms | 1.424 ms |

Cả 73 lần bận ở bản cuối đều do đầy hàng đợi. Tất cả trả về `409 INSUFFICIENT_SEATS` khi thử lại. Riêng đợt khởi động của bản cuối, 116/160 yêu cầu bị từ chối lần đầu, trong đó 28 lần hàng đợi đầy và 88 lần chờ quá hạn. Giữ đủ 40 ghế sau 1.559 ms và hết `503` sau thử lại. Hạn chờ 500 ms chỉ áp dụng trước khi mở giao dịch. Thời gian người dùng chờ kết quả còn bao gồm xử lý HTTP, giao dịch và thử lại.

**Ảnh hưởng tới các chuyến khác.** Mỗi đợt đo riêng 20 lượt trên 20 chuyến mới trong một giây, rồi lặp lại trên 20 chuyến mới khác cùng lúc với đợt tranh ghế. Hai JVM dùng chung PostgreSQL và nhận yêu cầu luân phiên.

| Phiên bản | 503 lần đầu trên chuyến nóng | p95 cuối chuyến nóng | 201 lần đầu trên chuyến thường khi có tải nóng | p95 chuyến thường khi đo riêng | p95 chuyến thường khi có tải nóng |
|---|---:|---:|---:|---:|---:|
| Trước tối ưu, 1 JVM | 533 / 640 | 1.750 ms | 76 / 80 | 41 ms | 399 ms |
| Bản cuối, 1 JVM | 74 / 640 | 1.382 ms | 80 / 80 | 37 ms | 102 ms |
| Bản cuối, 2 JVM | 0 / 640 | 530 ms | 80 / 80 | 37 ms | 154 ms |

Sau một lần thử lại, cả hai cấu hình bản cuối đều có 160 lượt giữ ghế và 480 phản hồi hết ghế trên chuyến nóng. Hai JVM giảm số lần phải thử lại, nhưng thời gian giữ đủ 40 ghế tăng từ 299 lên 359 ms và p95 chuyến thường tăng. Riêng đợt đầu trên hai JVM có 58 lần hết thời gian chờ chuyến. Giới hạn theo JVM và tài nguyên dùng chung trên một máy khiến kết quả này chưa đủ để quyết định cấu hình production.

**Kiểm tra tính đúng đắn.** Cả 15 đợt trên bản cuối, gồm cả các đợt khởi động, đều đối soát đúng số ghế, ID booking và liên kết idempotency. Không có `503` nào thiếu nguyên nhân trong bộ đếm. Một lượt hỗn hợp trên bản trung gian gặp một lỗi kết nối ở đợt đầu trên một JVM. Lỗi không lặp lại khi chạy lại hoặc trên bản cuối.

Thử riêng với PostgreSQL giữ khóa dòng chuyến quá hạn. Mã SQLSTATE `55P03` được ghi nhận đúng một lần là `db_lock`, API trả `503` kèm `Retry-After: 1`. Sau khi nhả khóa, gửi lại cùng khóa idempotency trả `201`, tạo đúng một booking và còn 39 ghế. Các phép thử ngắn này chưa kiểm chứng tải kéo dài hoặc SLO production.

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
| Phép đo trước đây với giới hạn 8 yêu cầu mỗi chuyến, không chờ. Giữ khóa một chuyến và gửi 20 yêu cầu đồng thời | `BookingAdmission` trả `503` kèm `Retry-After` cho 12 yêu cầu. Khi nhả khóa, 8 yêu cầu thành công và DB ghi đúng 8 booking. |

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
2. **Đặt vé.** Giữ 2 ghế, gửi lại cùng `Idempotency-Key` và nhận booking cũ. Số ghế trống giảm từ 4 xuống 2 khi giữ chỗ và vẫn là 2 sau khi xác nhận.
3. **Hoàn tiền.** `ADMIN` hủy chuyến, vé sang `REFUND_PENDING`, `USER` nhận email hủy chuyến. Hoàn tất ghi nhận hoàn tiền rồi đăng xuất.

### Tính toàn vẹn của nhật ký kiểm toán

| Tình huống | Kết quả |
|---|---|
| Ghi nhật ký | PostgreSQL nhận `auth.login`, `auth.logout`, `trip.cancelled` và `booking.refunded`. |
| [Quyền trên bảng](../../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](../../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](../../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

### Đối chiếu Java với schema

[Quyền sở hữu bảng](../02-database-design.md#21-tổng-quan) và [thiết kế mã nguồn](../05-source-code-design.md#53-từng-module) xác định module xử lý từng lỗi. Bảng sau liên kết các rủi ro với mã nguồn và [kiểm thử tích hợp](../../src/test/java/com/example/busbooking/integration/).

| Mã | Tình huống | Cách xử lý và bằng chứng |
|---|---|---|
| M1 | Hai giao dịch cùng lưu lịch chồng lấn có thể vượt qua bước kiểm tra trước khi lưu. | `TripRepositoryAdapter` nhận diện `trips_vehicle_schedule_no_overlap` và ném `TripConflictException`. `AdminManagementIntegrationTest.databaseOverlapGuardIsReportedAsATripConflict` gọi trực tiếp repository để kiểm tra ràng buộc GiST. |
| M2 | Lỗi CHECK hoặc FK từng bị báo nhầm là trùng dữ liệu. | Chỉ chuyển lỗi của đúng khóa duy nhất thành lỗi trùng. `OperatorManagementIntegrationTest` và `LocationManagementIntegrationTest` kiểm tra các vi phạm CHECK. |
| M3 | Hủy một vé `HELD` có thể để lại thời hạn giữ chỗ. | `SpringDataBookingRepository.updateStatus` xóa `hold_expires_at` khi hủy. `TripBookingIntegrationTest.cancellingAHoldClearsItsExpiry` đọc lại cả hai cột từ DB. |
| M4 | Giờ tạo nhà xe và phương tiện phụ thuộc múi giờ JVM. | PostgreSQL đặt `created_at` bằng giá trị mặc định trong phiên `Asia/Ho_Chi_Minh`. Hibernate đọc lại bằng `@Generated`. Hai bài kiểm thử tạo nhà xe và xe so sánh với `LOCALTIMESTAMP`. |
| M5 | Độ dài mặc định của JPA khác DDL. | `BookingEntity` khai báo độ dài mã vé 30, họ tên 100, điện thoại 20 và trạng thái 30. `TripEntity.status` dài 30. |
| M6 | Tổng tiền phải bằng đơn giá nhân số lượng. | `unit_price` dùng `NUMERIC(12,2)`, `total_amount` dùng `NUMERIC(22,2)`. Java dùng `BigDecimal`. V3 kiểm tra đẳng thức bằng `ck_bookings_amount`. |
| M7 | Thông báo hủy chuyến. | Workflows chuyển `NotificationRequest` cho Notification. Worker chỉ đọc `notification_jobs`. |

#### Phân loại lỗi PostgreSQL

[ConstraintViolations](../../src/main/java/com/example/busbooking/platform/api/ConstraintViolations.java) đọc trường `constraint` trong lỗi PostgreSQL qua chuỗi nguyên nhân. Cách này xử lý cả SQLSTATE `23P01` khi Hibernate không trích được tên ràng buộc. Nếu không có tên phù hợp, adapter ném lại lỗi gốc.

| Adapter | Tên ràng buộc hoặc chỉ mục được nhận diện |
|---|---|
| `BusOperatorRepositoryAdapter` | `uk_bus_operators_normalized_name`, `uk_bus_operators_normalized_email` |
| `LocationRepositoryAdapter` | `uk_locations_normalized_identity` |
| `RouteRepositoryAdapter` | `uk_routes_origin_destination` |
| `VehicleRepositoryAdapter` | `uk_vehicles_license_plate` |
| `TripRepositoryAdapter` | `trips_vehicle_schedule_no_overlap` |

### Truy vết yêu cầu đến dữ liệu

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](../01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| FR-01–FR-04, BR-01–BR-03 | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh rồi đăng nhập. |
| FR-05–FR-06, FR-08–FR-09, BR-19 | `password_resets` lưu mã băm đặt lại mật khẩu. `token_version` và `refresh_tokens` ràng buộc [phiên](adr/ADR-011-browser-sessions.md) với tài khoản. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. |
| FR-07, BR-04 | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| FR-10, BR-04, BR-15 | `ADMIN` phải xác nhận TOTP và đăng nhập lại. Trigger V1 thu hồi phiên cũ khi thay yếu tố. | `AdminEnrollmentIntegrationTest` và `FlywaySchemaIntegrationTest`. |
| FR-11–FR-13 | `discovery` lấy ID tuyến từ `catalogue` và chuyến còn ghế từ `core`. | Tra cứu địa điểm, thử tìm chuyến có và không lọc (Q1, Q2), mở chi tiết. |
| FR-14–FR-16, BR-09–BR-11, BR-16, BR-18 | `booking_idempotency`, `trips.available_seats` và `bookings` thay đổi trong cùng giao dịch. Hết hạn giữ chỗ phải hoàn ghế. | Gửi lại cùng khóa, tranh ghế cuối, kiểm tra rollback và quá hạn (Q4, Q6). |
| FR-17–FR-18, BR-05, BR-12 | `USER` chỉ thao tác với vé của mình. Hủy vé theo giờ đi và quyền, xóa hạn giữ ghế. | `TripBookingIntegrationTest`, lịch sử vé (Q3) và số ghế đã lấy (Q4). |
| FR-19–FR-22, BR-06–BR-08, BR-14 | Khóa duy nhất bảo vệ tên, email, tuyến và biển số. [CatalogueUsageGuard](adr/ADR-003-catalogue-usage-guard.md) kiểm tra danh mục đang dùng. | Kiểm thử quản lý nhà xe, địa điểm, tuyến và phương tiện. |
| FR-23, BR-13, BR-15, BR-17, BR-20 | GiST ngăn trùng lịch xe. Giờ đi và đến theo `Asia/Ho_Chi_Minh`. Hủy chuyến đưa vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và ghi job email cùng audit. | `AdminManagementIntegrationTest`, vòng đời chuyến (Q5), email (Q7) và danh sách chuyến (A5–A7). |
| FR-24, BR-05, BR-13, BR-15 | `ADMIN` tra cứu booking theo bộ lọc và ghi nhận `REFUNDED` sau khi hoàn tiền bên ngoài. | [Luồng trình duyệt trên DB tạm](../../frontend/local.e2e.cjs), lọc booking (A1–A4) và tra cứu audit (Q8). |
| BR-15 | [Nhật ký](adr/ADR-006-audit-schema.md) ghi cùng giao dịch nghiệp vụ hoặc ghi riêng một số lần từ chối. | [Giao dịch và quyền](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) và [bộ lọc nhật ký của ADMIN](../06-running-guide.md#tra-cứu-nhật-ký-kiểm-toán). |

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

**Kịch bản hiện tại (V5).** [Hướng dẫn chạy trên DB tạm](../../load-tests/sql/README.md) thêm 200.000 booking vào dữ liệu mẫu rồi so sánh Q1–Q8 có và không có chín chỉ mục. Các truy vấn quản trị và kiểm tra tham chiếu chạy riêng. Trên PostgreSQL 16 tạm, ba lệnh trong hướng dẫn hoàn tất 44 lượt `EXPLAIN` có ghi kết quả, gồm 8 truy vấn × 2 cấu hình chỉ mục và 14 truy vấn × 2 chế độ lập kế hoạch. Sau `ROLLBACK`, cả 40 chỉ mục vẫn còn. Lần kiểm tra này xác nhận quy trình chạy, chưa thiết lập baseline thời gian cho V5.

**Kết quả lịch sử (V22).** Phép đo `EXPLAIN (ANALYZE, BUFFERS)` dùng bộ dữ liệu riêng gồm 50.000 chuyến và 100.000 booking. Ba chỉ mục `V22` được bật và tắt trong cùng giao dịch. Thời gian dưới đây chỉ tính thực thi SQL, tách biệt với phép đo API.

| Truy vấn | Kế hoạch khi có chỉ mục `V22` | Không có `V22` | Có `V22` |
|---|---|---:|---:|
| Đếm ghế đã xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 ms | 0,222 ms |
| Lọc chuyến đến mốc chuyển trạng thái | `BitmapOr` trên 2 chỉ mục một phần cho `SCHEDULED` và `IN_PROGRESS` | 3,700 ms | 0,016 ms |

## 6. Việc cần kiểm chứng và cách chạy lại

| Hạng mục | Cần kiểm chứng thêm |
|---|---|
| Hiệu năng bản module | Chạy bộ nghiệm thu đầy đủ và kiểm tra SLO đọc sau khi bổ sung `COUNT` cho trang đầy hoặc trang rỗng sau trang đầu theo [ADR-002](adr/ADR-002-discovery-read-composition.md#quyết-định). |
| Tải kéo dài | Chạy soak 30 phút trên bản module theo [kịch bản kiểm tải](../../load-tests/README.md). |
| Tranh chấp ghế | So sánh một và nhiều backend khi nhiều `USER` đặt cùng chuyến trên bản module. |
| Triển khai cloud | Các phép thử `prod` trong báo cáo dùng Docker local. Cần đối chiếu riêng phiên bản đang chạy trên Render và lịch sử Flyway trên Neon. |

### Chạy lại các kiểm tra tự động

Dùng PostgreSQL kiểm thử theo [hướng dẫn chạy hệ thống](../06-running-guide.md). Đặt `TEST_REDIS_PORT` để chạy các bài kiểm thử Redis. Bộ kiểm thử Python dùng các gói trong [`requirements-kaggle.txt`](../../load-tests/requirements-kaggle.txt).

```sh
mvn -B verify
mvn -B -Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT test
python -B -m unittest discover -s load-tests/tests -v
```

**Tài liệu liên quan** · [So sánh với bản gốc](README.md#so-sánh-với-bản-gốc) · [Đối chiếu tiêu chuẩn](standards-compliance.md) · [Tiêu chí nghiệm thu](../../load-tests/ACCEPTANCE.md)
