# 8. Kiểm chứng và đánh giá (Verification and Validation)

[Phạm vi](#81-phạm-vi-kiểm-chứng) · [Nghiệp vụ](#82-nghiệp-vụ-và-tính-nhất-quán) · [Kiến trúc](#83-kiến-trúc-và-kiểm-toán) · [Hiệu năng](#84-đánh-giá-hiệu-năng) · [Tiêu chuẩn](#85-đối-chiếu-tiêu-chuẩn) · [Ma trận ASR](#86-ma-trận-kiểm-chứng-asr) · [Việc còn mở](#87-giới-hạn-và-việc-còn-mở)

## 8.1. Phạm vi kiểm chứng

[CI trên `dev` tại `48477a5`](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) đã đạt cả ba nhóm kiểm tra. Phép đo [tranh ghế ngày 13/12/2026](#đo-tranh-ghế-trên-local-ngày-13122026) chỉ đánh giá một số tình huống cục bộ. [Baseline API](#baseline-hiệu-năng-api) thuộc bản `919bcef` ngày 24/11/2026. **Cần chạy bộ nghiệm thu đầy đủ và kiểm tải kéo dài trên bản Modular Monolith.**

| Mốc | Bằng chứng | Phạm vi kết luận |
|---|---|---|
| 9 module ngày 14/12/2026 | [Kiểm tra ranh giới 9 module](#kiểm-tra-ranh-giới-9-module) | Tách Dashboard, giữ chung chuyến, tồn ghế và vé |
| OpenAPI ngày 14/12/2026 | [Hợp đồng xác thực và giới hạn tần suất](#hợp-đồng-openapi-của-luồng-xác-thực) | Đối chiếu đặc tả do Springdoc sinh với bản trong repo và kiểm tra phản hồi của API |
| Gia cố bảo mật ngày 15/12/2026 | [Kiểm tra gia cố bảo mật](#gia-cố-bảo-mật-ngày-15122026) | Chiếm trước tài khoản, quyền CSDL của backend, hạn phiên ADMIN, khóa TOTP và migration V10 |
| Gia cố bảo mật đợt 2 ngày 15/12/2026 | [Kiểm tra gia cố bảo mật đợt 2](#gia-cố-bảo-mật-đợt-2-ngày-15122026) | Giới hạn theo tài khoản, sự kiện bảo mật, thư cảnh báo (V11), lộ thông tin nhỏ, mã 8 số, chính sách mật khẩu, chuỗi cung ứng và cấu hình mặc định |
| Flyway V1–V12 theo module | [Kiểm tra P1](#kiểm-tra-p1-ngày-14122026) và [truy vết yêu cầu](#truy-vết-yêu-cầu-đến-dữ-liệu) | Khởi tạo từ DB trống, seed, ràng buộc dữ liệu, quyền và tra cứu nhật ký |
| `dev` tại `48477a5`, schema `V35` | [GitHub Actions](https://github.com/Akapi895/BusBooking/actions/runs/49057546197) | Kiểm tra tự động, đóng gói và cấu hình triển khai |
| Sau khi tách 8 module, schema `V34` | [Đối chiếu hai phiên bản và chạy JAR](#83-kiến-trúc-và-kiểm-toán) | Hợp đồng API, ranh giới module và ghi nhận sự kiện audit |
| Đợt 24–25/11/2026 và các kiểm thử tích hợp | [Kịch bản nghiệp vụ](#82-nghiệp-vụ-và-tính-nhất-quán) | Đặt vé đồng thời, hoàn ghế, gửi email và giới hạn tần suất |
| `919bcef` | [Dữ liệu baseline](../load-tests/results/phase2-before-after.json) | Độ trễ và thông lượng API trong môi trường đo cũ |
| Chỉ mục `V22` | [Phép đo SQL độc lập](#kế-hoạch-truy-vấn-sql) | Thời gian thực thi hai truy vấn trên bộ dữ liệu riêng |

Các mốc V22, V34 và V35 thuộc lịch sử Flyway trước khi gộp. [Bộ migration hiện hành](adr/ADR-010-use-module-owned-migrations.md) bắt đầu lại từ V1 và kết thúc ở V12.

## 8.2. Nghiệp vụ và tính nhất quán

### Kiểm tra P1 ngày 14/12/2026

Trên nhánh `haint/dev` sau `3e89c6e`, Java 21 và PostgreSQL 16, Maven verify chạy 469 kiểm thử thành công. Kiểm tra JAR duyệt 323 lớp trong 8 module, không phát hiện vi phạm phụ thuộc. Hai kiểm thử HTTP và SMTP, 81 kiểm thử frontend và 43 kiểm thử bộ công cụ tải đều qua.

- [Nâng cấp V5 lên V7](../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) giữ số vé và gán mốc báo trước 30 phút cho vé cũ. [Cùng chuyến còn 45 phút](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java), USER hủy được vé theo mốc 30 phút, không hủy được vé theo mốc 60 phút. ADMIN vẫn có thể hủy trước giờ đi.
- [Quên mật khẩu](../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) trả cùng mã 202 và nội dung khi đang chờ gửi lại hoặc email không đủ điều kiện. Không gửi thư lần hai và mã cũ vẫn dùng được.
- [Gửi bù thư hủy chuyến](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) dùng thời gian giả lập và bộ gửi giả. Sau 7 ngày, thư lỗi còn payload mã hóa, có log ERROR và chỉ được xếp lại một lần cho một lần thất bại. Kiểm thử Mailpit chạy riêng.

#### Tranh ghế sau khi sửa P1

Dùng [kịch bản local](../load-tests/scripts/run_hotspot_scaling.py) với `--clients 160 --regular-clients 20 --retry --bursts 7`. Mỗi đợt có 40 ghế trên chuyến nóng và 20 chuyến thường độc lập. Đo 20 yêu cầu thường trong một giây trước, sau đó lặp với tải nóng trên chuyến mới. Mỗi JVM có heap tối đa 512 MB. Máy Windows chạy cả client, JVM và DB Docker. JAR gốc `c39fc6ce7cfb`, JAR mới `53a9b2aaea54` (tiền tố SHA-256).

Bảng dùng trung vị của bảy phân vị từng đợt, gồm cả đợt đầu. Đơn vị là ms. P99 tính cả thời gian chờ thử lại. Cột cuối đếm số đợt thỏa đồng thời P95 chuyến thường ≤ 500 ms và tăng ≤ 20% so với đối chứng của cùng đợt.

| Bản | JVM | P95 thường chạy riêng | P95 thường khi tranh ghế | P99 nóng | Giữ hết 40 ghế | 503 lần đầu | Đợt đạt P95 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Gốc | 1 | 35,84 | 106,25 | 1.593,44 | 299,84 | 137 | 1/7 |
| Gốc | 2 | 35,29 | 157,54 | 506,31 | 314,34 | 2 | 1/7 |
| Mới | 1 | 35,10 | 68,59 | 449,44 | 231,24 | 70 | 2/7 |
| Mới | 2 | 38,01 | 99,99 | 461,43 | 293,20 | 10 | 1/7 |
| Mới | 3 | 39,96 | 136,21 | 513,99 | 359,64 | 1 | 1/7 |
| Thử nghiệm | 1 | 34,52 | 86,84 | 746,56 | 330,96 | 7 | 1/7 |
| Thử nghiệm | 2 | 33,70 | 112,85 | 667,54 | 364,59 | 0 | 1/7 |

Hai dòng thử nghiệm dùng cùng JAR mới với `--per-trip 1 --wait-ms 1000`. So với mặc định mới (2 yêu cầu ghi mỗi chuyến trên mỗi JVM, chờ tối đa 500 ms), cấu hình này giảm số phản hồi 503 lần đầu nhưng làm tăng cả P95 chuyến thường và P99 chuyến nóng. Giữ cấu hình mặc định mới. Hai tham số thay đổi cùng lúc nên chưa thể quy kết tác động cho riêng từng tham số.

Bản gốc có một lỗi kết nối trên một JVM ở đợt thứ 7. Bản mới đối soát đúng 21/21 đợt, 840 ghế nóng, 420 lượt đặt thường trong tải hỗn hợp và 420 lượt đối chứng. Tất cả 81 phản hồi 503 lần đầu ở bản mới xuất hiện trong đợt đầu của mỗi cấu hình. Sau một lần thử lại, chuyến nóng có 840 lượt giữ thành công, 2.520 phản hồi hết ghế và không có lỗi kỹ thuật. Đợt đầu của một và hai JVM có P99 lần lượt 2.190,98 và 2.063,03 ms, vượt mục tiêu 2 giây.

ASR-03 chưa đạt. Trên 1, 2 và 3 JVM, trung vị thời gian trung bình mỗi giao dịch giữ chỗ là 5,23 / 9,92 / 15,89 ms, còn thời gian lấy kết nối Hikari là 0,03 / 0,18 / 0,55 ms. Cần tách máy phát tải và đo riêng thời gian chờ khóa DB để xác định nguyên nhân. Thêm JVM vào cùng máy với một chuyến hữu hạn chưa kiểm chứng được thông lượng duy trì theo ASR-05.

### Kiểm tra local ngày 13/12/2026

Khi gộp Flyway, 450 test Maven và 2 smoke test HTTP/SMTP đã đạt. Kiểm tra 312 lớp trong JAR không phát hiện vi phạm ranh giới module. JAR chứa đúng năm migration có phiên bản.

Sau khi thêm màn hình Nhật ký kiểm toán, 451 test Maven và 78 test frontend đã đạt. Trên PostgreSQL riêng, Chromium đặt múi giờ New York đã đăng nhập bằng ADMIN sau khi thiết lập 2FA và lọc theo giờ Việt Nam. Với hai sự kiện lúc 00:00 và 00:01, khoảng từ 00:00 đến trước 00:01 chỉ trả về sự kiện đầu. Đã kiểm tra chi tiết, phân trang, xóa bộ lọc, xử lý lỗi và bố cục màn hình hẹp bằng dữ liệu kiểm thử.

Khi đối chiếu lại DDL trên hai DB PostgreSQL 16 tạm, bản gốc có 9 bảng, bản V5 có 14 bảng. Tên của 106 cột ở mốc V5 khớp với các bản [DBML, Mermaid và PlantUML](diagrams/erd/README.md). Xem [bảng so sánh chi tiết](adr/ADR-010-use-module-owned-migrations.md#thay-đổi-so-với-bản-gốc).

Bộ Flyway gồm năm migration theo module. `FlywaySchemaIntegrationTest` kiểm tra thứ tự migration, tính nhất quán của thời gian tạo tài khoản, chuyến, đặt vé và hoàn tiền. Test ghi dữ liệu sai trực tiếp vào PostgreSQL xác nhận các ràng buộc tiền vé, giữ ghế và hoàn tiền trong V3. `AdminEnrollmentIntegrationTest` kiểm tra quyền tra cứu audit và phân trang. `MigrationPreflightIntegrationTest` kiểm tra hàm V5 dọn tối đa 1.000 sự kiện mỗi lượt, giữ lại bản ghi mới và chặn xóa trực tiếp.

Trên DB tạm, profile `prod` chạy 5 migration và chỉ tạo 2 vai trò. Không có tài khoản, chuyến hay vé mẫu. Test `dev` chạy lại seed cùng ngày và sau 1, 7, 30 ngày. Lịch đã có không bị nhân đôi. Chuyến mới theo đúng sức chứa xe. Tổng ghế và số tiền vé khớp.

Kiểm tra sau khi khởi tạo lại Compose ngày 13/12/2026 ghi nhận 152 tài khoản, 13.539 chuyến và 2.277 vé. Không có cặp chuyến trùng tuyến và giờ, không có sai lệch tồn ghế, sức chứa hoặc tổng tiền. Khởi động lại giữ nguyên số dòng. Dữ liệu mẫu phụ thuộc ngày chạy.

Trên DB tạm, các lệnh `grant`, `recover` và `revoke` trong `deploy/admin-account.sql` đều tạo sự kiện tương ứng. Các [script SQL dùng schema V5](../load-tests/sql/README.md) chạy thành công trên bản sao kiểm thử. Đây là xác nhận script hoạt động, chưa phải phép đo khả năng chịu tải.

### Hợp đồng OpenAPI của luồng xác thực

**Kiểm tra local ngày 14/12/2026.** Với Java 21, PostgreSQL 16 và Redis 7, `mvnw.cmd -B verify` đạt 464/464 bài. Bộ kiểm tra ranh giới module trên JAR đã duyệt 323 lớp thuộc 8 module và không phát hiện vi phạm.

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) xác nhận [đặc tả đã xuất](openapi.json) khớp Springdoc. Cả 44 thao tác khớp phương thức và đường dẫn trong [danh sách API](05-api-design.md#52-danh-sách-các-api-đã-triển-khai). Bộ kiểm tra độc lập `openapi-spec-validator` không báo lỗi với OpenAPI 3.1.0.

- `refresh` yêu cầu đồng thời refresh cookie, CSRF cookie và `X-XSRF-TOKEN`. `logout` hỗ trợ thêm Bearer JWT khi không có refresh cookie.
- Mười API giới hạn theo IP hoặc tài khoản khai báo `429` và `503` kèm `Retry-After` khi vượt ngưỡng hoặc kho lưu bộ đếm gặp lỗi. Phản hồi `503` của `POST /api/bookings` cũng khai báo thời gian chờ bằng số giây nguyên.

**Đợt kiểm tra trước khi cập nhật hợp đồng phiên.** Sau khi bổ sung kiểm tra đồng bộ OpenAPI và [các trường bắt buộc của phản hồi xác thực](05-api-design.md#55-openapi-swagger), `mvn -B verify` đạt 453 bài, không bỏ qua bài nào. Hai smoke test HTTP và SMTP đạt khi chạy riêng. Kiểm tra 313 lớp trong JAR không phát hiện vi phạm ranh giới module.

Trên PostgreSQL 16 tạm với dữ liệu demo, cả `POST /api/auth/login`, `GET /api/auth/csrf`, `POST /api/auth/refresh` và `POST /api/auth/2fa/setup` trả `200` với JSON khớp schema từ `/v3/api-docs`. Login và refresh đặt cookie `HttpOnly`.

[Kiểm thử đồng bộ](05-api-design.md#đồng-bộ-openapi) báo `OpenAPI drift` khi bản trong repo thiếu danh sách `required` của ba schema và đạt sau khi xuất lại từ Springdoc. Kiểm tra bằng JSON Schema Draft 2020-12 xác nhận `LoginResponse`, `CsrfResponse` và `TotpSetupResponse` đều từ chối `{}`. Cả tám trường hợp bỏ lần lượt một trường bắt buộc đều bị từ chối.

### Truy vết yêu cầu đến dữ liệu

[Ma trận FR và BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) phân công 26 FR và 20 BR cho 27 Logical Components. [Bảng tra mã nguồn](06-code-organization.md#tra-cứu-theo-logical-component) dẫn đến các lớp triển khai. Kiểm tra phụ thuộc xác nhận ranh giới của 9 module. Mức đạt từng ASR còn phụ thuộc vào [kết quả kiểm chứng](#86-ma-trận-kiểm-chứng-asr).

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| FR-01–FR-04, BR-01–BR-03 | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh rồi đăng nhập. |
| FR-05–FR-06, FR-08–FR-09, BR-04, BR-19 | `password_resets` lưu mã băm đặt lại mật khẩu, cấp cho cả tài khoản chưa xác minh; đặt lại thành công thì xác minh email. `token_version` và `refresh_tokens` ràng buộc [phiên](adr/ADR-011-secure-browser-sessions.md) với tài khoản; phiên `ADMIN` có hạn 12 giờ và 30 phút không hoạt động. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest`. |
| FR-07, BR-04 | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| FR-10, BR-04, BR-15 | `ADMIN` phải xác nhận TOTP và đăng nhập lại. Trigger V1 thu hồi phiên cũ khi thay yếu tố. V10 khóa TOTP sau 5 lần sai, chặn tài khoản ứng dụng cấp ADMIN và ghi audit khi vai trò đổi bằng SQL. | `AdminEnrollmentIntegrationTest`, `FlywaySchemaIntegrationTest`, `MigrationPreflightIntegrationTest`. |
| FR-11–FR-13 | LC-09 tra địa điểm trong `catalogue`. LC-10 của `discovery` lấy ID tuyến từ `catalogue` và chuyến còn ghế từ `reservation`. | Tra cứu địa điểm, thử tìm chuyến có và không lọc (Q1, Q2), mở chi tiết. |
| FR-14–FR-16, BR-09–BR-11, BR-16, BR-18 | `booking_idempotency`, `trips.available_seats` và `bookings` thay đổi trong cùng giao dịch. Hết hạn giữ chỗ phải hoàn ghế. | Gửi lại cùng khóa, tranh ghế cuối, kiểm tra rollback và quá hạn (Q4, Q6). |
| FR-17–FR-18, BR-05, BR-12 | `USER` chỉ thao tác với vé của mình. LC-21 kiểm tra quyền và mốc báo trước trên vé. LC-17 trả ghế đúng một lần. | `TripBookingIntegrationTest`, lịch sử vé (Q3) và số ghế đã lấy (Q4). |
| FR-19–FR-22, BR-06–BR-08, BR-14 | Khóa duy nhất bảo vệ tên, email, tuyến và biển số. [CatalogueUsageGuard](adr/ADR-003-enforce-catalogue-usage-rules.md) kiểm tra danh mục đang dùng. | Kiểm thử quản lý nhà xe, địa điểm, tuyến và phương tiện. |
| FR-23, BR-13, BR-15, BR-17, BR-20 | GiST ngăn trùng lịch xe. Giờ đi và đến theo `Asia/Ho_Chi_Minh`. Hủy chuyến đưa vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và ghi job email cùng audit. | `AdminManagementIntegrationTest`, vòng đời chuyến (Q5), email (Q7) và danh sách chuyến (A5–A7). |
| FR-24, BR-05, BR-13, BR-15 | `ADMIN` tra cứu booking theo bộ lọc và ghi nhận `REFUNDED` sau khi hoàn tiền bên ngoài. | [Luồng trình duyệt trên DB tạm](../frontend/local.e2e.cjs) và lọc booking (A1–A4). |
| FR-25, BR-15 | [Nhật ký](adr/ADR-006-isolate-audit-schema.md) ghi cùng giao dịch nghiệp vụ hoặc ghi riêng một số lần từ chối. | [Giao dịch và quyền](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [bộ lọc nhật ký](07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) (Q8) và [kiểm thử quyền, khoảng thời gian](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java). |
| FR-26 | Dashboard tổng hợp số lượng bản ghi danh mục, chuyến và booking theo trạng thái, kể cả trạng thái có số đếm bằng 0. | [Đối chiếu số đếm với DB và kiểm tra quyền](../src/test/java/com/example/busbooking/api/AdminConsoleIntegrationTest.java) và [kiểm tra trên trình duyệt](../frontend/admin.browser.test.cjs). |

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

## 8.3. Kiến trúc và kiểm toán

### Kiểm tra ranh giới 9 module

Kiểm tra local ngày 14/12/2026 trên Java 21, PostgreSQL 16, Redis 7 và Mailpit. Các kết quả kiểm tải bên dưới thuộc những phiên bản trước.

| Phép kiểm tra | Kết quả |
|---|---|
| `mvn -B verify` | 472/472 bài đạt, gồm 20 bài kiến trúc và 22 bài tích hợp chuyến và vé. |
| [Spring Modulith](../src/test/java/com/example/busbooking/architecture/ModularityTests.java) và [ArchUnit](../src/test/java/com/example/busbooking/architecture/ArchitectureRulesTest.java) | Nhận diện đủ 9 module. `trip` và `booking` trong `reservation` phối hợp qua các hợp đồng của `inventory`. |
| [Kiểm tra JAR](../load-tests/scripts/bbtest/architecture.py) | 327 lớp trong 9 module, không thiếu module hoặc vi phạm phụ thuộc. |
| [Dashboard](../src/test/java/com/example/busbooking/reporting/ReportingModuleTest.java) | `reporting` tổng hợp dữ liệu danh mục và phân biệt số chuyến với số vé cùng tên trạng thái. |
| HTTP và SMTP | 2/2 smoke test đạt. |
| Frontend và bộ công cụ kiểm tải | 81/81 bài frontend và 44/44 bài kiểm thử công cụ đạt. Chưa đo lại hiệu năng. |

### Xử lý bất đồng bộ và phục hồi

Ngày 14/12/2026, kiểm tra local trên PostgreSQL 16 và Mailpit đạt 504/504 bài Maven, gồm 4 bài HTTP và SMTP chạy bổ sung. Kiểm tra JAR duyệt 341 lớp trong 9 module, không phát hiện vi phạm phụ thuộc.

Mốc kết thúc là lúc SMTP chấp nhận thư. Phép đo qua HTTP tính từ lúc client bắt đầu đăng ký. Phép đo hàng đợi tính từ `created_at`. Cả hai đều chưa đo thời gian thư tới hộp thư thật.

| Tình huống | Kết quả |
|---|---|
| [Đăng ký qua HTTP](../src/test/java/com/example/busbooking/api/AuthLiveHttpSmokeIT.java) | 20 yêu cầu tuần tự, bật outbox và nâng giới hạn đăng ký lên 30 trong môi trường kiểm thử. Mailpit nhận đúng một OTP mỗi địa chỉ. P95 theo thứ hạng gần nhất đạt 1,117 giây. |
| [Mất phản hồi SMTP](../src/test/java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) | Ngắt phản hồi `250` sau khi Mailpit đã nhận thư hủy chuyến. Sau ba lần gọi worker, hộp thư có một bản. Tác vụ chờ đối soát. Phản hồi từ chối `451` vẫn cho phép thử lại. |
| [Thay OTP khi SMTP đang kết nối](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | Cấp mã mới trước phản hồi `354`. Worker không truyền nội dung, ghi nhận thành công hay thử lại thư cũ. Mailpit chỉ nhận mã mới cho từng luồng, cả hai API trả `204`. Xác minh email chờ thực tế 76,2 giây sau bốn lần SMTP báo lỗi. Đặt lại mật khẩu dùng mốc `sent_at` lùi 61 giây trên DB kiểm thử. |
| OTP sát hạn | Không truyền nội dung nếu mã chỉ còn 2 giây. Với mã còn 32 giây, trì hoãn phản hồi `354` thêm 3 giây. Worker đóng kết nối trước khi truyền nội dung. Mailpit nhận 0 thư. |
| Dừng đột ngột JVM | Dừng sau khi nhận việc và trước lời chào SMTP. Chạy lại JAR trên cùng DB, không chỉnh lease. Mailpit nhận một OTP, ghi nhận hoàn tất sau 61,33 giây tính từ khi dừng. 10.000 lượt giữ chỗ quá hạn tạo lúc ứng dụng dừng được thu hồi sau 14,01 giây tính từ khi khởi động lại. |
| [SMTP từ chối lô đầu](../src/test/java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) | Thử lại 10 thư lỗi và nhận đủ 20 OTP, 40 thư hủy chuyến, mỗi địa chỉ một thư. P95 hàng đợi là 7,66 giây cho OTP và 11,36 giây cho thư hủy chuyến. |
| [Hết lượt gửi OTP](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | SMTP trả `421` tám lần. Rút ngắn thời gian chờ trên DB kiểm thử. Bộ đếm `notification.queue.exhausted` của `VERIFY_EMAIL` tăng từ 0 lên 1 ở lượt cuối, `notification.queue.expired` vẫn bằng 0. Đã kiểm tra cả Actuator và Prometheus. Khi worker và tác vụ dọn dẹp cùng xử lý một thư hết lượt, tổng số ghi nhận là 1. |
| [Mất xác nhận sau khi gửi](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | Giả lập lỗi ghi kết quả tạm thời, chỉ ghi lại DB. Khi worker dừng hai lần ngay sau khi gửi thư hủy chuyến, bộ gửi giả nhận hai lần cùng định danh. Lượt nhận thứ ba chuyển sang đối soát. |
| [Worker ngừng chạy](../src/test/java/com/example/busbooking/platform/internal/config/WorkerWatchdogTest.java) | Đồng hồ giả lập đạt 180 giây, log báo ngừng một lần rồi báo phục hồi. Với chuỗi mẫu cách nhau 5 giây, `promtool` xác nhận cảnh báo kích hoạt ở giây 195 và hết sau phục hồi. |
| [Thu hồi ghế](../src/main/java/com/example/busbooking/reservation/internal/persistence/SpringDataBookingRepository.java) | Chạy trực tiếp truy vấn trên 10.000 lượt giữ quá hạn của 250 chuyến. Trả đủ 10.000 ghế trong 361 ms, chạy lại trả 0 ghế. Giao dịch kiểm thử được rollback. |
| Một chuyến bị khóa trong 4 giây | Trên DB kiểm thử riêng, `SKIP LOCKED` bỏ qua chuyến bận, trả 9.960 ghế trên 249 chuyến. Chạy lại sau khi nhả khóa trả nốt 40 ghế. Chưa đo độ trễ API đặt vé đồng thời. |

Chạy lại hai kịch bản đo P95 trên DB kiểm thử riêng với Mailpit tại `127.0.0.1:1025` và API tại cổng `8025`.

```powershell
mvn -B "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" "-Dmailpit.burst=true" test
```

### Nâng cấp cơ sở dữ liệu và quyền quản trị

| Bài kiểm thử | Điều kiện được kiểm tra |
|---|---|
| [`MigrationPreflightIntegrationTest`](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Sai mật khẩu runtime, thiếu quyền migration, dùng chung tài khoản ở production, cấp thừa quyền sửa audit và cấp `UPDATE (role_id)` trên `users` đều bị từ chối. Với role ứng dụng tách biệt, thêm ADMIN và đổi `role_id` bị từ chối, mọi cột ứng dụng cần ghi vẫn cập nhật được, thay đổi vai trò bằng role chủ sở hữu sinh `admin.role_changed`. |
| [`FlywaySchemaIntegrationTest`](../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. Nâng cấp V9 lên V10 giữ nguyên tài khoản cũ và đặt bộ đếm TOTP về 0. |
| [`AdminEnrollmentIntegrationTest`](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. Số lần thử thiết lập được giới hạn theo tài khoản. |

### Gia cố bảo mật ngày 15/12/2026

Kiểm tra trên cây làm việc dựa trên `3829ea5`, Java 21 và PostgreSQL 16. `mvnw clean verify` chạy 529 kiểm thử, không lỗi, bỏ qua 1 kiểm thử Redis vì không có `TEST_REDIS_PORT`. `ApiSurfaceTest`, `ErrorContractTest` và các kiểm thử kiến trúc qua mà không phải sửa, vì hợp đồng HTTP không đổi.

| Thay đổi | Bằng chứng | Kết quả |
|---|---|---|
| Chặn chiếm trước tài khoản | [`PasswordResetIntegrationTest`](../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) | Kẻ tấn công đăng ký trước bằng email nạn nhân. Nạn nhân nhận mã qua `forgot-password`, đặt lại mật khẩu (`204`), email được xác minh, mã xác minh cũ bị xóa. Mật khẩu của kẻ tấn công trả `401`, nạn nhân đăng nhập được. Job dọn chỉ xóa tài khoản chưa xác minh quá 7 ngày. |
| Khóa vai trò ADMIN ở CSDL | `MigrationPreflightIntegrationTest`, `FlywaySchemaIntegrationTest` | Như [bảng trên](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị). |
| Tách bước migration | JAR `prod` trên DB tạm có role chủ sở hữu không phải superuser và role ứng dụng riêng | Chế độ `--app.migrate-only=true` áp dụng V1–V10, preflight qua rồi thoát mã `0`, không mở Tomcat hay tác vụ nền. Backend không có credential migration và tắt Flyway vẫn trả `/readyz` `200`. Bằng role ứng dụng, `ALTER`/`DISABLE TRIGGER` và `DROP TRIGGER` trên `audit.audit_log` bị từ chối vì không phải chủ sở hữu, `UPDATE users SET role_id` bị từ chối quyền, thêm ADMIN bị trigger chặn. `docker compose config` hợp lệ với các overlay scale, TLS và profile giám sát; chỉ `migrate` có `DB_MIGRATION_*`. |
| Hạn phiên ADMIN | [`AdminSessionHardeningIntegrationTest`](../src/test/java/com/example/busbooking/integration/AdminSessionHardeningIntegrationTest.java), `AuthServiceTest` | Cookie phiên ADMIN có `Max-Age` 43.200 giây. Làm mới sau 29 phút thành công và giữ hạn tuyệt đối; thêm 31 phút rảnh trả `401` và ghi `idle_timeout`. Phiên USER giữ hạn 7 ngày và không bị giới hạn thời gian rảnh. |
| Khóa TOTP | `AdminSessionHardeningIntegrationTest`, `AuthServiceTest` | Sai 4 lần rồi đúng thì bộ đếm về 0. Sai 5 lần thì mã đúng cũng trả `401`, thiếu mã vẫn trả `403 TOTP_REQUIRED`, có sự kiện `auth.totp_locked`. Sau 59 phút vẫn khóa, sau 1 giờ đăng nhập được. |

Chưa chạy trong đợt này: `docker compose up` đầy đủ, hai `*SmokeIT`, kiểm thử frontend (không có thay đổi frontend), `architecture.py` và hồi quy hiệu năng. Thư cảnh báo khi TOTP bị khóa được bổ sung ở [đợt 2](#gia-cố-bảo-mật-đợt-2-ngày-15122026). Một lần chạy toàn bộ có 3 kiểm thử `NotificationQueueIntegrationTest` lỗi chập chờn; chạy riêng hai lần và chạy lại toàn bộ đều qua.

### Gia cố bảo mật đợt 2 ngày 15/12/2026

Kiểm tra trên cây làm việc dựa trên `f2cc32c`, Java 21, PostgreSQL 16 và Spring Boot 4.0.10. `mvnw clean verify` chạy 541 kiểm thử, không lỗi, bỏ qua 1 kiểm thử Redis. Hai `*SmokeIT` qua với Mailpit (bỏ qua hai ca `mailpit.burst` như CI). 82 kiểm thử frontend qua, gồm kiểm thử trình duyệt thật với Playwright 1.65.2. `architecture.py` trên JAR không có vi phạm. `ApiSurfaceTest` giữ nguyên; `ErrorContractTest` và [đặc tả OpenAPI](openapi.json) được cập nhật theo các thay đổi hợp đồng có chủ đích bên dưới.

| Thay đổi | Bằng chứng | Kết quả |
|---|---|---|
| Giới hạn đồng thời theo tài khoản | [`BookingAdmissionTest`](../src/test/java/com/example/busbooking/api/BookingAdmissionTest.java) | Khi một tài khoản đã có 2 yêu cầu giữ, xác nhận hoặc hủy đang xử lý, yêu cầu thứ ba bị từ chối ngay (`503`, nhãn `user_full`). Tài khoản khác vẫn được phục vụ. Yêu cầu lỗi vẫn trả lại suất. |
| Ghi sự kiện bảo mật | [`TripBookingIntegrationTest`](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java), [`alerts.yml`](../deploy/observability/alerts.yml) | USER xác nhận và hủy vé sinh đúng hai dòng `booking.confirmed`, `booking.cancelled`; gọi lặp lại không sinh thêm. Tạo địa điểm, nhà xe, tuyến, xe và sửa địa điểm có audit. `401`, `403`, `429` và sai OTP email chỉ ghi log kèm IP. `promtool check rules` hợp lệ với 11 luật. |
| Thư cảnh báo bảo mật | `NotificationQueueIntegrationTest`, `TotpServiceTest`, `FlywaySchemaIntegrationTest` | Đổi mật khẩu và đặt lại mật khẩu mỗi lần xếp đúng một job `SECURITY_ALERT`; worker gửi cả hai. Thiết lập TOTP và lần sai thứ 5 (khóa TOTP) gửi thư cho chủ tài khoản. V11 cài được trên DB trống và nâng cấp từ V10. |
| Lộ thông tin nhỏ | `TripControllerTest`, `TripBookingIntegrationTest`, `AdminManagementIntegrationTest`, `AuthHttpIntegrationTest` | `departureDate` ngoài khoảng [hôm qua, một năm sau] trả `400`. Vé của tài khoản khác trả `404` cho xem, xác nhận và hủy. Gửi lại OTP trong thời gian chờ trả `202` và không gửi thư. Body đặt vé có `unitPrice` trả `400 INVALID_REQUEST`. |
| Mã 8 số | `HmacVerificationCodeProviderTest`, `PasswordResetIntegrationTest`, `AuthServiceIntegrationTest` | Mã xác minh và mã đặt lại có 8 chữ số; vẫn hạn 10 phút và 5 lần sai mỗi mã. TOTP giữ 6 số. |
| Chính sách mật khẩu | [`AuthInputPolicyTest`](../src/test/java/com/example/busbooking/business/AuthInputPolicyTest.java), `PasswordPolicyHttpTest` | Mật khẩu mới cần 12–128 ký tự, không bắt buộc chữ hoa hay ký tự đặc biệt, và bị chặn nếu thuộc 10.000 mật khẩu phổ biến (lấy từ SecLists, chỉ gồm mục từ 12 ký tự). Mật khẩu demo `matkhau123` vẫn đăng nhập được. |
| Chuỗi cung ứng | `docker build`, Trivy 0.69.3 | Base image ghim theo digest, có Dependabot cho Maven, Docker và GitHub Actions. Lần quét đầu phát hiện 4 lỗ hổng CRITICAL đã có bản vá trong Tomcat 11.0.24, nên nâng Spring Boot 4.0.8 lên 4.0.10 (Tomcat 11.0.27). Sau đó quét file và quét image đều không còn lỗ hổng CRITICAL có bản vá. |
| Cấu hình mặc định | `SmtpTransportGuardTest`, `ActuatorIntegrationTest`, `docker compose config` | JAR không còn `application-test.properties`. Ngoài `dev`, SMTP từ xa không bật STARTTLS làm backend từ chối khởi động. `env`, `heapdump` và các endpoint nhạy cảm khác không được mở. Cổng `5173` bind `127.0.0.1` trừ khi đặt `FRONTEND_BIND`. |

Chưa chạy trong đợt này: `docker compose up` đầy đủ, CI trên GitHub và hồi quy hiệu năng (`run_acceptance.py`, `run_hotspot_scaling.py`) cho giới hạn theo tài khoản và audit trong khóa chuyến. Kiểm chứng môi trường Render chưa làm. `NotificationQueueIntegrationTest` vẫn có 4 kiểm thử lỗi chập chờn; lỗi này tái hiện cả trên `f2cc32c` chưa có thay đổi.

### Tính toàn vẹn của nhật ký kiểm toán

| Tình huống | Kết quả |
|---|---|
| Ghi nhật ký | PostgreSQL nhận `auth.login`, `auth.logout`, `trip.cancelled` và `booking.refunded`. |
| [Quyền trên bảng](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

### Đối chiếu Java với schema

[Quyền sở hữu bảng](04-database-design.md#41-tổng-quan) và [thiết kế mã nguồn](06-code-organization.md#63-từng-module) xác định module xử lý từng lỗi. Bảng sau liên kết các rủi ro với mã nguồn và [kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/).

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

[ConstraintViolations](../src/main/java/com/example/busbooking/platform/api/ConstraintViolations.java) đọc trường `constraint` trong lỗi PostgreSQL qua chuỗi nguyên nhân. Cách này xử lý cả SQLSTATE `23P01` khi Hibernate không trích được tên ràng buộc. Nếu không có tên phù hợp, adapter ném lại lỗi gốc.

| Adapter | Tên ràng buộc hoặc chỉ mục được nhận diện |
|---|---|
| `BusOperatorRepositoryAdapter` | `uk_bus_operators_normalized_name`, `uk_bus_operators_normalized_email` |
| `LocationRepositoryAdapter` | `uk_locations_normalized_identity` |
| `RouteRepositoryAdapter` | `uk_routes_origin_destination` |
| `VehicleRepositoryAdapter` | `uk_vehicles_license_plate` |
| `TripRepositoryAdapter` | `trips_vehicle_schedule_no_overlap` |

### CI trên nhánh dev

Theo [cấu hình CI](../.github/workflows/ci.yml), ba nhóm kiểm tra có phạm vi khác nhau.

| Job | Nội dung | Kết quả tại `48477a5` |
|---|---|---|
| `verify` | Maven với PostgreSQL 16 và Redis 7, kiểm tra ranh giới trong JAR, hai bài kiểm thử HTTP và SMTP, kiểm thử frontend và Chromium | Đạt |
| `load-harness` | Kiểm thử bộ công cụ tạo tải và xử lý báo cáo bằng Python | Đạt |
| `docker-image` | Build image và kiểm tra cấu hình Compose mặc định, `metrics` và `dashboard` | Đạt |

Job `load-harness` kiểm tra chính bộ công cụ. Để xác nhận SLO của ứng dụng cần chạy [bộ nghiệm thu](../load-tests/ACCEPTANCE.md) trên phiên bản và môi trường cần đánh giá.

### Trước và sau khi tách module

Đợt quét JAR ban đầu kiểm tra bảng hằng trong bytecode của 47 lớp nghiệp vụ. Trong phạm vi đó, không tìm thấy phụ thuộc trực tiếp vào các package hạ tầng.

Tại mốc `V34`, `mvnw verify` với PostgreSQL 16 và Redis 7 chạy thành công 393 bài JUnit, không bỏ qua bài nào. Hai bài `*SmokeIT` chạy riêng. Hồ sơ cùng đợt ghi nhận 33 bài frontend và 35 bài kiểm thử bộ công cụ tạo tải.

| Phép kiểm tra | Kết quả |
|---|---|
| `ModularityTests` | `ApplicationModules.verify()` kiểm tra cả 8 module tại mốc V34 và không phát hiện vi phạm. |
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

## 8.4. Đánh giá hiệu năng

### Dashboard, kiểm tra sẵn sàng và giới hạn giữ ghế

- [Bản OpenAPI](openapi.json) có 44 thao tác. Chromium kiểm tra màn hình tổng quan chỉ gọi một API quản trị, hiển thị đúng cả trạng thái có 0 bản ghi và giữ bộ lọc khi chuyển trang danh sách chuyến. Kiểm thử tích hợp đối chiếu các số đếm với PostgreSQL và kiểm tra quyền ADMIN có 2FA.
- [Kiểm thử đặt vé](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) chiếm 4 suất xử lý của một chuyến. Yêu cầu tiếp theo trên chuyến đó nhận `503` kèm `Retry-After: 1`, trong khi một chuyến khác vẫn nhận `201`.
- [Kiểm thử Actuator](../src/test/java/com/example/busbooking/api/ActuatorIntegrationTest.java) xác nhận `GET /readyz` trả trạng thái trên cổng API và các đường dẫn `/actuator/*` vẫn tách riêng.

Kiểm tra local ngày 13/12/2026 trên JAR sau thay đổi với PostgreSQL 16 tạm và 13.539 chuyến giả lập. Phản hồi tổng quan có 239 byte JSON. Với `size=20`, các trang 0, 676 và 677 lần lượt trả 20, 19 và 0 chuyến, cùng tổng số 13.539. Khi ngắt rồi khôi phục kết nối DB, `/readyz` chuyển từ `200 UP` sang `503 DOWN` và trở lại `200 UP`.

Trước khi tối ưu, thử 4 đợt, mỗi đợt 160 client cùng giữ ghế trên một chuyến mới có 40 ghế, một JVM, giới hạn 4 yêu cầu mỗi chuyến và chờ 200 ms. Đợt đầu có 4 lượt giữ ghế thành công. Ba đợt tiếp theo có 21, 17 và 24 lượt thành công, các yêu cầu còn lại nhận `503`. Cả 4 đợt đều đối soát đúng số ghế. Kịch bản gửi một lần, không thử lại. Kết quả cho thấy tỷ lệ từ chối vẫn cao và chưa đủ để kết luận hệ thống đạt SLO.

### Đo tranh ghế trên local ngày 13/12/2026

Dùng [kịch bản hotspot](../load-tests/README.md#3-so-một-và-hai-backend-khi-tranh-ghế) trên Windows, Java 21, heap tối đa 512 MiB mỗi JVM, PostgreSQL 16 trong Docker. Mỗi cấu hình chạy 5 đợt trên cùng máy với bộ tạo tải. Tách đợt đầu để tránh gộp chi phí khởi động. Bốn đợt sau có tổng cộng 640 yêu cầu ban đầu, mỗi đợt 160 người giữ một ghế trên cùng một chuyến mới có 40 ghế. Độ trễ trong bảng là trung vị của p95 từng đợt. Mỗi JVM cho tối đa 4 giao dịch cho một chuyến và 8 giao dịch trên tất cả các chuyến.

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

### Đọc dữ liệu trên local ngày 14/12/2026

- **Lịch sử vé** — [Kiểm thử giao diện](../frontend/app.test.cjs) hiển thị 20 vé thuộc 20 chuyến bằng một yêu cầu. [Kiểm thử Discovery](../src/test/java/com/example/busbooking/discovery/DiscoveryModuleTest.java) đối chiếu ID khi chuyến trả về khác thứ tự, gồm cả chuyến đã hủy và đã kết thúc.
- **Môi trường** — Một JVM Java 21, `-Xmx1g`, PostgreSQL 16 trong Docker với 2 CPU và 2 GiB RAM. Cùng máy Windows tạo tải và chạy API. Dữ liệu gồm 101 địa điểm, 100 tuyến, 100 xe, 50.000 chuyến tương lai.
- **Kịch bản GUEST** — 60% tìm chuyến theo điểm đi và đến, 20% xem chi tiết, 20% lấy danh sách địa điểm. Mỗi trang tìm chuyến có 20 dòng và tổng 500 kết quả. Độ trễ tính từ thời điểm dự kiến gửi đến khi client đọc và kiểm tra JSON.
- **So sánh** — Bản trước đã có xử lý email bất đồng bộ và cache tuyến, xe. Bản sau bổ sung cache địa điểm, chỉ số và thông tin chuyến trong lịch sử vé. Mỗi bản khởi động tải 10 giây ở 150 yêu cầu/giây rồi đo 30 giây cho từng mức.

| Yêu cầu/giây | Số yêu cầu mỗi bản | P95 chung trước → sau | P99 chung trước → sau | P95 địa điểm trước → sau |
|---:|---:|---:|---:|---:|
| 200 | 6.000 | 17,2 → 17,3 ms | 21,5 → 21,6 ms | 9,2 → 8,8 ms |
| 500 | 15.000 | 10,0 → 13,5 ms | 15,7 → 19,3 ms | 7,8 → 6,9 ms |

Đo lại theo thứ tự bản sau rồi bản trước. Mỗi bản nhận ngay 500 yêu cầu/giây khi API sẵn sàng, liên tiếp 4 lượt × 15 giây.

| Chỉ số | Trước | Sau |
|---|---:|---:|
| P95 chung trong 15 giây đầu | 492,9 ms | 793,4 ms |
| P99 chung trong 15 giây đầu | 701,3 ms | 922,8 ms |
| Trung vị P95 chung của 3 lượt tiếp theo | 9,4 ms | 9,7 ms |
| Trung vị P95 địa điểm của 3 lượt tiếp theo | 7,5 ms | 5,7 ms |

- **Địa điểm** — Trong 6.000 yêu cầu ở lần đo lại, bản mới ghi nhận 5.998 hit, 2 miss, 0 lượt dùng bản cũ và 0 lỗi nạp. Không có cập nhật danh mục trong phép đo.
- **Giới hạn** — Mỗi bản trả đúng 51.000 phản hồi qua hai kịch bản, chưa tính khởi động tải ở 150 yêu cầu/giây. Cả hai vượt ngưỡng P95 trong 15 giây đầu khi nhận tải đột ngột. Một lần khởi động mỗi bản chưa đủ để xác định nguyên nhân chênh lệch. Chưa đo tải hỗn hợp cùng giữ ghế hoặc độ mới sau thay đổi dữ liệu.

#### Làm nóng API và đồng bộ phiên bản danh mục (V8)

So sánh `462d645` với bản có [kiểm tra phiên bản và làm nóng API](adr/ADR-008-cache-catalogue-snapshots.md). Mỗi bản khởi động JVM ba lần trên cùng bộ dữ liệu 50.000 chuyến đã nạp. Mỗi lần gửi 500 yêu cầu/giây ngay sau HTTP 200 từ `/readyz`, dùng tỷ lệ 60/20/20 như trên. Mỗi lần đo 15 giây, 7.500 phản hồi hợp lệ, không có lỗi.

| Chỉ số | Trước (3 lần) | Sau (3 lần) |
|---|---|---|
| P95 tìm chuyến (ms) | 193,9 / 832,3 / 774,9 | 117,7 / 22,9 / 22,5 |
| P99 tìm chuyến (ms) | 351,4 / 1.122,4 / 1.043,3 | 283,3 / 45,8 / 49,6 |
| P95 chung (ms) | 146,9 / 781,9 / 728,6 | 115,0 / 19,2 / 19,2 |
| Từ khi chạy JVM đến readiness (giây) | 11,29 / 17,89 / 15,71 | 17,03 / 16,28 / 15,05 |
| Thời gian riêng của bước làm nóng (ms) | Tắt | 662 / 553 / 405 |

- **Độ mới danh mục** — Hai JVM dùng chung PostgreSQL, TTL 10 phút, kiểm tra phiên bản mỗi giây. Sau ba lần đổi tên địa điểm bằng SQL, cả hai API địa điểm và tìm chuyến trả tên mới trên cả hai JVM sau 779–913 ms tính từ lúc lệnh SQL kết thúc. Giao dịch rollback giữ nguyên tên. Kết quả là quan sát với truy vấn lặp, không phải giới hạn cứng.
- **Phạm vi** — Khởi động mới JVM trên DB đang chạy. Kịch bản này chỉ đo lượt đọc. Ba lượt đo mỗi bản chưa đủ để dự báo độ trễ production.

Đã đối chiếu 15 bảng và tên 111 cột trên PostgreSQL 16 sau migration V8 với [sơ đồ chương 04](04-database-design.md#42-sơ-đồ-quan-hệ-erd) và [các bản ERD](diagrams/erd/README.md). [Kiểm thử quyền](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) xác nhận tài khoản ứng dụng đọc được phiên bản, không được cập nhật trực tiếp.

### Tải hỗn hợp mùa lễ trên local ngày 14/12/2026

**Đạt mức tải mùa lễ của [ASR-04](02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu) với chuyến thường.** Mỗi cửa sổ 300 giây hoàn tất 150.000 lượt đọc và 3.000 lượt giữ ghế thành công. Tổng cộng 459.000 yêu cầu chính, không có lỗi.

| Điều kiện | Cách đo |
|---|---|
| Môi trường | Một JVM Java 21, heap 256–1.024 MiB. PostgreSQL 16, Flyway V8, Docker 2 CPU và 2 GiB RAM. Máy Windows chạy cả API và bộ tạo tải. |
| Dữ liệu | 10.000 USER, 50.000 chuyến ban đầu, 40 ghế/chuyến. Mỗi yêu cầu giữ một ghế trên một chuyến riêng, dùng JWT của bộ kiểm tải và khóa idempotency riêng. |
| Lịch gửi | Hai luồng độc lập theo thời gian định trước (open model). Mỗi giây gửi 300 lượt tìm chuyến, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế. Không thử lại. |
| Thời gian | Làm nóng 180 giây. Đo liên tục ba cửa sổ 300 giây trên cùng JVM và DB. Độ trễ tính từ lịch gửi tới khi nhận và kiểm tra phản hồi. |
| Cách tính | Đếm phản hồi hoàn tất trong từng cửa sổ. Tính phân vị theo lịch gửi, kể cả phản hồi về sau ranh giới cửa sổ. Không cộng các truy vấn kiểm chứng vào tải mục tiêu. |

| Thao tác | Cửa sổ 1 | Cửa sổ 2 | Cửa sổ 3 | Ngưỡng P95 / P99 (ms) |
|---|---:|---:|---:|---:|
| Tìm chuyến | 11,12 / 17,47 | 11,68 / 18,80 | 11,73 / 18,51 | 300 / 800 |
| Chi tiết chuyến | 6,14 / 11,34 | 6,23 / 12,10 | 6,41 / 11,08 | 300 / 800 |
| Địa điểm | 5,63 / 9,32 | 5,77 / 10,28 | 5,79 / 9,70 | 300 / 800 |
| Giữ ghế | 12,88 / 21,65 | 12,63 / 20,84 | 12,82 / 21,27 | 500 / 1.000 |

**Độ mới dữ liệu** — Thời gian lớn nhất từ khi API ghi trả thành công tới khi client kiểm tra được giá trị mới. Mỗi lần kiểm tra đều thấy dữ liệu mới ngay ở lần đọc đầu tiên.

| Dữ liệu | Số mẫu | Lớn nhất | Yêu cầu |
|---|---:|---:|---|
| Vé vừa giữ trong lịch sử USER | 9.000 | 34,00 ms | Đọc ngay |
| Ghế còn lại trên chi tiết và tìm chuyến | 900 | 100,21 ms | ≤ 60 giây |
| Giá mới trên chi tiết và tìm chuyến | 9 | 10,95 ms | ≤ 60 giây |
| Chuyến đã hủy trên chi tiết và kết quả tìm kiếm | 9 | 8,56 ms | ≤ 30 giây |
| Số chuyến theo trạng thái trên dashboard ADMIN sau hủy | 9 | 21,80 ms | ≤ 60 giây |

- **Đối soát** — Tính cả làm nóng, 10.800 phản hồi HTTP 201 khớp với 10.800 vé và 10.800 khóa idempotency. Khi kết thúc có 6.003 vé `HELD` và 4.797 vé `EXPIRED`. Không có mã vé trùng, lệch tồn ghế hay sai số tiền. Chín chuyến bổ sung dùng để kiểm tra đổi giá và hủy chuyến.
- **Giới hạn** — Đây là phép đo ở tải cố định trên local. Chưa xác định công suất tối đa, khả năng chịu tải khi tranh ghế cùng chuyến hoặc hiệu năng trên Cloud.

### Tối ưu cache và truy vấn đọc ngày 14/12/2026

So sánh bản V8 đã có kiểm tra phiên bản và làm nóng với bản bổ sung [chỉ mục và gia hạn cache](adr/ADR-008-cache-catalogue-snapshots.md), ETag và [phép chiếu khi đọc chuyến](adr/ADR-002-compose-trip-read-models.md). Mỗi bản dùng một bản sao riêng của cùng DB, một JVM, 30 giây làm nóng và 120 giây đo ở tải 500 lượt đọc/s cùng 10 lượt giữ ghế/s. Client luôn tải đủ nội dung để so sánh cùng lượng dữ liệu.

| Thao tác | Số yêu cầu mỗi bản | P95 trước → sau (ms) | P99 trước → sau (ms) |
|---|---:|---:|---:|
| Tìm chuyến | 36.000 | 12,28 → 11,80 | 24,86 → 20,29 |
| Chi tiết chuyến | 12.000 | 6,80 → 6,50 | 16,67 → 12,38 |
| Địa điểm | 12.000 | 5,94 → 5,86 | 11,28 → 11,00 |
| Giữ ghế | 1.200 | 13,64 → 13,16 | 27,42 → 23,07 |

| Chỉ số | Trước | Sau |
|---|---:|---:|
| Số lượt nạp bản sao danh mục | 12 | 2 |
| Câu SQL nạp toàn bộ địa điểm, tuyến hoặc xe | 18 | 3 |
| Tổng số lệnh bắt đầu bằng `SELECT` | 113.281 | 113.265 |
| Số cột lấy cho mỗi chuyến trong trang tìm kiếm | 10 | 8 |
| Thời gian CPU của JVM trong 120 giây | 127,73 giây | 123,27 giây |
| Heap trung bình / cao nhất quan sát được | 155,98 / 187,33 MiB | 146,96 / 218,76 MiB |
| Bộ nhớ tiến trình (RSS) trung bình | 687,78 MiB | 692,93 MiB |
| Kết nối Hikari đang dùng trung bình / cao nhất | 1,34 / 5 | 1,54 / 4 |
| Số luồng chờ kết nối cao nhất quan sát được | 0 | 0 |

- **Cách đo** — Các lượt nạp và SQL tính cả khởi động và làm nóng qua Micrometer và `pg_stat_statements`. CPU, bộ nhớ và kết nối lấy mẫu mỗi 2 giây trong cửa sổ đo. Không thay đổi danh mục trong phép so sánh.
- **Đối soát** — Cả hai bản trả đúng 61.200 phản hồi theo lịch gửi. Tính theo thời điểm hoàn tất trong cửa sổ, bản trước có 59.999 lượt đọc, bản sau có 60.000, mỗi bản có 1.200 lượt giữ ghế. Tính cả làm nóng, 1.500 vé mỗi bản khớp dữ liệu PostgreSQL, số ghế, số tiền và khóa idempotency.
- **Kiểm tra riêng trên hai JVM** — ETag của danh sách 101 địa điểm từ JVM thứ nhất cho phản hồi `304` ở JVM thứ hai, giảm thân phản hồi từ 8.565 byte xuống 0 byte. Khi đổi tên địa điểm, hai JVM trả danh sách và kết quả tìm chuyến mới sau 923 và 979 ms tính từ khi lệnh SQL kết thúc. Khi giữ khóa trên bảng phiên bản ở DB tạm, 24 yêu cầu có ETag hoàn tất trong 47 ms trong lúc yêu cầu kiểm tra phiên bản vẫn chờ.
- **Giới hạn** — Đây là một cặp phép đo, chưa tách riêng tác động của từng thay đổi. Số lượt nạp danh mục giảm rõ rệt, tổng số truy vấn thay đổi ít. Heap cao nhất và RSS trung bình tăng ở lần đo này.

**Kiểm tra khởi động** — Trong 30 giây làm nóng của phép so sánh trên, P95 tìm chuyến của bản mới lên 377,33 ms. Bộ tạo tải gửi trễ hơn 100 ms ở 971/15.300 yêu cầu (6,35%), vượt ngưỡng 5% của [cấu hình kiểm tải](../load-tests/config/acceptance.yaml). Chưa xác định nguyên nhân. Các lần đo riêng ngay sau `/readyz` bỏ bước lấy OpenAPI và thu thập số liệu JVM trong lúc tạo tải.

| Kịch bản riêng | Kết quả trên bản mới |
|---|---|
| Ba lần khởi động, mỗi lần đọc 500 lượt/s trong 15 giây | P95 tìm chuyến 44,3 / 17,5 / 17,5 ms. Không có lỗi. |
| Một lần khởi động, 500 lượt đọc/s cùng 10 lượt giữ ghế/s trong 30 giây | P95/P99 tìm chuyến 19,73/28,66 ms, giữ ghế 23,05/432,59 ms. Đủ 15.300 phản hồi hợp lệ theo lịch gửi. Không có yêu cầu gửi trễ quá 100 ms. |

### Phân trang và khởi động nguội ngày 14/12/2026

[Kịch bản local](../load-tests/README.md#5-tìm-chuyến-và-khởi-động-nguội) · [Quyết định thiết kế](adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến)

| Điều kiện | Cách đo |
|---|---|
| Môi trường | Windows, Java 21, một JVM giới hạn heap 512 MiB. Client và JVM dùng hai nhóm CPU logic riêng (4 và 12) trên cùng máy. PostgreSQL 16 trong Docker, 2 CPU, 2 GiB RAM. |
| Dữ liệu | DB mới cho mỗi lần khởi động, 50.000 chuyến, 100 tuyến, 500 chuyến/tuyến. Mỗi điểm đi hoặc đến khớp 10 tuyến. Mỗi lượt giữ một ghế trên một chuyến riêng. |
| Tải | Mỗi giây gửi 300 lượt tìm chia đều cho 6 kiểu, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế. Không thử lại. |
| Cửa sổ | Đo 30 giây từ khi phát hiện `/readyz` trả 200. Lần thứ ba chạy thêm 120 giây liên tục. Không lấy OpenAPI hay thu thập số liệu JVM trong lúc đo. |
| Cách tính | P95/P99 tính từ lịch gửi, kể cả phản hồi về sau ranh giới. Thông lượng tính theo thời điểm hoàn tất kiểm tra phản hồi trong cửa sổ. |

**Cách kiểm soát phép đo**

- Bộ tạo tải kiểm tra `perf_counter` sau mỗi lần chờ và từ chối lượt đo có yêu cầu gửi sớm. Đã loại các lượt thăm dò dùng đồng hồ cũ vì có phản hồi hoàn tất trước cửa sổ dự kiến. Chưa đủ dữ liệu để quy riêng mẫu 377,33 ms trước đây cho client hay API.
- Bản gốc `4ad0cda` (SHA-256 JAR `ba963bd467b2`) dừng sau 9,63 giây khi có 2.001 yêu cầu đang chờ. Chưa đủ 30 giây để so sánh trực tiếp các phân vị. Bản mới dùng JAR `9271dac681ae`. Cả hai nạp dữ liệu và chạy `ANALYZE`, không gọi `VACUUM` thủ công.
- Với `page=2000&size=20`, `EXPLAIN ANALYZE` ghi nhận PostgreSQL đọc ngược 10.000 dòng qua `idx_trips_bookable_departure` để lấy 20 dòng. Đọc từ đầu cần đi qua 40.020 dòng. Tổng 50.000 chuyến vẫn được đếm chính xác.

**Khởi động nguội** · 500 lượt đọc/s và 10 lượt giữ ghế/s. Hai phân vị tìm kiếm là giá trị cao nhất theo từng phân vị trong 6 kiểu tìm.

| Lượt | P95 / P99 tìm kiếm (ms) | P95 / P99 giữ ghế (ms) | Đọc hoàn tất | Giữ ghế hoàn tất |
|---|---:|---:|---:|---:|
| 1 | 34,94 / 86,38 | 111,97 / 1.146,02 | 14.998 | 300 |
| 2 | 26,52 / 72,09 | 33,78 / 639,58 | 14.998 | 300 |
| 3 | 51,00 / 110,59 | 215,90 / 1.229,87 | 14.998 | 300 |

- Cả ba lần đạt ngưỡng độ trễ đọc, mỗi lần có 2 lượt đọc hoàn tất sau giây thứ 30. Cả ba cửa sổ thiếu 2 lượt đọc so với mục tiêu 15.000. P99 giữ ghế vượt 1.000 ms ở lần 1 và 3.
- Không có yêu cầu gửi trễ quá 100 ms. Độ trễ trên đường giữ ghế khi khởi động cần được đo riêng để xác định nguyên nhân.

**Tải ổn định trong 120 giây của lần 3** — Đạt 60.000 lượt đọc và 1.200 lượt giữ ghế hoàn tất trong cửa sổ. Mỗi nhóm đạt ngưỡng độ trễ [ASR-04](02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu).

| Thao tác | Số yêu cầu theo lịch | P95 (ms) | P99 (ms) |
|---|---:|---:|---:|
| Cặp điểm đi và đến | 6.000 | 10,53 | 14,71 |
| Chỉ điểm đi | 6.000 | 10,61 | 14,51 |
| Chỉ điểm đến | 6.000 | 10,84 | 15,21 |
| Theo ngày | 6.000 | 10,76 | 20,66 |
| Không lọc, trang đầu | 6.000 | 14,42 | 22,37 |
| Không lọc, trang 2.000 | 6.000 | 18,66 | 25,77 |
| Chi tiết chuyến | 12.000 | 7,12 | 11,29 |
| Địa điểm | 12.000 | 7,05 | 10,26 |
| Giữ ghế | 1.200 | 13,58 | 18,84 |

- **Đối soát** — Cả ba lần chạy ở 500 lượt đọc/s trả đúng 107.100 phản hồi theo lịch, gồm 2.100 lượt giữ ghế. Số vé, số tiền, khóa idempotency và tồn ghế khớp PostgreSQL.
- **Giới hạn** — Trên toàn bộ 150 giây của lần 3, 15.000 yêu cầu không lọc tạo 14.515 truy vấn đếm sau khi trừ một truy vấn làm nóng theo `pg_stat_statements`. Mức giảm phụ thuộc số yêu cầu trùng đang chạy. Chưa kiểm chứng khi nhiều người tranh ghế cùng chuyến hay trên Cloud.

**Đối chứng ở 510 lượt đọc/s** — Trong 30 giây đầu, 15.298/15.300 lượt đọc và 300/300 lượt giữ ghế hoàn tất trong cửa sổ. Hai lượt đọc còn lại hoàn tất sau ranh giới. P95/P99 tìm kiếm cao nhất là 24,08/63,45 ms, giữ ghế là 36,19/956,59 ms. Cả 15.600 phản hồi hợp lệ. Đây là một lần đo riêng trên local.

### So sánh A/B khi khởi động ngày 14/12/2026

**Chẩn đoán** — Hai JAR tạm ghi mốc thời gian trên lượt giữ ghế đầu tiên. Mẫu ngăn xếp cho thấy Jackson khởi tạo bộ đọc JSON và Hibernate Validator nạp quy tắc kiểm tra `BookingRequest`. Khoảng từ sau tra cứu người dùng tới khi vào controller mất 739–868 ms. Trong một lượt chẩn đoán sau khi làm nóng, khoảng này còn 148 ms. Các JAR chẩn đoán không tham gia A/B.

| Điều kiện | Thiết lập |
|---|---|
| A · `618d5b94bd` | Bản local đã tối ưu truy vấn, phân trang và gộp yêu cầu đồng thời. |
| B · `7bb92e9103` | Thêm [làm nóng dữ liệu đầu vào](../src/main/java/com/example/busbooking/reservation/internal/web/BookingRequestWarmup.java) và giới hạn chờ [truy vấn dùng chung](adr/ADR-002-compose-trip-read-models.md#gộp-yêu-cầu-đồng-thời-request-coalescing) ở 500 ms. |
| [A/B Benchmark](../load-tests/README.md#so-sánh-ab) | Ba cặp AB, BA, AB. Mỗi lượt chạy JVM Java 21 mới, heap tối đa 512 MiB. Trên cùng máy Windows, JVM dùng 12 CPU logic, client dùng 4 CPU logic còn lại. |
| Dữ liệu | PostgreSQL 16 trong Docker, 2 CPU, 2 GiB RAM. Sáu DB riêng sao từ cùng DB mẫu sau `VACUUM (ANALYZE) trips`. 50.000 chuyến, 100 tuyến, 10.000 USER tạo tải. |
| Lịch gửi | Mỗi giây có 50 lượt cho mỗi kiểu tìm kiếm ở bảng trên, 100 lượt xem chi tiết, 100 lượt xem địa điểm và 10 lượt giữ ghế trên các chuyến khác nhau. |
| Cửa sổ | Đo 30 giây đầu sau readiness và 60 giây tiếp theo. Đếm số hoàn tất đúng cửa sổ, tính độ trễ theo lịch gửi và báo cáo trung vị các phân vị của ba JVM cho từng bản. |

| Chỉ số | A | B |
|---|---:|---:|
| Thời gian đến readiness, trung vị | 14,56 s | 14,96 s |
| Lượt giữ ghế đầu tiên, trung vị | 1.050,19 ms | 423,45 ms |
| P99 giữ ghế 30 giây đầu, cặp 1 / 2 / 3 (ms) | 793,89 / 650,70 / 744,07 | 115,53 / 137,09 / 123,65 |
| P95 / P99 giữ ghế 30 giây đầu (ms) | 43,91 / 744,07 | 19,77 / 123,65 |
| P95 / P99 tìm kiếm 30 giây đầu (ms) | 26,48 / 46,71 | 20,30 / 27,78 |
| P95 / P99 giữ ghế 60 giây tiếp theo (ms) | 9,87 / 11,82 | 9,88 / 12,30 |
| P95 / P99 tìm kiếm 60 giây tiếp theo (ms) | 12,85 / 16,74 | 12,85 / 15,29 |
| Lượt đạt ngưỡng độ trễ ở cả hai cửa sổ | 3/3 | 3/3 |
| Lượt đạt thông lượng trong 30 giây đầu | 0/3 | 0/3 |
| Lượt đạt thông lượng trong 60 giây tiếp theo | 2/3 | 2/3 |

- **Độ trễ** — Với tìm kiếm, lấy giá trị cao nhất trong sáu kiểu cho từng phân vị của mỗi JVM rồi lấy trung vị. P99 giữ ghế lúc khởi động giảm 83,4%. Khi ổn định, P99 giữ ghế tăng 0,48 ms. Thời gian đến readiness dao động 12,38–15,07 s ở A và 11,33–15,08 s ở B.
- **Thông lượng** — Trong 30 giây đầu, A hoàn tất 14.997–14.998/15.000 lượt đọc, B hoàn tất 14.998/15.000 ở cả ba lần. Lượt đọc cuối được lên lịch trước ranh giới 2 ms. Các phản hồi đến muộn được tính vào cửa sổ hoàn tất thực tế. Cả sáu lượt chạy đều chưa đạt đủ tiêu chí ở mức gửi 500 lượt đọc/s.
- **Đối soát** — Cả sáu lượt có bộ tạo tải hợp lệ, 270.000 phản hồi đọc và 5.400 phản hồi giữ ghế đúng kỳ vọng, không có lỗi. Tất cả lượt giữ ghế hoàn tất đúng cửa sổ. Booking, số tiền, khóa idempotency và tồn ghế khớp PostgreSQL.
- **Đo riêng ở 510 lượt đọc/s** — B hoàn tất 15.297 lượt đọc và 300 lượt giữ ghế trong 30 giây đầu, 30.598 lượt đọc và 600 lượt giữ ghế trong 60 giây tiếp theo. P99 giữ ghế lần lượt là 72,28 và 29,66 ms. Cả hai cửa sổ đạt ngưỡng thông lượng và độ trễ, với kết quả đối soát đúng.
- **Giới hạn chờ truy vấn dùng chung** — Trên DB tạm, giữ khóa bảng `trips` để chặn truy vấn đầu tiên. Yêu cầu trùng trả `503` với `Retry-After: 1` sau 532 ms, trong khi PostgreSQL chỉ có một truy vấn đang đợi khóa. Sau khi nhả khóa, yêu cầu đầu tiên và yêu cầu kế tiếp đều trả `200`.

### Đối chiếu truy cập dữ liệu V8 và V9 ngày 14/12/2026

- **A** — Commit `7fa4373`, Flyway V8.
- **B** — Thêm năm chỉ mục V9, tạo điều kiện truy vấn ADMIN theo bộ lọc và dùng `UPDATE ... RETURNING` cho xác nhận, hủy, hoàn tiền.
- **Môi trường** — PostgreSQL 16 local trong Docker, 2 CPU và 2 GiB RAM. Mỗi cặp AB, BA, AB dùng hai JVM riêng với heap tối đa 512 MiB. Mỗi lượt dùng DB riêng sao từ cùng dữ liệu gốc, B áp dụng V9 trước khi đo.
- **Phân vị** — Trung vị của ba kết quả từng bản. Với tìm chuyến, lấy phân vị cao nhất trong sáu kiểu ở mỗi lượt trước khi tính trung vị.

#### Đọc và giữ ghế

[Kiểm tải hỗn hợp](../load-tests/README.md#so-sánh-ab) với 50.000 chuyến và 10.000 USER. Gửi 500 lượt đọc/s và 10 lượt giữ ghế/s. JVM dùng 12 CPU logic, bộ tạo tải dùng 4 CPU logic.

| Thao tác | A · P95 / P99 (ms) | B · P95 / P99 (ms) |
|---|---:|---:|
| Tìm chuyến, 30 giây đầu | 25,71 / 66,03 | 26,05 / 58,05 |
| Giữ ghế, 30 giây đầu | 29,98 / 183,42 | 29,35 / 172,89 |
| Tìm chuyến, 30 giây tiếp theo | 17,36 / 23,13 | 18,05 / 23,26 |
| Xem chuyến, 30 giây tiếp theo | 6,87 / 10,66 | 7,24 / 12,42 |
| Địa điểm, 30 giây tiếp theo | 6,81 / 10,14 | 7,14 / 10,65 |
| Giữ ghế, 30 giây tiếp theo | 12,75 / 17,00 | 13,51 / 18,28 |

Cả sáu lượt đạt ngưỡng độ trễ, bộ tạo tải hợp lệ, 180.000 phản hồi đọc và 3.600 lượt giữ ghế đúng kỳ vọng, dữ liệu đối soát khớp. Mỗi lượt hoàn tất 14.998/15.000 lượt đọc trong 30 giây đầu và 15.000 lượt đọc ở cửa sổ sau. Bài đo trả mã thoát 1 do cửa sổ đầu thiếu hai lượt đọc. P99 giữ ghế khi ổn định tăng ở cả ba cặp.

#### Ghi dữ liệu và tranh ghế

[Đo vòng đời booking](../load-tests/README.md#ab-cho-ghi-dữ-liệu-và-tranh-ghế) với 12 client chạy liên tục. Mỗi chu kỳ giữ, xác nhận rồi hủy một vé. Sau đó 160 USER cùng tranh 40 ghế trên một chuyến mới, ba đợt mỗi JVM, không thử lại. Phân vị của đợt tranh ghế tính trên mọi phản hồi, lấy trung vị trong JVM rồi giữa ba JVM.

**Vòng ngắn** — 120 chu kỳ làm nóng, 1.200 chu kỳ đo mỗi JVM, dùng chung CPU. Thông lượng theo ba cặp là 207,54 / 149,96 / 137,25 chu kỳ/s ở A và 123,65 / 155,99 / 161,85 ở B. Mỗi bản giữ đủ 360 ghế qua chín đợt. A có một lỗi kết nối, B có 29 phản hồi 503. P95 tranh ghế lần lượt là 440,86 và 516,96 ms.

**Vòng dài** — Tách 12 CPU logic cho JVM và 4 CPU logic cho client. Làm nóng 1.200 chu kỳ rồi đo 4.800 chu kỳ mỗi JVM. Cả sáu lượt đối soát đúng số vé, trạng thái, số tiền, khóa idempotency và tồn ghế.

| Chỉ số | A · V8 | B · V9 |
|---|---:|---:|
| Chu kỳ/s theo cặp 1, 2, 3 | 249,29 / 178,47 / 240,68 | 271,69 / 288,74 / 238,38 |
| Chu kỳ/s trung vị | 240,68 | 271,69 |
| P95 / P99 giữ ghế (ms) | 33,72 / 42,13 | 26,99 / 34,52 |
| P95 / P99 xác nhận (ms) | 35,48 / 45,46 | 27,52 / 33,39 |
| P95 / P99 hủy (ms) | 37,47 / 45,87 | 29,50 / 37,70 |
| P95 / P99 tranh ghế, mọi phản hồi (ms) | 369,94 / 398,81 | 397,96 / 425,63 |
| P95 tranh ghế, chỉ HTTP 201 (ms) | 223,19 | 199,43 |
| Thời gian giữ đủ 40 ghế (ms) | 248,58 | 236,39 |
| Tổng HTTP 201 / 409 / 503 qua 9 đợt | 360 / 1.012 / 68 | 360 / 1.080 / 0 |

- **Truy cập dữ liệu** — Trong 6.000 chu kỳ gồm cả làm nóng, `pg_stat_statements` ghi nhận 36.001–36.002 câu SELECT trực tiếp từ bảng booking ở A và 24.001 ở B. Hai bản đều có 12.000 câu UPDATE trực tiếp. B tiết kiệm khoảng hai lượt đọc mỗi chu kỳ. Bộ đếm có thể gồm truy vấn nền.
- **Ghi** — Trung vị tăng 12,9%, B nhanh hơn ở hai trong ba cặp. Chưa đo thông lượng hoàn tiền. Kiểm thử tích hợp bao phủ nghiệp vụ này.
- **Tranh ghế** — Cả 18 đợt giữ đúng 40 ghế. B giảm thời gian giữ đủ ghế, P95 của yêu cầu thành công giảm 10,6% nhưng P95 mọi phản hồi tăng 7,6%. Số 503 thay đổi giữa vòng ngắn và vòng dài. Kết quả áp dụng cho một JVM local, chưa đánh giá tải nhiều instance hoặc mức ảnh hưởng lên chuyến thường.
- **Giới hạn** — Dữ liệu SQL quản trị có sẵn lịch sử booking. Các lượt HTTP bắt đầu với 50.000 chuyến và bảng booking trống. Phép đo HTTP so sánh cả nhóm thay đổi, không xác định riêng chi phí từng chỉ mục.

### Kế hoạch truy vấn SQL

#### V8 và V9 · Truy vấn ADMIN

[Phép đo SQL](../load-tests/sql/README.md) dùng 49.542 chuyến và 202.291 booking. So sánh V8 ban đầu, V8 chỉ đổi truy vấn, V9 thêm năm chỉ mục trên dữ liệu sao từ V8. Đảo thứ tự ở vòng chẵn, chạy năm vòng, mỗi cấu hình gồm 21 câu với cả `force_custom_plan` và `force_generic_plan`. Bảng ghi trung vị thời gian thực thi SQL theo kế hoạch chung, đơn vị ms. Mỗi trang có tối đa 20 dòng.

| Phép đo | V8 ban đầu | V8 đổi truy vấn | V9 |
|---|---:|---:|---:|
| Trang booking mới nhất | 30,251 | 26,886 | 0,049 |
| Đếm toàn bộ booking | 16,725 | 12,561 | 12,294 |
| Trang booking chờ hoàn tiền | 11,373 | 11,493 | 0,053 |
| Trang booking theo chuyến | 17,641 | 0,036 | 0,036 |
| Trang booking theo USER | 10,492 | 0,041 | 0,035 |
| Đếm booking theo USER | 10,113 | 0,164 | 0,571 |
| Trang chuyến theo tuyến | 3,222 | 2,403 | 0,033 |
| Trang chuyến theo ngày | 3,512 | 2,601 | 0,026 |
| Kiểm tra tuyến chưa có chuyến | 2,000 | 2,148 | 0,030 |
| Kiểm tra xe chưa có chuyến | 2,085 | 2,349 | 0,029 |
| Kiểm tra tuyến chưa có chuyến đang hoạt động | 3,788 | 3,845 | 4,092 |

- PostgreSQL báo tổng dung lượng năm chỉ mục mới là 20 MB trước vòng đo lặp và 22 MB sau khi chạy lại bộ Q1–Q8. Kế hoạch riêng cho truy vấn kiểm tra tuyến chưa có chuyến đang hoạt động giảm từ 3,645 xuống 0,012 ms, trong khi kế hoạch chung chậm hơn. Hai chế độ ép kế hoạch giúp đánh giá độ nhạy của truy vấn. Tần suất từng chế độ khi ứng dụng chạy thực tế còn phụ thuộc PostgreSQL.
- Câu đếm tổng vẫn chiếm phần lớn thời gian SQL của trang booking không lọc. Phép đo không bao gồm chi phí HTTP và ánh xạ dữ liệu.
- Bộ Q1–Q8 bổ sung hai câu đếm tổng tìm chuyến. Mỗi schema chạy 20 kế hoạch có ghi kết quả, gồm 10 câu trước và sau khi tạm bỏ chín chỉ mục trong giao dịch.

#### Các mốc trước

**Kịch bản tại mốc V5.** [Hướng dẫn chạy trên DB tạm](../load-tests/sql/README.md) thêm 200.000 booking vào dữ liệu mẫu rồi so sánh Q1–Q8 có và không có chín chỉ mục. Các truy vấn quản trị và kiểm tra tham chiếu chạy riêng. Trên PostgreSQL 16 tạm, ba lệnh trong hướng dẫn hoàn tất 44 lượt `EXPLAIN` có ghi kết quả, gồm 8 truy vấn × 2 cấu hình chỉ mục và 14 truy vấn × 2 chế độ lập kế hoạch. Sau `ROLLBACK`, cả 40 chỉ mục vẫn còn. Lần kiểm tra này xác nhận quy trình chạy, chưa thiết lập baseline thời gian cho V5.

**Kết quả lịch sử (V22).** Phép đo `EXPLAIN (ANALYZE, BUFFERS)` dùng bộ dữ liệu riêng gồm 50.000 chuyến và 100.000 booking. Ba chỉ mục `V22` được bật và tắt trong cùng giao dịch. Thời gian dưới đây chỉ tính thực thi SQL, tách biệt với phép đo API.

| Truy vấn | Kế hoạch khi có chỉ mục `V22` | Không có `V22` | Có `V22` |
|---|---|---:|---:|
| Đếm ghế đã xác nhận theo chuyến | `Index Scan` trên `idx_bookings_trip_status` | 5,984 ms | 0,222 ms |
| Lọc chuyến đến mốc chuyển trạng thái | `BitmapOr` trên 2 chỉ mục một phần cho `SCHEDULED` và `IN_PROGRESS` | 3,700 ms | 0,016 ms |

### Baseline hiệu năng API

**Phiên bản đo** [`919bcef`, ngày 24/11/2026](../load-tests/results/phase2-before-after.json). Máy Windows chạy đồng thời công cụ tạo tải, backend và PostgreSQL. Độ phân giải đồng hồ khoảng 15,6 ms. Chỉ dùng các số liệu này để tham chiếu cho môi trường và phiên bản đã đo.

| Thành phần | Cấu hình |
|---|---|
| Máy và JVM | Windows, 16 luồng, Java 21, `-Xmx1g` |
| PostgreSQL | 16.15 trong Docker, 2 CPU, 2 GiB RAM |
| Dữ liệu | DB sạch với 50.000 chuyến tương lai, 100 tuyến và 500 tài khoản kiểm tải |

#### Tìm chuyến có lọc và đặt vé rải đều

Mỗi kịch bản chạy 3 lượt với 40 người dùng ảo (VU) với vai trò `USER`, nghỉ 30–70 ms giữa các thao tác. Mỗi lượt khởi động 8 giây và đo 18 giây. Bảng ghi trung vị của 3 lượt, kèm khoảng nhỏ nhất–lớn nhất trong ngoặc.

| Kịch bản | p95 (ms) | p99 (ms) | Thông lượng |
|---|---:|---:|---:|
| Tìm chuyến có bộ lọc | 250 (109–328) | 328 (140–437) | 225,0 (187,0–450,5) phản hồi 2xx/s |
| Đặt vé rải đều | 234 (140–375) | 359 (203–531) | 223,4 (170,1–321,7) booking/s |

Cả hai kịch bản đều không ghi nhận lỗi. Không có trường hợp DB đã lưu booking nhưng client mất phản hồi.

#### Danh sách chuyến không lọc

Một client gửi yêu cầu tuần tự, khởi động 3 lượt và thu 12 mẫu đo.

| Số chuyến mỗi phản hồi | Dung lượng JSON trung vị | Độ trễ trung vị |
|---:|---:|---:|
| 50.000 | 23.216.895 byte | 1.812 ms |

#### Nhiều USER tranh ghế trên cùng một chuyến

Mỗi lượt dùng một chuyến mới có 40 ghế. Mỗi client gửi một yêu cầu. Mỗi mức đồng thời chạy 3 lượt.

| Client đồng thời | HTTP `201` | HTTP `409` | HTTP `503` | p95 mọi phản hồi (ms) |
|---:|---:|---:|---:|---:|
| 20 | 20 | 0 | 0 | 297 |
| 80 | 40 | 40 | 0 | 907 |
| 160 | 40 | 120 | 0 | 1.531 |

Ở mức 160 client, p95 riêng của phản hồi `201` là **578 ms** (437–1.094 ms). Tất cả các lượt đều đối soát đúng số booking, số ghế còn lại và tổng tiền.

## 8.5. Đối chiếu tiêu chuẩn

Nhóm tự đối chiếu các tiêu chí đã chọn cho backend, frontend, triển khai và bộ kiểm tải với Flyway V1–V12. Mỗi dòng là một tiêu chí trong phạm vi dự án. **Có căn cứ** nghĩa là nhóm đã chỉ ra cơ chế hoặc phép kiểm tra liên quan. **Một phần** cho biết còn thiếu điều kiện. **Không áp dụng** dành cho tình huống ngoài phạm vi. Kết quả tự đánh giá chỉ áp dụng cho các tiêu chí liệt kê dưới đây. Dự án chưa có kết luận chứng nhận độc lập trong báo cáo này.

| Nhóm tiêu chí | Có căn cứ | Một phần | Không áp dụng |
|---|---:|---:|---:|
| [ISO/IEC 25010:2023](#851-isoiec-250102023) | 7 | 1 | 1 |
| [OWASP API Security Top 10 (2023)](#852-owasp-api-security-top-10-2023) | 8 | 0 | 2 |
| [OWASP ASVS v4.0.3 (Levels 1–2)](#853-owasp-asvs-v403-levels-12) | 13 | 0 | 1 |
| [NIST SP 800-63B](#854-nist-sp-800-63b) | 7 | 2 | 0 |
| [RFC 7519, RFC 8725, RFC 6238 & RFC 9110](#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) | 7 | 0 | 1 |
| [ISTQB CT-PT & ISO/IEC 25023](#856-istqb-ct-pt--isoiec-25023) | 4 | 0 | 0 |
| **Tổng** | 46 | 3 | 5 |

**Tài liệu tham chiếu** · [ISO/IEC 25010:2023](https://iso25000.com/index.php/en/iso-25000-standards/iso-25010) · [OWASP API Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x00-header/) · [OWASP ASVS v4.0.3 (L1–L2)](https://owasp.org/www-project-application-security-verification-standard/) · [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html) · [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519) · [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725) · [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238) · [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110) · [OpenAPI 3](https://spec.openapis.org/oas/latest.html) · [ISTQB CT-PT](https://www.istqb.org/certifications/performance-testing) · [ISO/IEC 25023](https://www.iso.org/standard/35747.html)

### 8.5.1. ISO/IEC 25010:2023

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| Functional Suitability | Có căn cứ | JUnit tests (`src/test/java/com/example/busbooking/`), `*SmokeIT` live smoke tests, frontend unit tests (`frontend/app.test.cjs`) and browser tests. See [Mục 8.2](#82-nghiệp-vụ-và-tính-nhất-quán) for recorded verification results. |
| Performance Efficiency | Một phần | SLOs in [`acceptance.yaml`](../load-tests/config/acceptance.yaml) and [`ACCEPTANCE.md`](../load-tests/ACCEPTANCE.md). The [historical baseline](../load-tests/results/phase2-before-after.json) covers `919bcef`. The modular build still needs full acceptance and soak runs. |
| Compatibility | Có căn cứ | REST/JSON API with an OpenAPI 3 operation inventory ([`openapi.json`](openapi.json)); containerized stacks in `compose.yaml` & `deploy/`. |
| Interaction Capability | Có căn cứ | Static UI (`frontend/`) covering search, seat holds (HTTP `Date` countdown sync), booking history/cancel, auth + TOTP 2FA, profile update, password change; WCAG 2.1 AA semantics (skip-link, landmarks, `aria-current`, modal ARIA + `role="alert"`, `aria-busy`, `aria-pressed`, `prefers-reduced-motion`, AA contrast); frontend tests in `frontend/app.test.cjs` and browser suites. |
| Reliability | Có căn cứ | `Idempotency-Key` (`V3`), PostgreSQL GiST schedule exclusion (`V3`), durable email queue `notification_jobs` written in the business transaction and claimed with `FOR UPDATE SKIP LOCKED` + lease (`V4`), cancellation refund workflow (`V3`), seat holds `HELD -> CONFIRMED/EXPIRED` (`V3`); zero seat/revenue drift in oracle check. |
| Security | Có căn cứ | `202` anti-enumeration registration, 15-min JWTs + 7-day refresh token rotation/reuse revocation (`V1`), per-user seat cap, 128-char Unicode password hashing, transactional audit trail in `audit.audit_log` (`V5`), mandatory TOTP for privileged `ADMIN` operations (`V1`), TLS/header hardening. |
| Maintainability | Có căn cứ | Modular monolith of 9 Spring Modulith modules with published `api` packages and private `internal` packages; boundaries checked in CI (`ModularityTests`, `ArchitectureRulesTest`, `GateRejectsViolationsTest`); Ports & Adapters inside each module; 12 versioned Flyway migrations (V1–V12); decisions recorded in [`adr/`](adr/); diagrams in [`diagrams/`](diagrams/). |
| Flexibility | Có căn cứ | Env-driven config (`.env.example`, `.env.docker.example`), pluggable `local`/`redis` rate-limit backend, Compose overlays (`deploy/compose.scale.yaml`, `deploy/compose.tls.yaml`), `render.yaml`, loopback Actuator port. |
| Safety | Không áp dụng | Web ticket reservation software; no physical or safety-critical actuation. |

</details>

### 8.5.2. OWASP API Security Top 10 (2023)

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| API1: Broken Object Level Authorization | Có căn cứ | Ownership checks in `BookingService` (`get`, `confirm`, `cancel`) → `404`, same as a missing booking; verified in `TripBookingIntegrationTest`, `BookingServiceTest`. |
| API2: Broken Authentication | Có căn cứ | HS256 JWT verified against DB state and `token_version` per request (`CurrentUserLoader`, `V1`), per-IP/per-account rate limits, 7-day opaque refresh token rotation + reuse revocation (`V1`), constant-time login comparison, `202` registration anti-enumeration. |
| API3: Broken Object Property Level Authorization | Có căn cứ | DTOs reject unknown properties (`@JsonAnySetter rejectUnknown`, `additionalProperties = FALSE`); Jackson rejects enum ordinals (`fail-on-numbers-for-enums=true`); no API changes a user's role (`ADMIN` is granted outside the application). |
| API4: Unrestricted Resource Consumption | Có căn cứ | `PageQuery` max size `100`, `AuthRateLimitFilter` on [seven authentication endpoints](05-api-design.md#531-authentication) including `/api/auth/refresh`, `BookingAdmission` concurrency caps, Nginx `client_max_body_size 1m`. |
| API5: Broken Function Level Authorization | Có căn cứ | Explicit method/path RBAC in `SecurityConfig` (`USER`, `ADMIN`), `/api/auth/2fa/**` for `ADMIN` enrollment and `/api/admin/**` for `ADMIN` after 2FA, fallback `anyRequest().denyAll()`; the route surface is frozen by `ApiSurfaceTest`. |
| API6: Unrestricted Access to Sensitive Business Flows | Có căn cứ | Throttling on register, login, OTP verify/resend, password reset, refresh; `BookingService` caps active (`HELD` + `CONFIRMED`) seats per user per trip (`booking.max-seats-per-user-per-trip=10`) inside the locked trip transaction. |
| API7: Server Side Request Forgery (SSRF) | Không áp dụng | No endpoint accepts URLs or initiates outbound HTTP requests from user input. |
| API8: Security Misconfiguration | Có căn cứ | Explicit origin-only CORS (wildcards rejected at startup); Swagger disabled by default; loopback Actuator (`show-details=never`); `CSP` in `nginx-app.conf` and `render.yaml`; other security headers (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`) configured across `SecurityConfig`, `nginx-app.conf` and `render.yaml`; TLS 1.2/1.3 AEAD, `ssl_session_tickets off`, HSTS `includeSubDomains`, ACME (`deploy/compose.tls.yaml`); loopback bind for DB, backend, Mailpit, and optional monitoring ports. |
| API9: Improper Inventory Management | Có căn cứ | The [OpenAPI inventory](openapi.json) covers all 44 operations checked by `ApiSurfaceTest`. [OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) compares the published document with Springdoc and checks [required authentication response fields](05-api-design.md#55-openapi-swagger) and pagination headers. |
| API10: Unsafe Consumption of APIs | Không áp dụng | Communicates only with configured PostgreSQL, Redis, and SMTP services; no third-party REST APIs consumed. |

</details>

### 8.5.3. OWASP ASVS v4.0.3 (Levels 1–2)

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| V1: Architecture, Design & Threat Modeling | Có căn cứ | Modular monolith with Ports & Adapters inside each module; `ApplicationModules.verify()` and ArchUnit rules (no persistence types in contracts, SQL only on a module's own tables, no nested business transactions, audit outcome exception in ADR-006) run in CI; decisions in [`adr/`](adr/). |
| V2: Authentication | Có căn cứ | `$sha256-bcrypt$` hashing (`BCryptPasswordHasher`), dummy-hash timing equalization on login, `202` anti-enumeration (`AuthService`, `SmtpEmailVerificationSender`), 8-digit HMAC email codes (10-min TTL, 5 attempts), mandatory RFC 6238 TOTP for privileged `ADMIN` operations (`V1`) with a 1-hour lockout after 5 consecutive wrong codes (`V10`). Password reset also works for unverified accounts and verifies the mailbox; unverified accounts are purged after 7 days. |
| V3: Session Management | Có căn cứ | 15-min HS256 JWTs + opaque refresh tokens (`V1`): 7-day absolute lifetime for `USER`; 12-hour absolute and 30-minute idle timeout for `ADMIN`; logout, password change, and reset increment `users.token_version` (`V1`) and revoke all `refresh_tokens`; rotated refresh token reuse revokes all user sessions (`AuthServiceTest`, `JwtAuthIntegrationTest`). |
| V4: Access Control | Có căn cứ | `CurrentUserLoader` checks active status, verification state, role, and `token_version` per request; deny-by-default `SecurityConfig` and `BookingService` ownership checks. |
| V5: Validation, Sanitization & Encoding | Có căn cứ | `AuthFieldValidator`, `AuthInputPolicy`, Bean Validation on DTOs, `@JsonAnySetter` unknown-field rejection, parameterized SQL/JPA queries. |
| V6: Stored Cryptography | Có căn cứ | `SecureRandom` for OTPs/refresh tokens/TOTP seeds; SHA-256 + BCrypt for passwords; HMAC-SHA256 for OTP digests; SHA-256 for refresh tokens; AES-256-GCM (`PayloadCipher`) for queued email payloads and TOTP secrets at rest. |
| V7: Error Handling & Logging | Có căn cứ | `JdbcAuditRecorder.record` commits events with business changes, including denials for token reuse and invalid reset codes. `recordOutcome` uses a separate transaction for login denials and invalid refresh tokens. The separate runtime role can read and append only. Triggers block updates, truncation and deletion of events up to 90 days old. Frequent denials (`401`, `403`, `429`, wrong email codes) go only to `security-audit.log` with the client IP; database audit rows carry `client_ip`. See [ADR-006](adr/ADR-006-isolate-audit-schema.md) for operational log limitations. |
| V8: Data Protection | Có căn cứ | `Cache-Control: no-store` on auth responses; `toString()` redaction on auth commands/DTOs/`JwtProperties`; PostgreSQL `logServerErrorDetail=false`. |
| V9: Communication | Có căn cứ | TLS 1.2/1.3 AEAD, `ssl_session_tickets off`, HSTS `includeSubDomains` (`deploy/nginx/nginx-tls.conf`); SMTP STARTTLS required by default (`spring.mail.properties.mail.smtp.starttls.*=true`). |
| V10: Malicious Code | Có căn cứ | Application base images pinned by digest (`maven`, `eclipse-temurin:21-jre`) with Dependabot updates for Maven, Docker and GitHub Actions; CI runs Trivy on the repository and the image and fails on fixable CRITICAL findings; compose images pinned by tag (`postgres:16`, `nginx:1.27-alpine`, `grafana/grafana:11.2.0`, `prom/prometheus:v2.54.1`); non-root `USER app` in `Dockerfile`. |
| V11: Business Logic | Có căn cứ | `Idempotency-Key` (`V3`), atomic `UPDATE ... RETURNING` seat reservation, `BookingAdmission`, GiST overlap exclusion (`V3`), seat-hold expiration (`V3`), per-user seat cap, refund state machine (`V3`). |
| V12: Files & Resources | Không áp dụng | No file upload or user-supplied file serving. |
| V13: API & Web Service | Có căn cứ | `415 Unsupported Media Type` on non-JSON bodies, explicit CORS, `client_max_body_size 1m`, `AuthRateLimitFilter`, [OpenAPI operation inventory](openapi.json). |
| V14: Configuration | Có căn cứ | Swagger off by default, Actuator on `127.0.0.1:8081`, startup fail-fast validation on missing/weak `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, missing separate migration credentials outside `dev`/`test`, or wildcard CORS. |

</details>

### 8.5.4. NIST SP 800-63B

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| Minimum length (≥ 8 chars, no composition rules) | Có căn cứ | `AuthInputPolicy.registrationPassword` enforces 12–128 Unicode code points with no composition rules, for new passwords only (`AuthInputPolicyTest`, `PasswordPolicyHttpTest`). |
| Long password support (≥ 64 chars, no truncation) | Có căn cứ | Up to 128 Unicode code points (`AuthInputPolicy.MAX_PASSWORD_CODE_POINTS`) via `$sha256-bcrypt$` pre-hash (`BCryptPasswordHasher`, `BCryptPasswordHasherTest`). |
| Common password blocklist | Có căn cứ | Case-insensitive blocklist of 10,000 common passwords of 12+ characters (`common-passwords.txt`, derived from SecLists) loaded once into memory and enforced on register, change, and reset (`AuthInputPolicyTest`). |
| Salted slow KDF | Có căn cứ | Salted BCrypt (cost 10) with SHA-256 pre-hash (`BCryptPasswordHasher`). |
| Authentication throttling | Có căn cứ | `AuthRateLimitFilter` đếm riêng mỗi cặp IP và endpoint trên bảy API. Theo tài khoản, đăng nhập và đổi mật khẩu có bộ đếm riêng, hai thao tác thiết lập và xác nhận TOTP dùng chung một bộ đếm. Xem [giới hạn xác thực](05-api-design.md#531-authentication). |
| No arbitrary password expiration | Có căn cứ | No forced periodic password rotation. |
| Out-of-band OTP controls | Có căn cứ | 8-digit `SecureRandom` codes, 10-min TTL, max 5 attempts, HMAC-SHA256 digests with constant-time compare (`EmailVerificationRepositoryAdapter`, `PasswordResetRepositoryAdapter`). |
| MFA (AAL2) for privileged accounts | Một phần | `ADMIN` must enroll in TOTP and sign in again to access privileged APIs. `GUEST` and `USER` cannot use these privileges. TOTP uses six digits, 30-second steps, a ±1 step window, AES-256-GCM storage, a `totp_last_step` replay guard and a 1-hour lockout after 5 consecutive failures (`V10`). [Recovery requires an operator](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). |
| Session timeouts & TLS transport | Có căn cứ | 15-min access token; refresh expiry 7 days absolute for `USER`, 12 hours absolute plus 30 minutes idle for `ADMIN` (AAL2 reauthentication bounds), with revocation on logout/reset; TLS 1.2/1.3 + HSTS (`deploy/compose.tls.yaml`). |

</details>

### 8.5.5. RFC 7519, RFC 8725, RFC 6238 & RFC 9110

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| Algorithm pinning (RFC 8725) | Có căn cứ | `JwtService` restricts JJWT parser strictly to `HS256` (rejects `alg=none` and other algorithms). |
| Signing key entropy (RFC 7518 / 8725) | Có căn cứ | `JwtProperties.validatedSigningKey` requires Base64 key decoding to ≥ 32 bytes (256 bits) at startup (`JwtPropertiesTest`). |
| Claim validation (RFC 7519) | Có căn cứ | `JwtService.verify` validates `iss`, positive numeric `sub`, `iat <= now`, and strict `now < exp` (0 clock skew). |
| Minimal JWT payload (RFC 8725) | Có căn cứ | Claims restricted to `sub`, `iss`, `iat`, `exp`, `ver` (`JwtServiceTest.issuesOnlyIdentityAndRequiredClaimsWithTtlInSeconds`). |
| Short TTL & revocation (RFC 8725) | Có căn cứ | 15-min default JWT (`jwt.expiration-ms=900000`), `ver` checked against `users.token_version` (`V1`), rotatable opaque refresh tokens (`V1`, `POST /api/auth/refresh`) lasting 7 days for `USER` and at most 12 hours for `ADMIN`. |
| Audience `aud` (RFC 7519 / 8725) | Không áp dụng | Single service acts as both issuer and sole resource server. |
| TOTP (RFC 6238) | Có căn cứ | `Rfc6238TotpProvider` (HMAC-SHA1, 6 digits, 30s step, ±1 window) + atomic `totp_last_step` replay check, 5-failure lockout (`V10`); verified against Appendix B vectors in `TotpServiceTest`. |
| HTTP semantics & caching (RFC 9110) | Có căn cứ | Semantic status codes (`200`/`201`/`202`/`204`/`400`/`401`/`403`/`409`/`429`/`503`), `Retry-After` on `429` and on `503` for booking overload, database contention or rate limit store failures, `Date` exposed in CORS, `409` on `Idempotency-Key` payload conflict, `Cache-Control: no-store` on auth responses (`AuthController`). |

</details>

### 8.5.6. ISTQB CT-PT & ISO/IEC 25023

<details><summary>Xem căn cứ đối chiếu</summary>

| Tiêu chí | Đánh giá | Căn cứ |
|---|---|---|
| Workload taxonomy (ISTQB CT-PT) | Có căn cứ | Smoke, load (`read`/`write`/`mixed`), spike, recovery, and soak profiles in [`load-tests/ACCEPTANCE.md`](../load-tests/ACCEPTANCE.md) & `load-tests/scripts/`. |
| Latency & error-rate SLOs (ISO/IEC 25023) | Có căn cứ | `acceptance.yaml` gates: read p95 ≤ 300 ms, write p95 ≤ 500 ms, unexpected error rate ≤ 0.1%. |
| Resource & scaling metrics (ISO/IEC 25023) | Có căn cứ | Prometheus + Grafana + `postgres-exporter` track Hikari pending threads, endpoint p95/p99, `log_lock_waits`; see [test procedures](../load-tests/README.md) for 1-vs-3 soak and 1-vs-2 hotspot scaling. |
| CI automation | Có căn cứ | [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs Maven verify (PostgreSQL/Redis), `frontend/app.test.cjs`, `load-tests/tests/`, Docker build, and Compose check. |

</details>

## 8.6. Ma trận kiểm chứng ASR

Mỗi dòng dẫn đến tiêu chí nghiệm thu của một ASR. [Ma trận truy vết ở chương 02](02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability) nối các ASR với nhu cầu nghiệp vụ và quyết định thiết kế. **Một phần** cho biết mới có bằng chứng cho một số điều kiện. **Chưa đạt** chỉ ra điều kiện cụ thể bị vi phạm. **Chưa đo** cho biết chưa đủ dữ liệu để kết luận.

| Yêu cầu | Trạng thái | Bằng chứng và giới hạn |
|---|---|---|
| [ASR-01](02-architecture-drivers.md#asr-01--tính-đúng-đắn-của-giao-dịch) | Một phần | [15 đợt tranh ghế](#đo-tranh-ghế-trên-local-ngày-13122026) đối soát đúng tồn ghế, mã vé và khóa chống trùng. Đã kiểm tra chính sách hủy 30 và 60 phút trên hai vé cùng chuyến. |
| [ASR-02](02-architecture-drivers.md#asr-02--độ-bền-và-khôi-phục-dữ-liệu) | Chưa đo | Cần diễn tập khởi động lại và mất máy chủ DB. Kiểm tra RPO bằng 0 khi khởi động lại, ≤ 1 phút cho vé khi mất máy và RTO ≤ 1 giờ. |
| [ASR-03](02-architecture-drivers.md#asr-03--xử-lý-chuyến-nóng) | Chưa đạt | [Đo lại P1](#tranh-ghế-sau-khi-sửa-p1), chỉ 4/21 đợt đạt ngân sách P95 chuyến thường. Hai đợt khởi động có P99 chuyến nóng vượt 2 giây. |
| [ASR-04](02-architecture-drivers.md#asr-04--hiệu-năng-và-độ-mới-dữ-liệu) | Một phần | [Tải hỗn hợp mùa lễ](#tải-hỗn-hợp-mùa-lễ-trên-local-ngày-14122026) đạt mục tiêu ổn định và độ mới trong các mẫu kiểm tra. Đã đo [tải đọc riêng](#đọc-dữ-liệu-trên-local-ngày-14122026) và [sáu kiểu tìm kiếm](#phân-trang-và-khởi-động-nguội-ngày-14122026). [So sánh A/B](#so-sánh-ab-khi-khởi-động-ngày-14122026) cho thấy P99 giữ ghế đạt ngưỡng ở cả ba cặp. Thông lượng đọc trong 30 giây đầu còn thiếu 2–3 lượt khi gửi đúng 500 lượt/s. Cần kiểm chứng thêm tải hỗn hợp ngày thường, đăng nhập, xác nhận, hủy vé và đỉnh mở bán 3–5 lần tải mùa lễ. |
| [ASR-05](02-architecture-drivers.md#asr-05--khả-năng-mở-rộng) | Chưa đo | Cần đo thông lượng đạt SLO khi tăng từ một lên ba instance với DB chưa bão hòa. Phép đo tranh 40 ghế trên một đến ba JVM chưa xác nhận mức tăng ≥ 2,1 lần. |
| [ASR-06](02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập) | Một phần | Có [kiểm thử thiết lập và khôi phục 2FA](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị). Đã kiểm tra [khóa TOTP, hạn phiên ADMIN và chặn tự cấp ADMIN ở CSDL](#gia-cố-bảo-mật-ngày-15122026). Chưa có xác thực lại cho thao tác quản trị phá hủy. Giới hạn 5 phiên cho USER và 2 phiên cho ADMIN còn là đề xuất. |
| [ASR-07](02-architecture-drivers.md#asr-07--tính-sẵn-sàng-và-chịu-lỗi) | Một phần | Có [kiểm tra trạng thái sẵn sàng](#dashboard-kiểm-tra-sẵn-sàng-và-giới-hạn-giữ-ghế). Đã [thử phục hồi khi dừng JVM và mô phỏng cảnh báo worker](#xử-lý-bất-đồng-bộ-và-phục-hồi). Cần đo tỷ lệ sẵn sàng của từng chức năng tìm chuyến và đặt vé, với mục tiêu 99,9% trong điều kiện thường và 99,95% vào mùa lễ. |
| [ASR-08](02-architecture-drivers.md#asr-08--xử-lý-bất-đồng-bộ-tin-cậy) | Một phần | [Kiểm thử hàng đợi](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) kiểm tra ưu tiên OTP khi tồn 1.000 thư hủy chuyến, giới hạn gửi song song, hai worker, gián đoạn 7 ngày và gửi bù. Có [chỉ số và cảnh báo trong log](07-deployment-and-operations.md#giám-sát-tác-vụ-nền). Đã [đo P95 từ yêu cầu HTTP đến Mailpit](#xử-lý-bất-đồng-bộ-và-phục-hồi). Chưa xác nhận P95 và tỷ lệ trùng trên SMTP production hoặc cảnh báo đến người trực. |
| [ASR-09](02-architecture-drivers.md#asr-09--khả-năng-thay-đổi-và-tích-hợp) | Một phần | [BookingService](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) áp dụng số phút báo trước lưu trên vé. Đã kiểm tra nâng cấp từ V5 và thay đổi chính sách trên cùng chuyến. Chưa đo thời gian phát hành thay đổi. |
| [ASR-10](02-architecture-drivers.md#asr-10--vòng-đời-dữ-liệu-và-quyền-riêng-tư) | Một phần | [ADR-006](adr/ADR-006-isolate-audit-schema.md) quy định lưu nhật ký ít nhất 90 ngày. [Phép thử chỉ mục](#kế-hoạch-truy-vấn-sql) với dữ liệu tạo thêm chưa thay thế được benchmark 5 triệu vé. |
| [ASR-11](02-architecture-drivers.md#asr-11--khả-năng-triển-khai) | Chưa đo | [CI trên dev](#ci-trên-nhánh-dev) ghi nhận kết quả kiểm thử. Cần đo ngân sách CI ≤ 15 phút, phát hiện lỗi và rollback mỗi bước ≤ 5 phút. Khi diễn tập quay lui, cần kiểm tra [rủi ro mất thư khi chạy đồng thời worker V5 và V7](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). |

## 8.7. Giới hạn và việc còn mở

### Kiểm chứng tiếp theo

| Hạng mục | Cần kiểm chứng thêm |
|---|---|
| Hiệu năng bản module | Chạy bộ nghiệm thu đầy đủ, bao gồm chi phí đếm tổng và phân trang theo [ADR-002](adr/ADR-002-compose-trip-read-models.md#phân-trang-tìm-chuyến). |
| Tải kéo dài | Chạy soak 30 phút trên bản module theo [kịch bản kiểm tải](../load-tests/README.md). |
| Tranh chấp ghế | Lặp lại phép đo một và hai JVM trên hạ tầng cô lập, theo dõi cả P95 của chuyến thường và P99 của chuyến nóng. |
| Thiết lập và khôi phục 2FA | Ưu tiên cao. Đối chiếu toàn bộ luồng ADMIN với NIST SP 800-63B (AAL2) và ASVS V2. |
| Gia cố bảo mật | Chạy `docker compose up` từ volume trống, CI trên GitHub (gồm bước Trivy) và hồi quy hiệu năng (đọc, ghi, chuyến nóng). |
| Triển khai cloud | Các phép thử `prod` trong báo cáo dùng Docker local. Cần đối chiếu riêng phiên bản đang chạy trên Render và lịch sử Flyway trên Neon. |

### Các thay đổi cần cân nhắc

| Nhóm | Việc | Ghi chú |
|---|---|---|
| Bảo mật | Đề xuất giới hạn số phiên (`USER` 5, `ADMIN` 2) và cho phép chọn đăng xuất một phiên hoặc mọi nơi | [BR-19 hiện yêu cầu thu hồi mọi phiên](adr/ADR-011-secure-browser-sessions.md) khi đăng xuất |
| Bảo mật | Ghi log cho `429` theo tài khoản của đổi mật khẩu và 2FA, và cho lần nhập sai mật khẩu hiện tại | `429` theo IP đã ghi vào `security-audit.log`; đăng nhập bị giới hạn theo tài khoản ghi vào nhật ký kiểm toán |
| Dữ liệu | Backup, PITR, archive, chính sách lưu trữ booking và đối soát định kỳ | Thời hạn lưu booking chưa được chốt |
| Hiệu năng | Giới hạn số phép BCrypt chạy đồng thời | BCrypt dùng chung CPU với các tác vụ đọc |
| Hiệu năng | Giới hạn đặt vé toàn cụm cho chuyến nóng | `BookingAdmission` hiện tính theo từng instance |
| Vận hành | Bầu leader cho các job lặp | Hiện mọi instance đều chạy job, an toàn nhờ khóa dòng, `SKIP LOCKED` và lease |
| Kiến trúc | Cân nhắc event publication registry của Spring Modulith so với hàng đợi hiện có | Không chạy song song hai cơ chế cho cùng một việc |

### Chạy lại các kiểm tra tự động

Dùng JDK 21 và PostgreSQL 16 riêng cho profile `test`. [Cấu hình kiểm thử](../src/test/resources/application-test.properties) (chỉ có trong classpath kiểm thử, không đóng gói vào JAR) đọc `TEST_DB_URL`, `TEST_DB_USERNAME` và `TEST_DB_PASSWORD`. Không trỏ bộ kiểm thử vào cơ sở dữ liệu có dữ liệu cần giữ.

```powershell
$env:TEST_DB_URL = "jdbc:postgresql://localhost:55433/busbooking_test"
$env:TEST_DB_USERNAME = "busbooking_test"
$env:TEST_DB_PASSWORD = [guid]::NewGuid().ToString("N")
$env:POSTGRES_PASSWORD = $env:TEST_DB_PASSWORD
docker run -d --rm --name busbooking-test-db `
  -e POSTGRES_DB=busbooking_test -e POSTGRES_USER=busbooking_test `
  -e POSTGRES_PASSWORD -p 127.0.0.1:55433:5432 postgres:16-alpine
docker exec busbooking-test-db pg_isready -h 127.0.0.1 -U busbooking_test
```

Nếu PostgreSQL đang khởi động, chạy lại lệnh `pg_isready` trong container. Khi kết quả là `accepting connections`, chạy các lệnh sau từ thư mục gốc trong cùng phiên PowerShell. Đặt `TEST_REDIS_PORT` nếu có Redis 7 trên `127.0.0.1` để chạy thêm `RedisRateLimitIntegrationTest`.

```powershell
.\mvnw.cmd -B verify
# Chạy riêng kiểm thử migration khi cần
.\mvnw.cmd -B "-Dtest=FlywaySchemaIntegrationTest" test
```

`FlywaySchemaIntegrationTest` cần quyền `CREATEDB` để tạo và dọn cơ sở dữ liệu tạm. Bộ kiểm thử kiểm tra bảng theo module, khả năng chạy lại migration, trigger thu hồi phiên khi thay đổi TOTP và việc từ chối lịch sử có checksum khác.

Hai lớp `*SmokeIT` chạy riêng với [Mailpit cục bộ](06-code-organization.md#67-gỡ-lỗi-backend-bằng-ide) trên cổng SMTP `1025` và HTTP `8025`. Bộ kiểm thử Python dùng các gói trong [requirements-kaggle.txt](../load-tests/requirements-kaggle.txt).

```powershell
.\mvnw.cmd -B "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" test
python -B -m unittest discover -s load-tests/tests -v
```

Sau khi kiểm thử, dùng `docker stop busbooking-test-db` để dừng và xóa container tạm đã tạo với `--rm`. Xem [kiểm thử frontend](../frontend/README.md#verification), [kịch bản kiểm tải và baseline Kaggle](../load-tests/README.md) và [kiểm tra kế hoạch truy vấn SQL](../load-tests/sql/README.md).

**Tài liệu liên quan** · [Mục lục](README.md) · [So sánh với bản gốc](README.md#so-sánh-với-bản-gốc) · [Đối chiếu tiêu chuẩn](#85-đối-chiếu-tiêu-chuẩn) · [Tiêu chí nghiệm thu](../load-tests/ACCEPTANCE.md)
