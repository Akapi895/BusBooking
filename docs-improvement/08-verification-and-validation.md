# 8. Kiểm chứng và đánh giá (Verification and Validation)

- [8.1. Phạm vi và kết quả chính](#81-phạm-vi-và-kết-quả-chính)
- [8.2. Nghiệp vụ và tính nhất quán](#82-nghiệp-vụ-và-tính-nhất-quán)
- [8.3. Kiến trúc và kiểm toán](#83-kiến-trúc-và-kiểm-toán)
- [8.4. Đánh giá hiệu năng](#84-đánh-giá-hiệu-năng)
- [8.5. Đối chiếu tiêu chuẩn](#85-đối-chiếu-tiêu-chuẩn)
- [8.6. Ma trận kiểm chứng ASR](#86-ma-trận-kiểm-chứng-asr)
- [8.7. Giới hạn và kiểm chứng tiếp theo](#87-giới-hạn-và-kiểm-chứng-tiếp-theo)

## 8.1. Phạm vi và kết quả chính

| Câu hỏi | Kết quả trên Kaggle | Bằng chứng |
|---|---|---|
| Phase 2 cải thiện ở đâu? | Tìm chuyến nhanh hơn ở Normal, High và Mixed. Khi tranh ghế, P95 đặt vé chuyến thường giảm 83,8%. Ở Normal, P95 đặt vé tăng 17,4%. | [15/18 cặp đo hợp lệ](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) |
| Dữ liệu sau kiểm tải có khớp? | 42/42 lượt đối soát S1–S4 đạt. Mỗi vòng trên chuyến nóng bán đúng 40 ghế. | [Đối soát dữ liệu](../load-tests/results/kaggle-1d9940a/reconciliation.csv) |
| Chuyến thường có đạt SLO giữ ghế? | Đạt 3/3 cặp sau 30 giây tải Normal. P95 cao nhất khi có tranh ghế là 270,82 ms. | [ASR-02](#giữ-ghế-trên-chuyến-thường-asr-02) |
| Có thể chốt ngưỡng tải chưa? | Chưa. Kết quả S6 chưa đủ để xác nhận ngưỡng ở độ chính xác 5%. Ở 200 VU, 3/3 lượt gần nhất đạt SLO. Bốn lỗi 503 xuất hiện trước cửa sổ đo. | [S5–S7](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) · [S8](#s8--khả-năng-mở-rộng) |

### CI trên nhánh dev

Cả [bản kiểm tải `1d9940a`](https://github.com/Akapi895/BusBooking/actions/runs/50526504005) và [bản gộp migration `9746723`](https://github.com/Akapi895/BusBooking/actions/runs/50646355787) đều đạt ba job `verify`, `docker-image` và `load-harness`. [Kết quả nghiệm thu trên Kaggle và local](#đối-chiếu-kiểm-tra-kaggle-và-local) được đánh giá riêng.

- [Chạy lại các kiểm tra tự động](#chạy-lại-các-kiểm-tra-tự-động)
- [Ma trận kiểm chứng ASR](#86-ma-trận-kiểm-chứng-asr)

## 8.2. Nghiệp vụ và tính nhất quán

### Hợp đồng OpenAPI của luồng xác thực

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) đối chiếu [đặc tả trong kho mã](openapi.json) với Springdoc. [Chương 05](05-api-design.md#52-danh-sách-các-api-đã-triển-khai) liệt kê các API và quyền truy cập.

| Luồng | Điều kiện kiểm chứng |
|---|---|
| Xác minh email | Mã OTP và mật khẩu đăng ký phải khớp tài khoản đang chờ xác minh. |
| Làm mới phiên | Có refresh cookie `HttpOnly`, CSRF cookie và header `X-XSRF-TOKEN`. |
| Đăng xuất | Kiểm tra CSRF khi dùng cookie. Có thể dùng Bearer JWT khi không có refresh cookie. Phiên đã thu hồi không được làm mới. |
| Thiết lập 2FA lần đầu cho `ADMIN` | Kiểm tra mật khẩu và mã thiết lập do người vận hành cấp. API quản trị chỉ khả dụng sau khi bật 2FA và đăng nhập lại. |
| Giới hạn tần suất | Kiểm tra `429` khi vượt hạn mức và `503` khi kho bộ đếm không khả dụng. Kiểm tra `Retry-After` ở các API có quy định thử lại. |

### Đặt vé và quản lý chuyến

| Tình huống | Kết quả quan sát |
|---|---|
| Hết thời gian chờ khóa DB trước khi ghi (`fault.db_lock_timeout`) | API trả `503` kèm `Retry-After`. DB không có vé hoặc khóa chống trùng mới, tồn ghế giữ nguyên. Sau khi nhả khóa, thử lại tạo một vé (`201`). |
| Mất phản hồi sau khi ghi (`fault.timeout_retry`) | Backend trả `201` cho bộ chuyển tiếp. Client hết thời gian chờ đọc. Trước khi thử lại, một kết nối DB khác đã thấy vé và `Idempotency-Key`. Gửi lại cùng nội dung nhận cùng mã vé, đổi số ghế nhận `409`. Chỉ trừ ghế một lần. |
| Hủy lặp trong hạn mức (`concurrency.cancel`) | Hai lần hủy đồng thời và lần thử lại cùng trả `200` cho một vé `CANCELLED`. Số ghế chỉ tăng một lần. |
| Hủy vượt hạn mức (`concurrency.cancel_admission`) | Khi hai yêu cầu của cùng tài khoản đang chờ khóa, 8 yêu cầu tiếp theo nhận `503` kèm `Retry-After: 1`. Sau khi nhả khóa, hai yêu cầu hoàn tất và hủy lại trả `200`. |
| Tranh ghế cuối hoặc đặt vé đồng thời với đổi xe và hủy chuyến | Đối soát không phát hiện chênh lệch ghế hoặc doanh thu. Nếu ghi booking lỗi sau khi trừ ghế, giao dịch hoàn lại ghế. |
| Hai chuyến dùng cùng xe | GiST ở `V3` chặn lịch chồng lấn và cho phép hai chuyến nối tiếp. Tuyến và giờ bị khóa khi đã có vé. |
| Chuyến khởi hành | Chuyến đi qua `SCHEDULED → IN_PROGRESS → COMPLETED`. Hệ thống chặn đặt vé khi chuyến đã khởi hành. |
| Giữ chỗ rồi xác nhận hoặc hết hạn | `HELD` chuyển sang `CONFIRMED` khi xác nhận. Quá hạn, vé sang `EXPIRED` và ghế được trả lại (`V3`). |
| Job hết hạn chạy trên nhiều instance trong lúc `USER` xác nhận | Mỗi booking kết thúc ở đúng một trạng thái. Vé hết hạn chỉ hoàn ghế một lần. |
| Hủy chuyến đã có vé xác nhận | Vé sang `REFUND_PENDING`, `USER` nhận email và `ADMIN` đánh dấu `REFUNDED` sau khi hoàn tiền (`V3`). |
| Hai vé cùng chuyến có chính sách hủy khác nhau | Khi còn 45 phút trước giờ đi, `USER` hủy được vé có mốc 30 phút và bị từ chối với vé có mốc 60 phút. [Kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java). |

### Email, xác thực và giới hạn tần suất

| Tình huống | Kết quả quan sát |
|---|---|
| Gửi lại OTP đồng thời (`concurrency.otp`) | Mỗi tài khoản nhận hai phản hồi `202` giống nhau, có một tác vụ gửi thành công và một thư trong Mailpit. Mã dùng lần đầu trả `204`, dùng lại trả `400`. Với tài khoản khác, sau 5 lần nhập sai, mã đúng cũng bị từ chối. |
| SMTP gián đoạn | API đăng ký nhận yêu cầu. Worker gửi lại khi Mailpit hoạt động. [Kết quả hàng đợi](#xử-lý-bất-đồng-bộ-và-phục-hồi). |
| Hai backend dùng chung Redis | Với hạn mức thử nghiệm 2 lần đăng nhập, yêu cầu thứ ba nhận `429`. Thay `X-Forwarded-For` từ client vẫn bị giới hạn. |
| Redis gián đoạn | API xác thực trả `503` kèm `Retry-After`. API công khai vẫn trả `200`. |
| Yêu cầu đặt lại mật khẩu | [Kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) xác nhận cùng phản hồi `202` cho email không đủ điều kiện và yêu cầu trong thời gian chờ gửi lại. |

### Giới hạn thân yêu cầu HTTP

| Đường truy cập | Bằng chứng |
|---|---|
| Nginx của dự án | Thử `POST` với [cấu hình local](../deploy/nginx/nginx-app.conf) và upstream giả lập. Nginx chuyển tiếp đúng 1 MiB (1.048.576 byte), upstream trả `204`. Thêm 1 byte, Nginx trả `413`. |
| API trực tiếp và Render | Chưa xác minh được ngưỡng tương đương cho JSON trên các đường này. Xem [REQ-06 trong chương 09](09-security-architecture.md#97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions). |

### Truy vết yêu cầu đến dữ liệu

<details><summary>Đối chiếu 26 yêu cầu chức năng và 20 quy tắc nghiệp vụ</summary>

[Ma trận FR và BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) phân công 26 FR và 20 BR cho 27 Logical Components. [Bảng tra mã nguồn](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) dẫn đến các lớp triển khai. Kiểm tra phụ thuộc xác nhận ranh giới của 9 module. Mức đạt từng ASR còn phụ thuộc vào [kết quả kiểm chứng](#86-ma-trận-kiểm-chứng-asr).

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| `FR-01–FR-04`, `BR-01–BR-03` | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh bằng mã và mật khẩu rồi đăng nhập. |
| `FR-05–FR-06`, `FR-08–FR-09`, `BR-04`, `BR-19` | `password_resets` lưu mã băm đặt lại mật khẩu, cấp cho cả tài khoản chưa xác minh. Đặt lại thành công thì xác minh email. `token_version` và `refresh_tokens` ràng buộc [phiên](adr/ADR-011-secure-browser-sessions.md) với tài khoản. Phiên `ADMIN` có hạn 12 giờ và 30 phút không hoạt động. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest`. |
| `FR-07`, `BR-04` | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| `FR-10`, `BR-04`, `BR-15` | `ADMIN` cần mã thiết lập cho lần đầu, phải xác nhận TOTP và đăng nhập lại. Ứng dụng khóa TOTP sau 5 lần sai. V1 thu hồi phiên khi đổi yếu tố và chặn tài khoản ứng dụng cấp quyền ADMIN. V5 ghi nhật ký khi đổi vai trò bằng SQL. | `AdminEnrollmentIntegrationTest`, `FlywaySchemaIntegrationTest`, `MigrationPreflightIntegrationTest`. |
| `FR-11–FR-13` | LC-09 tra địa điểm trong `catalogue`. LC-10 của `discovery` lấy ID tuyến từ `catalogue` và chuyến còn ghế từ `reservation`. | Tra cứu địa điểm, thử tìm chuyến có và không lọc (Q1, Q2), mở chi tiết. |
| `FR-14–FR-16`, `BR-09–BR-11`, `BR-16`, `BR-18` | `booking_idempotency`, `trips.available_seats` và `bookings` thay đổi trong cùng giao dịch. Hết hạn giữ chỗ phải hoàn ghế. | Gửi lại cùng khóa, tranh ghế cuối, kiểm tra rollback và quá hạn (Q4, Q6). |
| `FR-17–FR-18`, `BR-05`, `BR-12` | `USER` chỉ thao tác với vé của mình. LC-21 kiểm tra quyền và mốc báo trước trên vé. LC-17 trả ghế đúng một lần. | `TripBookingIntegrationTest`, lịch sử vé (Q3) và số ghế đã lấy (Q4). |
| `FR-19–FR-22`, `BR-06–BR-08`, `BR-14` | Khóa duy nhất bảo vệ tên, email, tuyến và biển số. [CatalogueUsageGuard](adr/ADR-003-enforce-catalogue-usage-rules.md) kiểm tra danh mục đang dùng. | Kiểm thử quản lý nhà xe, địa điểm, tuyến và phương tiện. |
| `FR-23`, `BR-13`, `BR-15`, `BR-17`, `BR-20` | GiST ngăn trùng lịch xe. Giờ đi và đến theo `Asia/Ho_Chi_Minh`. Hủy chuyến đưa vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và ghi job email cùng audit. | `AdminManagementIntegrationTest`, vòng đời chuyến (Q5), email (Q7) và danh sách chuyến (A5–A7). |
| `FR-24`, `BR-05`, `BR-13`, `BR-15` | `ADMIN` tra cứu booking theo bộ lọc và ghi nhận `REFUNDED` sau khi hoàn tiền bên ngoài. | [Luồng trình duyệt trên DB tạm](../frontend/local.e2e.cjs) và lọc booking (A1–A4). |
| `FR-25`, `BR-15` | [Nhật ký](adr/ADR-006-isolate-audit-schema.md) ghi cùng giao dịch nghiệp vụ hoặc ghi riêng một số lần từ chối. | [Giao dịch và quyền](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [bộ lọc nhật ký](07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) (Q8) và [kiểm thử quyền, khoảng thời gian](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java). |
| `FR-26` | Dashboard tổng hợp số lượng bản ghi danh mục, chuyến và booking theo trạng thái, kể cả trạng thái có số đếm bằng 0. | [Đối chiếu số đếm với DB và kiểm tra quyền](../src/test/java/com/example/busbooking/api/AdminConsoleIntegrationTest.java) và [kiểm tra trên trình duyệt](../frontend/admin.browser.test.cjs). |

</details>

## 8.3. Kiến trúc và kiểm toán

### Kiểm tra ranh giới 9 module

| Phép kiểm tra | Kết quả |
|---|---|
| [Spring Modulith](../src/test/java/com/example/busbooking/architecture/ModularityTests.java) và [ArchUnit](../src/test/java/com/example/busbooking/architecture/ArchitectureRulesTest.java) | Nhận diện đủ 9 module và kiểm tra các phụ thuộc được phép. Các thành phần chuyến và đặt vé cùng thuộc `reservation`. |
| [Kiểm tra JAR](../load-tests/scripts/bbtest/architecture.py) | Duyệt 375 lớp của JAR `1586bcf4`. Đủ 9 module. Không phát hiện tham chiếu gói trái quy định trong constant pool. |
| [Dashboard](../src/test/java/com/example/busbooking/reporting/ReportingModuleTest.java) | `reporting` tổng hợp dữ liệu danh mục và phân biệt số chuyến với số vé có cùng tên trạng thái. |

### Xử lý bất đồng bộ và phục hồi

Đo trên PostgreSQL 16 và Mailpit ngày 14/12/2026. Độ trễ qua HTTP tính từ lúc gửi yêu cầu đăng ký. Độ trễ hàng đợi tính từ `created_at`. Cả hai kết thúc khi SMTP chấp nhận thư, chưa tính thời gian đến hộp thư người nhận.

| Tình huống | Kết quả |
|---|---|
| [Đăng ký qua HTTP](../src/test/java/com/example/busbooking/api/AuthLiveHttpSmokeIT.java) | 20 yêu cầu tuần tự, bật outbox và nâng giới hạn đăng ký lên 30 trong môi trường kiểm thử. Mailpit nhận đúng một OTP mỗi địa chỉ. P95 theo thứ hạng gần nhất đạt 1,117 giây. |
| [Mất phản hồi SMTP](../src/test/java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) | Ngắt phản hồi `250` sau khi Mailpit đã nhận thư hủy chuyến. Sau ba lần gọi worker, hộp thư có một bản. Tác vụ chờ đối soát. Phản hồi từ chối `451` vẫn cho phép thử lại. |
| Dừng đột ngột JVM | Dừng sau khi nhận việc và trước lời chào SMTP. Chạy lại JAR trên cùng DB, không chỉnh lease. Mailpit nhận một OTP, ghi nhận hoàn tất sau 61,33 giây tính từ khi dừng. 10.000 lượt giữ chỗ quá hạn tạo lúc ứng dụng dừng được thu hồi sau 14,01 giây tính từ khi khởi động lại. |
| [SMTP từ chối lô đầu](../src/test/java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) | Thử lại 10 thư lỗi và nhận đủ 20 OTP, 40 thư hủy chuyến, mỗi địa chỉ một thư. P95 hàng đợi là 7,66 giây cho OTP và 11,36 giây cho thư hủy chuyến. |
| [Mất xác nhận sau khi gửi](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | Giả lập lỗi ghi kết quả tạm thời, chỉ ghi lại DB. Khi worker dừng hai lần ngay sau khi gửi thư hủy chuyến, bộ gửi giả nhận hai lần cùng định danh. Lượt nhận thứ ba chuyển sang đối soát. |
| [Worker ngừng chạy](../src/test/java/com/example/busbooking/platform/internal/config/WorkerWatchdogTest.java) | Đồng hồ giả lập đạt 180 giây, log báo ngừng một lần rồi báo phục hồi. Với chuỗi mẫu cách nhau 5 giây, `promtool` xác nhận cảnh báo kích hoạt ở giây 195 và hết sau phục hồi. |
| [Thu hồi ghế](../src/main/java/com/example/busbooking/reservation/internal/persistence/SpringDataBookingRepository.java) | Chạy trực tiếp truy vấn trên 10.000 lượt giữ quá hạn của 250 chuyến. Trả đủ 10.000 ghế trong 361 ms, chạy lại trả 0 ghế. Giao dịch kiểm thử được rollback. |
| Một chuyến bị khóa trong 4 giây | Trên DB kiểm thử riêng, `SKIP LOCKED` bỏ qua chuyến bận, trả 9.960 ghế trên 249 chuyến. Chạy lại sau khi nhả khóa trả nốt 40 ghế. Chưa đo độ trễ API đặt vé đồng thời. |
| Gửi bù thư hủy chuyến | [NotificationQueueIntegrationTest](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) mô phỏng gián đoạn 7 ngày. Thư lỗi giữ payload mã hóa và chỉ được xếp lại một lần cho mỗi lần thất bại. |

### Nâng cấp cơ sở dữ liệu và quyền quản trị

| Bài kiểm thử | Điều kiện được kiểm tra |
|---|---|
| [`MigrationPreflightIntegrationTest`](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Sai mật khẩu runtime, thiếu quyền migration, dùng chung tài khoản ở production, cấp thừa quyền sửa audit và cấp `UPDATE (role_id)` trên `users` đều bị từ chối. Với role ứng dụng tách biệt, thêm ADMIN và đổi `role_id` bị từ chối, mọi cột ứng dụng cần ghi vẫn cập nhật được, thay đổi vai trò bằng role chủ sở hữu sinh `admin.role_changed`. |
| [`FlywaySchemaIntegrationTest`](../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. Kiểm tra giá trị mặc định, chỉ mục, rollback phiên bản danh mục và khôi phục thư hủy chuyến. |
| [`AdminEnrollmentIntegrationTest`](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. V1 yêu cầu mã thiết lập do người vận hành cấp cho lần đầu bật 2FA. |

**Đối chiếu schema trên PostgreSQL 16.** Hai DB trống được tạo độc lập từ 14 migration tại `1b0082c` và [5 migration theo module](04-database-design.md#46-migration-theo-module). Dùng cùng tài khoản chủ sở hữu và cùng role ứng dụng tách biệt. Hai bản `pg_dump --schema-only` khớp sau khi loại `public.flyway_schema_history`, chuẩn hóa xuống dòng và bỏ mã ngẫu nhiên của `\restrict` và `\unrestrict`. Phép so sánh bao gồm quyền, hàm và trigger. Lịch sử Flyway cũ vẫn không tương thích với bộ mới.

**Triển khai trên Render với Neon**

- Khi khởi động lại với DB V1–V5, bản `0b269b8` dùng V1–V14 dừng vì `Migration checksum mismatch`. API gián đoạn trong lúc chờ bản mới.
- Bản `9746723` xác thực đủ 5 migration. API và web lên `Live`. Kiểm tra `/readyz` và tìm chuyến trực tiếp qua API cũng như qua web trả `200`.
- Đợt này tạo lại DB demo, giữ tài khoản `ADMIN` và nạp lại dữ liệu mẫu. Chưa diễn tập [quay lui ứng dụng, worker và DB](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) hoặc nâng cấp giữ toàn bộ dữ liệu.

### Tính toàn vẹn của nhật ký kiểm toán

| Tình huống | Kết quả |
|---|---|
| Ghi nhật ký | PostgreSQL nhận `auth.login`, `auth.logout`, `trip.cancelled` và `booking.refunded`. |
| [Quyền trên bảng](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

### Đối chiếu Java với schema

[Quyền sở hữu bảng](04-database-design.md#41-tổng-quan) và [bảng ánh xạ thành phần logic](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) xác định module xử lý từng lỗi. Bảng sau liên kết các rủi ro với mã nguồn và [kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/).

| Mã | Tình huống | Cách xử lý và bằng chứng |
|---|---|---|
| M1 | Hai giao dịch cùng lưu lịch chồng lấn có thể vượt qua bước kiểm tra trước khi lưu. | `TripRepositoryAdapter` nhận diện `trips_vehicle_schedule_no_overlap` và ném `TripConflictException`. `AdminManagementIntegrationTest.databaseOverlapGuardIsReportedAsATripConflict` gọi trực tiếp repository để kiểm tra ràng buộc GiST. |
| M2 | Lỗi CHECK hoặc FK từng bị báo nhầm là trùng dữ liệu. | Chỉ chuyển lỗi của đúng khóa duy nhất thành lỗi trùng. `OperatorManagementIntegrationTest` và `LocationManagementIntegrationTest` kiểm tra các vi phạm CHECK. |
| M3 | Hủy một vé `HELD` có thể để lại thời hạn giữ chỗ. | `SpringDataBookingRepository.updateStatus` xóa `hold_expires_at` khi hủy. `TripBookingIntegrationTest.cancellingAHoldClearsItsExpiry` đọc lại cả hai cột từ DB. |
| M4 | Giờ tạo nhà xe và phương tiện phụ thuộc múi giờ JVM. | PostgreSQL đặt `created_at` bằng giá trị mặc định trong phiên `Asia/Ho_Chi_Minh`. Hibernate đọc lại bằng `@Generated`. Hai bài kiểm thử tạo nhà xe và xe so sánh với `LOCALTIMESTAMP`. |
| M5 | Độ dài mặc định của JPA khác DDL. | `BookingEntity` khai báo độ dài mã vé 30, họ tên 100, điện thoại 20 và trạng thái 30. `TripEntity.status` dài 30. |
| M6 | Tổng tiền phải bằng đơn giá nhân số lượng. | `unit_price` dùng `NUMERIC(12,2)`, `total_amount` dùng `NUMERIC(22,2)`. Java dùng `BigDecimal`. V3 kiểm tra đẳng thức bằng `ck_bookings_amount`. |
| M7 | Thông báo hủy chuyến. | Workflows chuyển `NotificationRequest` cho Notification. Worker chỉ đọc `notification_jobs`. |

<details><summary>Phân loại lỗi PostgreSQL</summary>

[ConstraintViolations](../src/main/java/com/example/busbooking/platform/api/ConstraintViolations.java) đọc trường `constraint` trong lỗi PostgreSQL qua chuỗi nguyên nhân. Cách này xử lý cả SQLSTATE `23P01` khi Hibernate không trích được tên ràng buộc. Nếu không có tên phù hợp, adapter ném lại lỗi gốc.

| Adapter | Tên ràng buộc hoặc chỉ mục được nhận diện |
|---|---|
| `BusOperatorRepositoryAdapter` | `uk_bus_operators_normalized_name`, `uk_bus_operators_normalized_email` |
| `LocationRepositoryAdapter` | `uk_locations_normalized_identity` |
| `RouteRepositoryAdapter` | `uk_routes_origin_destination` |
| `VehicleRepositoryAdapter` | `uk_vehicles_license_plate` |
| `TripRepositoryAdapter` | `trips_vehicle_schedule_no_overlap` |

</details>

## 8.4. Đánh giá hiệu năng

| Phạm vi | Điều kiện đo |
|---|---|
| Phiên bản | Phase 1 [`upstream-loadtest · 176facf`](https://github.com/Akapi895/BusBooking/commit/176facfa856cc4cc8ba0d9fa59dc02f69f7c69b4) và Phase 2 [`dev · 1d9940a`](https://github.com/Akapi895/BusBooking/commit/1d9940afb102db2625ee3f60356cc0056e9eb09e). Giữ nguyên cặp JAR suốt đợt đo. |
| Môi trường | Kaggle CPU, 19–20/12/2026 (UTC). Java 21, PostgreSQL 16, một JVM ứng dụng mỗi lượt. Bộ phát, JVM và DB cùng máy. |
| S1–S4 | Kiểm thử hiệu năng so sánh (Comparative Performance Testing) giữa Phase 1 và Phase 2, dùng phương pháp so sánh theo cặp (Paired Comparison). |
| Riêng Phase 2 | `fixed` đo S1 và S2 đến bước giữ ghế. Đối chứng ADR, S5–S7 và S8 chạy riêng. Số phiên và phạm vi đo S8 thay đổi theo từng JAR. |
| Truy xuất | [Kế hoạch](../load-tests/ACCEPTANCE.md) · [SHA-256, trạng thái 10 phiên và số liệu bổ sung](../load-tests/results/kaggle-1d9940a/summary.json) · [Baseline Locust Phase 1](../load-tests/phase1-baseline/README.md) dùng mô hình tải khác và được báo cáo riêng. |

### Đối chiếu hiệu năng Phase 1 và Phase 2

**15/18 cặp hợp lệ.** [Bộ kiểm tải](../load-tests/phase-comparison/README.md) chạy hai phiên bản lần lượt trong cùng phiên, với cùng lịch tải dự kiến và DB riêng. Vòng 1 và 3 chạy Phase 1 trước, vòng 2 chạy Phase 2 trước.

Độ trễ là trung vị P95 của các vòng, chỉ tính thao tác thành công trong cửa sổ đo. Mức giảm là trung vị của `(P95 Phase 1 − P95 Phase 2) / P95 Phase 1` theo từng cặp. Đặt vé kết thúc ở `CONFIRMED`, gồm cả giữ ghế và xác nhận trên Phase 2.

| Kịch bản | Thao tác | Cặp hợp lệ | P95 Phase 1 (ms) | P95 Phase 2 (ms) | Thay đổi theo cặp |
|---|---|---:|---:|---:|---:|
| S1 Normal | Tìm theo điểm đi và đến | 3/3 | 13,30 | 5,06 | Giảm 61,8% |
| S1 Normal | Xem chi tiết chuyến | 3/3 | 4,18 | 4,73 | Tăng 11,3% |
| S1 Normal | Đặt vé | 3/3 | 24,04 | 28,23 | Tăng 17,4% |
| S1 High | Tìm theo điểm đi và đến | 3/3 | 14,74 | 3,34 | Giảm 77,4% |
| S1 High | Đặt vé | 3/3 | 20,80 | 19,19 | Giảm 6,9% |
| S1 Peak | Đặt vé | 0/3 | Dừng sớm | 21,25 | Thiếu đối chứng |
| S2 Hotspot | Đặt vé chuyến thường khi có tranh ghế | 3/3 | 2.575,55 | 392,81 | Giảm 83,8% |
| S2 Hotspot | Đặt vé chuyến nóng | 3/3 | 2.232,93 | 932,46 | Giảm 58,2% |
| S3 Mixed | Tìm theo điểm đi và đến | 3/3 | 14,37 | 3,13 | Giảm 77,9% |
| S3 Mixed | Đặt vé | 3/3 | 18,32 | 17,78 | Giảm 2,9% |
| S4 High | Toàn hành trình USER | 3/3 | 620,82 | 303,92 | Giảm 51,1% |

- **S1 Peak** · Mỗi vòng 120 giây dự kiến 60.000 lượt đọc và 1.200 lượt đặt vé. Phase 1 hoàn tất 10.970, 6.192 và 6.711 thao tác trước khi bộ phát chạm giới hạn yêu cầu chờ. Phase 2 hoàn tất 61.200/61.200 ở cả ba vòng. P95 21,25 ms chỉ mô tả Phase 2.
- **S2 Hotspot** · Mỗi phiên bản ở mỗi vòng bán đủ 40 ghế, trả 120 kết quả hết ghế và phục vụ 20/20 yêu cầu chuyến thường. [42/42 lượt đối soát DB](../load-tests/results/kaggle-1d9940a/reconciliation.csv) gồm 36 lượt đo của hai phiên bản và 6 lượt đối chứng chuyến thường, kể cả các lượt Peak bị loại.
- **S3 Mixed** · Cả hai phiên bản đều không ghi nhận tồn ghế cũ hoặc lỗi truy vấn tại các thời điểm đọc lại sau xác nhận.
- **S4 High** · Mỗi phiên bản hoàn tất 30/30 hành trình. Mỗi vòng chỉ có 10 mẫu nên P95 là giá trị lớn nhất của vòng.

- [Đối soát từng cặp](../load-tests/results/kaggle-1d9940a/pairs.csv)
- [P95 theo thao tác](../load-tests/results/kaggle-1d9940a/comparison.csv)
- [Số liệu từng cửa sổ](../load-tests/results/kaggle-1d9940a/requests.csv)

### Tải cố định trên Phase 2

[`fixed` đạt 12/12 lượt](../load-tests/results/kaggle-1d9940a/fixed.csv), gồm 9 lượt S1 và 3 cặp S2. S1 tách 30 giây khởi động khỏi 120 giây ổn định. Bảng ghi trung vị P95 của ba vòng ổn định tại mỗi mức tải. Thời gian giữ ghế kết thúc ở `HELD`.

| S1 | Lượt đọc/s | Lượt giữ ghế/s | P95 tìm theo điểm đi và đến (ms) | P95 giữ ghế (ms) |
|---|---:|---:|---:|---:|
| Normal | 50 | 1 | 5,95 | 14,17 |
| High | 200 | 10 | 5,15 | 13,54 |
| Peak | 500 | 10 | 7,55 | 20,93 |

### Giữ ghế trên chuyến thường (ASR-02)

Mỗi vòng S2 dùng một JVM mới. Sau 30 giây tải Normal, bộ kiểm thử đo 20 yêu cầu chuyến thường khi chạy riêng và khi chạy cùng 160 yêu cầu tranh 40 ghế trên một chuyến nóng.

#### Kết quả ở trạng thái ổn định

| Vòng | P95 chạy riêng (ms) | P95 khi có tranh ghế (ms) | SLO ≤ 500 ms ở cả hai nhóm |
|---|---:|---:|---|
| 1 | 12,91 | 270,82 | Đạt |
| 2 | 13,48 | 151,56 | Đạt |
| 3 | 13,24 | 217,97 | Đạt |

**[ASR-02](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) đạt 3/3 cặp.** Mỗi nhóm thường giữ đủ 20/20 ghế, không có lỗi. Chuyến nóng hết đúng 40 ghế. Tranh ghế vẫn làm tăng độ trễ chuyến thường ở cả ba vòng. P95 đặt vé 392,81 ms khi so sánh hai phiên bản bao gồm xác nhận nên được báo cáo riêng.

### Kiểm chứng quyết định kiến trúc

[Đối chứng ADR](../load-tests/results/kaggle-1d9940a/adr.csv) có 6/6 cặp hợp lệ trên cùng JAR Phase 2, mỗi thí nghiệm gồm ba cặp trên nền High. ADR-004 và ADR-012 dùng thêm bằng chứng S2.

| ADR | Phép đo và kết quả | Giới hạn |
|---|---|---|
| ADR-002, ADR-008 | Tăng TTL danh mục từ 0 lên 30 giây. P95 tìm theo điểm đi và đến giảm từ 6,96 xuống 3,89 ms. Trung vị số lệnh SQL giảm từ 90.173 xuống 32.693. | SQL tính toàn DB. Hai cấu hình giữ nguyên cách ghép dữ liệu qua hợp đồng module, nên chưa tách được tác động của ADR-002. |
| ADR-009 | Thêm 2 đăng nhập/s. 720/720 lượt thành công, P95 từng vòng là 124,34, 123,49 và 129,25 ms. | Giới hạn IP thử nghiệm 150 lượt/phút. Cả hai cấu hình dùng xác thực hai giai đoạn. |
| ADR-004, ADR-012 | S2 bán đúng sức chứa và giữ ghế chuyến thường trong SLO ở cả ba vòng `fixed`. | Chưa tách được đóng góp riêng của kiểm soát tiếp nhận và tác vụ thu hồi ghế. |

### S5–S7 · Tải dài, ngưỡng tải và phục hồi

**S6 chưa xác nhận được ngưỡng tải với độ chính xác 5%.** [Ba phiên tìm ngưỡng](../load-tests/results/kaggle-1d9940a/stages.csv) dùng các điều kiện khác nhau. VU là số người dùng ảo đồng thời.

| Phiên S6 | Kết quả | Cách diễn giải |
|---|---|---|
| Mặc định (`acceptance`) | Thăm dò được khoảng 216–224 VU rồi hết thời gian. Khi xác nhận 216 VU, một worker Locust quá tải CPU. | Thiếu dữ liệu xác nhận. S5 và S7 chưa chạy trong phiên này. |
| Hai worker (`two`) | 248 và 256 VU đều đạt 3/3 lượt xác nhận, mỗi lượt 300 giây. | Chưa tìm được cận trên tái hiện được vi phạm SLO. |
| Tham chiếu (`reference`) | Hai worker, độ rộng tương đối cho phép 87,5%. 160 VU đạt 3/3 lượt, 300 VU vượt SLO 3/3 lượt. | Chỉ dùng mốc 160 VU để chạy bổ sung S5 và S7. |

| Bài đo tham chiếu | VU | Thời gian | Yêu cầu | P95 đọc / ghi (ms) | Lỗi ngoài dự kiến |
|---|---:|---:|---:|---:|---:|
| S5 Soak | 104 | 60 phút | 1.093.119 | 15 / 19 | 0 |
| S7 Trước đỉnh | 32 | 60 giây | 5.601 | 8 / 13 | 0 |
| S7 Đỉnh tải | 320 | 60 giây | 37.838 | 439 / 170 | 3 |
| S7 Sau đỉnh | 32 | 120 giây | 13.136 | 63 / 48 | 0 |

- **S5** · Duy trì 303,64 phản hồi thành công/s trong một giờ ở 65% mốc tham chiếu. Đối soát khớp 192.594/192.594 giao dịch.
- **S7** · Toàn cửa sổ Spike có trạng thái `SLO_BREACH`. Riêng tiêu chí phục hồi đạt với năm lần kiểm tra liên tiếp thành công trong 4,17 giây kể từ khi bắt đầu kiểm tra. Đối soát khớp 12.734 giao dịch. Chưa đo thời gian xử lý hết hàng đợi.

### S8 · Khả năng mở rộng

#### User Scalability ở 200 VU

**3/3 lượt đạt SLO** sau bản sửa timeout qua JPA. [Phiên Kaggle](https://www.kaggle.com/code/thanhhaiuet/busbooking-s8-user-200-1586bcf4) chạy commit `a2b7f1b`, JAR `1586bcf4`. Mỗi lượt khôi phục cùng dữ liệu, khởi động một JVM mới, làm nóng 180 giây, ổn định 30 giây rồi đo 120 giây.

| [Lượt đo](../load-tests/results/kaggle-s8-1586bcf4-user-200.csv) | HTTP 500 / 503 trước đo | P95 đọc (ms) | P95 ghi (ms) | Request thành công/s | Lỗi khi đo |
|---|---:|---:|---:|---:|---:|
| 1 | 0 / 4 | 28 | 35 | 576,57 | 0 |
| 2 | 0 / 0 | 31 | 40 | 574,68 | 0 |
| 3 | 0 / 0 | 23 | 31 | 580,08 | 0 |
| **Trung vị** | — | **28** | **35** | **576,57** | — |

- **Khởi động** · Cả 4 phản hồi 503 xuất hiện khi tăng tải ở lượt 1. HikariCP ghi nhận 4 lần hết hạn chờ kết nối, gồm 1 khi xác thực và 3 khi xử lý nghiệp vụ. Không ghi nhận HTTP 500, timeout hàng đợi đọc hoặc timeout khi chờ kết quả dùng chung.
- **SLO** · Không có lỗi trong 207.767 request đo ổn định. Cả ba lượt đạt ngưỡng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và tỷ lệ lỗi ≤ 0,1% trên từng thao tác.
- **Đối soát** · Cả phiên khớp 87.931 booking, bao gồm giai đoạn trước đo. Không phát hiện sai lệch số ghế, số tiền, chủ sở hữu hay khóa idempotency.
- **Phạm vi** · Báo cáo tổng ghi `FAIL_OR_INCOMPLETE` (mã thoát 2) vì vẫn kiểm tra nhóm Data ở 100.000 vé và 10 lượt giữ ghế/s. Lần này chỉ chạy User ở 200 VU. Kết quả 3/3 thuộc riêng mức tải này, chưa xác nhận toàn bộ S8 cho JAR mới.

#### Các phiên S8 trước đó

**Chọn cách truy vấn và warm-up của `9e29318b`.** JAR này đạt 48/48 lượt theo cả hai cách chấm, đối soát khớp và không có lỗi trong cửa sổ đo. Trước cửa sổ đo có 2 phản hồi 500 và 1 phản hồi 503.

- **Bản kết hợp** · Lấy thông tin chuyến theo lô bằng Spring Data JPA. Bỏ hai truy vấn làm nóng bổ sung cho lịch sử và thông tin chuyến theo lô. Giữ Request Coalescing, giới hạn 6 suất đọc, pool 10 kết nối và thời gian chờ lấy kết nối 500 ms.
- **Xử lý lỗi và giám sát** · Trả HTTP 503 kèm `Retry-After: 1` khi hết thời gian chờ lấy kết nối ở bước xác thực hoặc trong MVC. Theo dõi [bộ đếm timeout từng bước](07-deployment-and-operations.md).
- **Bản thử nghiệm `d9549ecd`** · Đạt 48/48 theo SLO ổn định khi chấm lại và 47/48 theo cách chấm gốc. Ghi nhận 71 lỗi 503 trước cửa sổ đo và 4 lỗi 503 trong lúc đo.

#### Kiểm chứng bản kết hợp `a59ca155`

[24/24 lượt](../load-tests/results/kaggle-s8-a59ca155-evaluation.csv) đạt theo cả hai cách chấm và đối soát đúng. Hai JAR trong bảng đều không có lỗi trong cửa sổ đo. Bảng dùng [trung vị từng mức tải](../load-tests/results/kaggle-s8-a59ca155-comparison.csv) từ các phiên Kaggle độc lập, mỗi phiên ba vòng. Chênh lệch giữa các phiên chưa đủ để quy nguyên nhân cho thay đổi mã nguồn.

| Chỉ số | `9e29318b` · 2 phiên | `a59ca155` · 1 phiên |
|---|---:|---:|
| Thông lượng thành công ở 200 VU | 579,23 request/s | 566,21 request/s |
| P95 đọc / ghi ở 200 VU | 23 / 29,5 ms | 42 / 52 ms |
| P95 giữ ghế ở 20 lượt/s | 16,33 ms | 20,05 ms |
| P95 lịch sử với 5 triệu vé | 11,18 ms | 13,30 ms |

- **[Khởi động ở 200 VU](../load-tests/results/kaggle-s8-a59ca155-diagnostics.csv)** · Lượt 3 có một lỗi 500 khi lấy kết nối để đọc lịch sử đặt vé. Lượt 14 có 17 lỗi 503 do hết thời gian chờ ở hàng đợi đọc chuyến. Không ghi nhận timeout khi chờ kết quả truy vấn dùng chung.
- **Sau lần đo** · [Kiểm thử hồi quy](../src/test/java/com/example/busbooking/api/PoolTimeoutContractTest.java) xác nhận timeout lấy kết nối qua JPA trả 503 và tăng bộ đếm nghiệp vụ. Xem [kết quả sau bản sửa](#user-scalability-ở-200-vu).

#### Đánh giá lại theo ASR-03

[Công cụ chấm lại S8](../load-tests/scripts/evaluate_s8.py) đọc bốn ZIP gốc của hai bản. Giữ nguyên tải, cửa sổ đo và các ngưỡng đã công bố. Kết quả dưới đây dùng lại dữ liệu Kaggle, không có lượt chạy mới.

| Chỉ số | [`9e29318b`](../load-tests/results/kaggle-s8-9e29318b-evaluation.csv) | [`d9549ecd`](../load-tests/results/kaggle-s8-d9549ecd-evaluation.csv) |
|---|---:|---:|
| Lượt hợp lệ và đối soát đúng | 48/48 | 48/48 |
| Lượt đạt theo cách chấm gốc | 48/48 | 47/48 |
| Lượt đạt P95 và tỷ lệ lỗi theo thao tác | 48/48 | 48/48 |
| Tỷ lệ lỗi cao nhất của một thao tác khi ổn định | 0% | 0,0417% |
| P99 cao nhất của một thao tác khi ổn định | 152 ms | 955,28 ms |

**Lượt 11 của phiên A** là lượt duy nhất đổi kết luận. Bộ phát gửi đủ 24.000 lượt đọc. Bốn lỗi thuộc tìm theo ngày, điểm đi, điểm đến và xem chi tiết, mỗi thao tác có một lỗi. Tỷ lệ cao nhất là 1/2.400 (0,0417%), dưới 0,1%. P95 đọc cao nhất 47,55 ms và P95 giữ ghế 29,23 ms. Thông lượng đọc thành công 199,967 lượt/s vẫn thiếu so với mục tiêu nghiêm ngặt 200 lượt/s của cách chấm gốc.

#### Xu hướng theo tải trên `9e29318b`

| Trục | Mức tải | Trung vị qua 6 lượt ở mỗi mức |
|---|---|---|
| User | 50 → 100 → 200 VU | 146,57 → 294,05 → 579,23 request thành công/s. Ở 200 VU, P95 đọc 23 ms và ghi 29,5 ms. |
| Transaction | 5 → 10 → 20 lượt giữ ghế/s | P95 giữ ghế 17,17 → 15,44 → 16,33 ms. |
| Data | 100.000 → 1 triệu → 5 triệu vé | P95 lịch sử 10,26 → 10,59 → 11,18 ms. |

#### Xu hướng theo tải trên bản thử nghiệm `d9549ecd`

| Trục | Mức tải | Trung vị qua 6 lượt ở mỗi mức | Nhận xét |
|---|---|---|---|
| User | 50 → 100 → 200 VU | 146,27 → 292,97 → 569,26 request thành công/s | Khi số VU tăng 4 lần, thông lượng tăng 3,89 lần. P95 đọc tăng từ 9 lên 39,5 ms, ghi từ 14 lên 51 ms. |
| Transaction | 5 → 10 → 20 lượt giữ ghế/s | P95 giữ ghế 20,56 → 20,11 → 18,24 ms | Cả 6 lượt ở mức cao nhất đạt SLO. Một lượt có P99 tìm theo điểm đi 955,28 ms. |
| Data | 100.000 → 1 triệu → 5 triệu vé | P95 lịch sử 8,81 → 8,89 → 9,58 ms | Độ trễ lịch sử tăng nhẹ ở tải cố định. Chỉ kết luận trong phạm vi đã thử. |

P99 và lỗi khởi động là chỉ số chẩn đoán. Kết quả trên chưa chứng minh bản mới nhanh hơn hoặc S6 đã xác định được ngưỡng tải.

#### Kết quả gốc và chẩn đoán

Mỗi bản trong bảng dưới đây chạy hai phiên Kaggle CPU, mỗi phiên có ba vòng. Transaction và Data dùng chung mốc 10 lượt giữ ghế/s với 100.000 vé theo [kế hoạch S8](../load-tests/ACCEPTANCE.md#s8--scalability-testing). Các mã JAR là tiền tố SHA-256.

| Chỉ số | [Ban đầu](../load-tests/results/kaggle-1d9940a/scalability.csv) | [Tối ưu truy vấn và warm-up](../load-tests/results/kaggle-s8-58c295db.csv) · `58c295db` | [Điều phối truy vấn dùng chung](../load-tests/results/kaggle-s8-9e29318b.csv) · `9e29318b` | [Xử lý timeout và warm-up lịch sử](../load-tests/results/kaggle-s8-d9549ecd.csv) · `d9549ecd` |
|---|---:|---:|---:|---:|
| Lượt đạt theo cách chấm gốc trong phiên A / B | 22/24 · 12/24 | 24/24 · 24/24 | 24/24 · 24/24 | 23/24 · 24/24 |
| User đạt ở 50 / 100 / 200 VU | 6/6 · 6/6 · 4/6 | 6/6 · 6/6 · 6/6 | 6/6 · 6/6 · 6/6 | 6/6 · 6/6 · 6/6 |
| Transaction và Data hoàn thành và đạt | 18/30 | 30/30 | 30/30 | 29/30 |
| HTTP 503 trong 30 giây đầu của tải mở | 1.598 | 0 | 0 | 46 |
| HTTP 503 khi tăng tải và làm nóng ở 200 VU | 2.033 | 50 | 1 | 18 |
| HTTP 500 khi tăng tải và làm nóng ở 200 VU | 26 | 0 | 2 | 0 |
| P95 đọc / ghi cao nhất ở 200 VU | 685 / 293 ms | 57 / 66 ms | 37 / 47 ms | 98 / 93 ms |
| Thông lượng thành công ở 200 VU | 342–574 request/s | 558–583 request/s | 570–585 request/s | 552–577 request/s |

#### Chẩn đoán bản thử nghiệm `d9549ecd`

- **Tải đóng** · Cả 18 lượt đạt trong 120 giây đo. Trước cửa sổ đo có 7 lỗi 503 ở 100 VU và 18 ở 200 VU. Micrometer ghi 19 lần hết hạn chờ kết nối (14 khi xác thực JWT, 5 trong MVC) và 6 lần hết hạn chờ kết quả tìm chuyến dùng chung.
- **Tải mở** · [Phiên A](https://www.kaggle.com/code/thanhhaiuet/busbooking-s8-first-b27776db), lượt 11 ở 200 lượt đọc/s và 20 lượt giữ ghế/s, có 36 lỗi 503 trong 30 giây đầu. Trong 120 giây đo, 23.996/24.000 lượt đọc và 2.400/2.400 lượt giữ ghế thành công. P95 đạt nhưng thông lượng đọc thiếu 4 yêu cầu. [Phiên B](https://www.kaggle.com/code/thanhhaiuet/busbooking-s8-repeat-b27776db), lượt 21 ở 10 lượt giữ ghế/s, có 10 lỗi 503 trong 30 giây đầu. Hai lượt này ghi nhận lần lượt 40 và 10 lần hết hạn chờ suất đọc, không ghi nhận timeout lấy kết nối.
- **Giới hạn** · Hai phiên ngày 20/12/2026 dùng cùng JAR, tối đa 10 kết nối, thời gian chờ lấy kết nối 500 ms và 6 suất đọc công khai. Không chạy lại lượt nào. Ở 200 VU, hệ số biến thiên thông lượng qua ba vòng là 2,00% trong phiên A và 1,28% trong phiên B. Các bộ đếm đối chiếu theo lượt. Chưa tách được tác động của truy vấn JDBC, warm-up và biến động CPU giữa các phiên.

<details>
<summary>Đọc số liệu và kết quả chẩn đoán 200 VU</summary>

- **CSV** · `early_500` và `early_503` đếm phản hồi 500 và 503 trước cửa sổ đo. `ramp_*` là phần trong lúc tăng VU. Các cột `measured_*` chỉ tính 120 giây đo. `read_p95_ms` là P95 nhóm đọc của User hoặc P95 cao nhất trong các loại truy vấn đọc của tải mở. `throughput` tính bằng request thành công/s cho User và lượt giữ ghế thành công/s cho tải mở.
- **Micrometer** · `coalescing`, `queue` và `hikari_timeout` đếm số lần hết hạn chờ kết quả chung, suất đọc và kết nối. `authentication_timeout` và `business_timeout` tách lỗi chờ kết nối của xác thực và nghiệp vụ. `shared_failure` đếm số yêu cầu nhận lỗi từ truy vấn chung. `queue_ms`, `acquire_ms`, `usage_ms` là thời gian chờ suất đọc thành công, chờ lấy và giữ kết nối trung bình trong vòng đời JVM đến khi lấy mẫu. Bản cũ thiếu các cột đo này.
- **JFR** · Lượt chẩn đoán trên JAR trước đó `58c295db` sau [phiên A](https://www.kaggle.com/code/thanhhaiuet/busbooking-s8-first-1ca8d867) bật profiler giữa tải và dừng do quá tải sau 18,35 giây đo. [Lượt chạy lại](https://www.kaggle.com/code/thanhhaiuet/busbooking-s8-jfr-f0197893) bật JFR trước khi phát tải, ghi đủ 100 giây. Giai đoạn tăng tải và làm nóng có 181 phản hồi 503 và 14 phản hồi 500. Cửa sổ đo 120 giây không có lỗi, P95 đọc 39 ms và ghi 48 ms.
- **Tranh chấp tài nguyên** · JFR ghi nhận luồng chờ ở `TripQueryService.publicRead` và HikariCP. Micrometer ghi 51 lần hết hạn chờ kết quả chung, 111 lần hết hạn chờ suất đọc và 30 lần hết hạn chờ kết nối ở lượt chẩn đoán chạy lại. Bộ đếm theo thao tác có thể khác số lỗi HTTP. Chưa xác định riêng mức ảnh hưởng của profiler và môi trường.

</details>

### Đối chiếu kiểm tra Kaggle và local

**Kaggle với bộ cũ.** Ba phiên `acceptance`, `two` và `reference` lần lượt đạt **15/18, 15/18 và 14/18** kiểm tra chức năng, đồng thời và lỗi giả lập. Cả ba trả mã thoát 2. Đây là nhóm kiểm tra độc lập với 18 cặp đo.

**Local với bộ mới.** Đạt [20/20 ca bắt buộc](../load-tests/ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập), đối soát DB sau từng ca và bao phủ 44/44 thao tác API. Kết quả này chỉ áp dụng cho nhóm kiểm tra chức năng, đồng thời và lỗi giả lập. Chưa chạy lại S1–S8 trên Kaggle.

- Môi trường cô lập, một JVM Java 21 với `-XX:TieredStopAtLevel=1` để rút ngắn thời gian khởi động, PostgreSQL 16 và Mailpit 1.32.0.
- JAR local có SHA-256 `898536ab13082e9316d35b5a9d82ed20601242681996a91afbcb41da523b4c3c`. Dùng cấu hình `acceptance` với 10.000 người dùng, 50.000 chuyến và 100 vòng tranh ghế.

| Kiểm tra | Kết quả Kaggle với bộ cũ | Kết quả local với bộ mới |
|---|---|---|
| Hủy vé | `concurrency.cancel` kỳ vọng 10 lần `200`. Lượt đầu có 2 lần `200` và 8 lần `503`. | [Hủy lặp](#đặt-vé-và-quản-lý-chuyến) trả cùng vé. Khi giữ đủ hai suất, 8 yêu cầu vượt hạn mức nhận `503`. Sau khi thử lại, số ghế khớp. |
| Gửi lại OTP | `concurrency.otp` kỳ vọng `202` và `429`, thực tế cùng trả `202`. | Hai phản hồi `202` đúng [hợp đồng](05-api-design.md#531-authentication). Mỗi tài khoản có một thư, mã dùng được một lần. |
| Thử lại sau timeout | `fault.timeout_retry` nhận `503` trước hạn đọc 400 ms của client. | [Chờ khóa DB](#đặt-vé-và-quản-lý-chuyến) trả `503` và không ghi vé. Khi mất phản hồi sau `201`, thử lại nhận đúng vé đã ghi. |
| Phục hồi sau chờ khóa | `fault.db_lock_wait_recovery` trượt riêng ở phiên `reference`. | Quan sát được 2 giao dịch chờ khóa. Trong 50 yêu cầu, 48 nhận `503` và 2 nhận `201`. Tồn ghế khớp. S7 đo riêng phục hồi sau quá tải. |

## 8.5. Đối chiếu tiêu chuẩn

Nhóm tự đánh giá 54 tiêu chí đã chọn. **Đáp ứng** yêu cầu có cơ chế và phép kiểm tra tương ứng. **Đáp ứng một phần** còn điều kiện chưa thỏa. **Không áp dụng** nằm ngoài phạm vi dự án. Bảng này không thay thế chứng nhận độc lập.

| Tiêu chuẩn | Đáp ứng | Đáp ứng một phần | Không áp dụng |
|---|---:|---:|---:|
| [ISO/IEC 25010:2023](#851-isoiec-250102023) | 7 | 1 | 1 |
| [OWASP API Security Top 10 (2023)](#852-owasp-api-security-top-10-2023) | 7 | 1 | 2 |
| [OWASP ASVS v4.0.3 (Levels 1–2)](#853-owasp-asvs-v403-levels-12) | 12 | 1 | 1 |
| [NIST SP 800-63B](#854-nist-sp-800-63b) | 8 | 1 | 0 |
| [RFC 7519, RFC 8725, RFC 6238 & RFC 9110](#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) | 7 | 0 | 1 |
| [ISTQB CT-PT & ISO/IEC 25023](#856-istqb-ct-pt--isoiec-25023) | 4 | 0 | 0 |
| **Tổng** | 45 | 4 | 5 |

<details><summary>Tài liệu tham chiếu</summary>

- [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html)
- [OWASP API Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x00-header/)
- [OWASP ASVS v4.0.3 (L1–L2)](https://owasp.org/www-project-application-security-verification-standard/)
- [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html)
- [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519)
- [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725)
- [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238)
- [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110)
- [OpenAPI 3](https://spec.openapis.org/oas/latest.html)
- [ISTQB CT-PT](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf)
- [ISO/IEC 25023](https://www.iso.org/standard/35747.html)

</details>

### 8.5.1. ISO/IEC 25010:2023

<details><summary>Xem chi tiết</summary>

| Đặc tính | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Phù hợp chức năng | Đáp ứng | Kiểm thử tích hợp, kiểm thử HTTP và SMTP chạy thật, kiểm thử giao diện trên trình duyệt. Xem [kiểm thử tự động](#ci-trên-nhánh-dev) và [kiểm chứng nghiệp vụ](#82-nghiệp-vụ-và-tính-nhất-quán). |
| Hiệu quả hiệu năng | Đáp ứng một phần | [Tải cố định](#tải-cố-định-trên-phase-2) đạt 12/12 lượt, gồm [3/3 cặp tranh ghế](#giữ-ghế-trên-chuyến-thường-asr-02). [S8](#s8--khả-năng-mở-rộng) trên `9e29318b` đạt 48/48. Bản `1586bcf4` đạt [3/3 lượt ở 200 VU](#user-scalability-ở-200-vu). |
| Tương thích | Đáp ứng | API REST/JSON có đặc tả OpenAPI 3 đầy đủ. Hệ thống chạy được bằng Docker Compose và trên Render. |
| Khả năng tương tác | Đáp ứng | Giao diện phủ các luồng tìm chuyến, giữ và quản lý vé, tài khoản, 2FA và quản trị. Tuân theo các yêu cầu WCAG 2.1 AA về điều hướng, nhãn và độ tương phản. |
| Độ tin cậy | Đáp ứng | Khóa chống gửi trùng, ràng buộc chống trùng lịch xe, hàng đợi thư ghi cùng giao dịch nghiệp vụ, vòng đời giữ chỗ và hoàn tiền. Đối soát không phát hiện lệch ghế hay doanh thu. |
| Bảo mật | Đáp ứng | Phiên ngắn hạn có thu hồi, 2FA bắt buộc cho quản trị, giới hạn số lần thử, nhật ký kiểm toán chỉ thêm. Chi tiết ở [chương 09](09-security-architecture.md). |
| Khả năng bảo trì | Đáp ứng | 9 module với ranh giới được kiểm tra tự động trong CI, migration theo module, quyết định thiết kế ghi trong [ADR](adr/). |
| Tính linh hoạt | Đáp ứng | Cấu hình qua biến môi trường, bộ đếm giới hạn tần suất chạy trong bộ nhớ hoặc Redis, các cấu hình Compose mở rộng cho nhiều backend và HTTPS. |
| An toàn | Không áp dụng | Hệ thống bán vé không điều khiển thiết bị vật lý. |

</details>

### 8.5.2. OWASP API Security Top 10 (2023)

<details><summary>Xem chi tiết</summary>

| Rủi ro | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| API1: Phân quyền theo đối tượng | Đáp ứng | Vé của tài khoản khác trả `404` như vé không tồn tại, ở cả xem, xác nhận và hủy. |
| API2: Xác thực | Đáp ứng | Access token được đối chiếu với trạng thái tài khoản ở mỗi yêu cầu. Refresh token xoay vòng và thu hồi khi bị dùng lại. Giới hạn số lần thử. Đăng ký không tiết lộ email đã tồn tại. |
| API3: Phân quyền theo thuộc tính | Đáp ứng | Request từ chối trường lạ và enum dạng số. Không có API đổi vai trò. |
| API4: Tiêu thụ tài nguyên | Đáp ứng một phần | Phân trang tối đa 100 dòng, giới hạn tần suất xác thực và số yêu cầu đặt vé đồng thời. [Ngưỡng 1 MiB](#giới-hạn-thân-yêu-cầu-http) mới được xác minh qua Nginx local. |
| API5: Phân quyền theo chức năng | Đáp ứng | Mỗi route khai báo vai trò, route không khai báo bị từ chối; API quản trị cần ADMIN đã bật 2FA. Danh sách route được cố định bằng kiểm thử. |
| API6: Luồng nghiệp vụ nhạy cảm | Đáp ứng | Giới hạn tần suất cho đăng ký, đăng nhập và mã email. Tối đa 10 ghế mỗi tài khoản mỗi chuyến. |
| API7: SSRF | Không áp dụng | Không API nào nhận URL hay gọi ra ngoài theo dữ liệu người dùng. |
| API8: Cấu hình bảo mật | Đáp ứng | CORS chỉ nhận nguồn khai báo; Swagger tắt mặc định; Actuator chỉ lắng nghe nội bộ; CSP, các header bảo mật, TLS 1.2/1.3 và HSTS. Cơ sở dữ liệu và công cụ giám sát chỉ mở trên loopback. |
| API9: Quản lý danh mục API | Đáp ứng | Đặc tả OpenAPI phủ đủ 44 thao tác và được kiểm thử đối chiếu với mã nguồn. |
| API10: Dùng API bên thứ ba | Không áp dụng | Hệ thống chỉ kết nối PostgreSQL, Redis và SMTP đã cấu hình. |

</details>

### 8.5.3. OWASP ASVS v4.0.3 (Levels 1–2)

<details><summary>Xem chi tiết</summary>

| Nhóm yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| V1: Kiến trúc và mô hình mối đe dọa | Đáp ứng | Ranh giới module và quy tắc kiến trúc được kiểm tra trong CI. Mô hình mối đe dọa ở [chương 09](09-security-architecture.md). Quyết định ghi trong [ADR](adr/). |
| V2: Xác thực | Đáp ứng | Mật khẩu băm bằng BCrypt. Thời gian phản hồi đăng nhập không phụ thuộc email có tồn tại. Mã email 8 số hạn 10 phút, tối đa 5 lần sai; ADMIN bắt buộc TOTP, khóa 1 giờ sau 5 lần sai. |
| V3: Quản lý phiên | Đáp ứng | Access token 15 phút. Phiên `USER` tối đa 7 ngày, phiên `ADMIN` tối đa 12 giờ và hết sau 30 phút không hoạt động. Đăng xuất, đổi hoặc đặt lại mật khẩu thu hồi mọi phiên. |
| V4: Kiểm soát truy cập | Đáp ứng | Mỗi yêu cầu kiểm tra trạng thái, vai trò và phiên bản phiên của tài khoản. Mặc định từ chối. Kiểm tra chủ vé. |
| V5: Kiểm tra đầu vào | Đáp ứng | Kiểm tra kiểu và giá trị ở lớp web, từ chối trường lạ, truy vấn SQL tham số hóa. |
| V6: Mật mã lưu trữ | Đáp ứng | Bộ sinh số ngẫu nhiên an toàn cho mã và token; HMAC cho mã email. Băm refresh token; AES-256-GCM cho secret TOTP và nội dung thư chờ gửi. |
| V7: Xử lý lỗi và ghi nhật ký | Đáp ứng | Sự kiện kiểm toán ghi cùng giao dịch nghiệp vụ. Nhật ký chỉ thêm, ứng dụng không sửa hay xóa được. Lần bị từ chối thường xuyên ghi vào log bảo mật kèm IP ([ADR-006](adr/ADR-006-isolate-audit-schema.md)). |
| V8: Bảo vệ dữ liệu | Đáp ứng | Phản hồi xác thực không được cache. Dữ liệu nhạy cảm bị che khi ghi log. Lỗi cơ sở dữ liệu không lộ nội dung dòng. |
| V9: Truyền thông | Đáp ứng | TLS 1.2/1.3 với HSTS; SMTP bắt buộc STARTTLS ngoài môi trường phát triển. |
| V10: Mã độc và chuỗi cung ứng | Đáp ứng | Image nền ghim theo digest, cập nhật phụ thuộc tự động, CI quét lỗ hổng. Container chạy bằng user không phải root. |
| V11: Logic nghiệp vụ | Đáp ứng | Khóa chống gửi trùng, giữ ghế bằng một lệnh cập nhật có điều kiện, giới hạn đồng thời, chống trùng lịch xe, hết hạn giữ chỗ, vòng đời hoàn tiền. |
| V12: Tệp và tài nguyên | Không áp dụng | Không có tải lên hay phục vụ tệp của người dùng. |
| V13: API và dịch vụ web | Đáp ứng một phần | Có hợp đồng JSON, CORS, giới hạn tần suất và OpenAPI. Chưa xác minh [giới hạn thân yêu cầu JSON](#giới-hạn-thân-yêu-cầu-http) trên API trực tiếp và Render. |
| V14: Cấu hình | Đáp ứng | Swagger tắt mặc định, Actuator chỉ nội bộ. Ứng dụng không khởi động khi thiếu hoặc yếu khóa bí mật, thiếu tài khoản migration riêng hay CORS dùng ký tự đại diện. |

</details>

### 8.5.4. NIST SP 800-63B

<details><summary>Xem chi tiết</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Độ dài tối thiểu, không ép thành phần | Đáp ứng | Mật khẩu mới 12–128 ký tự, không yêu cầu chữ hoa hay ký tự đặc biệt. |
| Hỗ trợ mật khẩu dài, không cắt bớt | Đáp ứng | Chấp nhận tới 128 ký tự Unicode. Băm SHA-256 trước BCrypt nên không bị cắt. |
| Chặn mật khẩu phổ biến | Đáp ứng | Từ chối khoảng 10.000 mật khẩu phổ biến khi đăng ký, đổi và đặt lại mật khẩu. |
| Hàm băm chậm có salt | Đáp ứng | BCrypt cost 10 có salt. |
| Giới hạn số lần thử | Đáp ứng | Giới hạn theo IP cho API xác thực và theo tài khoản cho đăng nhập, đổi mật khẩu và 2FA ([quy định](05-api-design.md#531-authentication)). |
| Không ép đổi mật khẩu định kỳ | Đáp ứng | Mật khẩu không có hạn dùng. |
| Mã gửi qua kênh ngoài | Đáp ứng | Mã 8 số ngẫu nhiên, hạn 10 phút, tối đa 5 lần sai, lưu dạng HMAC và so sánh thời gian hằng. |
| MFA (AAL2) cho tài khoản đặc quyền | Đáp ứng một phần | ADMIN phải bật TOTP và đăng nhập lại mới dùng được quyền quản trị. Mỗi mã chỉ dùng một lần. Khóa 1 giờ sau 5 lần sai. Khôi phục 2FA [cần người vận hành](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration) và thao tác quản trị chưa yêu cầu xác thực lại. |
| Thời hạn phiên và TLS | Đáp ứng | Access token 15 phút. Phiên `ADMIN` tối đa 12 giờ và 30 phút không hoạt động. Thu hồi khi đăng xuất hoặc đặt lại mật khẩu; TLS 1.2/1.3 với HSTS. |

</details>

### 8.5.5. RFC 7519, RFC 8725, RFC 6238 & RFC 9110

<details><summary>Xem chi tiết</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Cố định thuật toán ký (RFC 8725) | Đáp ứng | Chỉ chấp nhận HS256. Từ chối `alg=none` và thuật toán khác. |
| Độ mạnh khóa ký (RFC 7518, 8725) | Đáp ứng | Khóa phải có ít nhất 256 bit, kiểm tra khi khởi động. |
| Kiểm tra claim (RFC 7519) | Đáp ứng | Kiểm tra người phát hành, định danh người dùng, thời điểm phát hành và hết hạn, không cho phép lệch đồng hồ. |
| Payload tối thiểu (RFC 8725) | Đáp ứng | Token chỉ chứa định danh, người phát hành, thời điểm và phiên bản phiên. |
| Hạn ngắn và thu hồi (RFC 8725) | Đáp ứng | Access token 15 phút, đối chiếu phiên bản phiên với cơ sở dữ liệu ở mỗi yêu cầu, refresh token xoay vòng. |
| Claim `aud` (RFC 7519, 8725) | Không áp dụng | Một dịch vụ vừa phát hành vừa sử dụng token. |
| TOTP (RFC 6238) | Đáp ứng | HMAC-SHA1, 6 chữ số, bước 30 giây, cửa sổ ±1 bước. Chống dùng lại mã. Khớp bộ vector kiểm thử của RFC. |
| Ngữ nghĩa HTTP (RFC 9110) | Đáp ứng | Mã trạng thái đúng ngữ nghĩa; `Retry-After` cho `429` và `503`; `409` khi khóa chống trùng đi kèm nội dung khác. Phản hồi xác thực không được cache. |

</details>

### 8.5.6. ISTQB CT-PT & ISO/IEC 25023

<details><summary>Xem chi tiết</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Loại kiểm thử | Đáp ứng | [Kế hoạch kiểm thử hiệu năng](../load-tests/ACCEPTANCE.md#72-các-loại-kiểm-thử) phân biệt tải dự kiến, tranh ghế, khả năng mở rộng, ngưỡng tải, tải đột biến và tải dài. Smoke kiểm tra môi trường. Phục hồi được đo sau quá tải. |
| Mục tiêu độ trễ và lỗi | Đáp ứng | [ASR-03](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) đặt SLO nội bộ. [Cấu hình](../load-tests/config/acceptance.yaml) dùng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và lỗi ngoài dự kiến ≤ 0,1%. |
| Phép đo hiệu năng | Đáp ứng | [Quy tắc đo](../load-tests/ACCEPTANCE.md#78-chỉ-số-hiệu-năng) tách độ trễ, thông lượng, tài nguyên và năng lực phục vụ. [Kết quả so sánh theo cặp](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) chỉ áp dụng cho phiên bản và môi trường đã đo. |
| Kiểm tra bộ công cụ | Đáp ứng | [CI](../.github/workflows/ci.yml) chạy kiểm thử bộ phát tải. [Quy trình Kaggle](../load-tests/README.md#2-chạy-trên-kaggle) cần chạy riêng để đánh giá ứng dụng. |

</details>

## 8.6. Ma trận kiểm chứng ASR

[Chương 02](02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability) xác định tiêu chí. Ma trận tổng hợp bằng chứng theo [quy trình kiểm tải](../load-tests/ACCEPTANCE.md). Mỗi kết luận chỉ áp dụng cho phiên bản và điều kiện đã nêu.

| ASR | Kết luận | Bằng chứng | Phạm vi còn thiếu |
|---|---|---|---|
| [`ASR-01`](02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch)<br>Tính toàn vẹn giao dịch | Một phần | [Đặt và hủy vé](#đặt-vé-và-quản-lý-chuyến), [42/42 lượt đối soát S1–S4](../load-tests/results/kaggle-1d9940a/reconciliation.csv) và 48/48 lượt S8 trên `9e29318b` khớp dữ liệu. [87.931 booking ở 200 VU](#user-scalability-ở-200-vu) khớp trên `1586bcf4`. | Chạy lại bộ mới trên Kaggle. Kiểm chứng độ bền của các giao dịch đã ghi sau khi PostgreSQL khởi động lại. |
| [`ASR-02`](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng)<br>Cô lập ảnh hưởng của chuyến nóng | Đạt trong phạm vi đo | [3/3 cặp Kaggle](#kết-quả-ở-trạng-thái-ổn-định) đạt sau 30 giây tải Normal theo [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md). | Một JVM, đo đến `HELD`. Theo dõi khởi động riêng trong ASR-03. |
| [`ASR-03`](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng)<br>Khả năng đáp ứng và mở rộng | Một phần | [Tải cố định](#tải-cố-định-trên-phase-2) đạt 12/12 lượt. S3 không quan sát thấy dữ liệu cũ. [720/720 lượt đăng nhập](#kiểm-chứng-quyết-định-kiến-trúc) thành công. [S8 ở 200 VU](#user-scalability-ở-200-vu) đạt 3/3 lượt. | Có 4 phản hồi 503 khi tăng tải. Chưa chạy toàn bộ S8 trên `1586bcf4`. S6 chưa chốt ngưỡng 5%. Thiếu đối chứng Phase 1 ở Peak. |
| [`ASR-04`](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập)<br>Xác thực và kiểm soát truy cập | Một phần | [Xác thực](#hợp-đồng-openapi-của-luồng-xác-thực), [thiết lập và khôi phục 2FA](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị), giới hạn tần suất và [gửi lại OTP trên local](#email-xác-thực-và-giới-hạn-tần-suất). | Chạy lại trên Kaggle và kiểm tra thu hồi phiên, bộ đếm trên nhiều instance. |
| [`ASR-05`](02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi)<br>Khả năng chịu lỗi và phục hồi | Một phần | [S7 phục hồi sau đỉnh tải tham chiếu](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi), [dừng worker](#xử-lý-bất-đồng-bộ-và-phục-hồi), sự cố Redis và [chờ khóa DB trên local](#đối-chiếu-kiểm-tra-kaggle-và-local). | Kiểm tra lại chờ khóa trên Kaggle. Diễn tập mất instance, phục hồi PostgreSQL và [quay lui đồng bộ ứng dụng, worker và DB](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback). Chưa đo RPO/RTO khi mất máy chủ. |
| [`ASR-06`](02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo)<br>Độ tin cậy của thông báo | Một phần | [Mailpit](#xử-lý-bất-đồng-bộ-và-phục-hồi) ghi nhận P95 từ HTTP đến SMTP là 1,117 giây với 20 lần đăng ký tuần tự. | Đo trên SMTP thực và kiểm tra thời gian phục hồi khi tải tăng. |
| [`ASR-07`](02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)<br>Khả năng thay đổi và tích hợp | Một phần | [Ranh giới module](#kiểm-tra-ranh-giới-9-module) và chính sách hủy theo vé đã được kiểm tra. [Bản V1–V14 không khởi động với DB V1–V5](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị). | Kiểm tra tương thích API và worker khi nâng cấp. Xác minh cặp ứng dụng và DB dự phòng trước khi chuyển đổi. |
| [`ASR-08`](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)<br>Khả năng kiểm toán và bảo vệ dữ liệu | Một phần | [Quyền và tính toàn vẹn audit](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [chính sách lưu trữ](adr/ADR-006-isolate-audit-schema.md). | Kiểm chứng bảo vệ bản sao lưu, đối chiếu kết quả phân quyền đọc và xóa theo ASR-04. |

**Giới hạn của phép đo theo AC-06.** Mỗi lượt S8 chỉ chạy một JVM backend. Chưa đo thông lượng duy trì khi tăng số instance.

## 8.7. Giới hạn và kiểm chứng tiếp theo

| Ưu tiên kiểm chứng | Điều kiện để kết luận |
|---|---|
| Phát hành và quay lui | Đo thời gian CI, phát hiện lỗi và quay lui. Các mốc tham khảo 15, 5 và 5 phút chỉ dùng theo dõi. Diễn tập [quay lui phiên bản](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) trên môi trường thử. |
| Khởi động và khả năng mở rộng | Kiểm tra lại S8 trên bản kết hợp. Đối chiếu lỗi khởi động với bộ đếm timeout khi xác thực, xử lý nghiệp vụ và chờ suất đọc. |
| Đối chứng Peak | Cần hai phiên bản cùng hoàn tất lịch tải. Tách ảnh hưởng của bộ phát, JVM và DB trước khi giải thích chênh lệch. |
| Ngưỡng tải và độ bền | Xác nhận lại cận dưới và cận trên S6 ở độ chính xác 5% với bộ phát đủ tài nguyên. Chạy lại S5 và S7 theo [ngưỡng đã xác nhận](../load-tests/ACCEPTANCE.md#cách-tìm-ngưỡng-và-đo-tải-dài). |
| Tính đúng đắn và phục hồi | Chạy lại [các ca đã tách](#đối-chiếu-kiểm-tra-kaggle-và-local) trên Kaggle và đối soát trạng thái DB, số thư và phản hồi HTTP. |

| Triển khai thực tế | [Bản `9746723`](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) đã qua kiểm tra sau triển khai. Cần đo riêng hiệu năng và [giới hạn thân yêu cầu](#giới-hạn-thân-yêu-cầu-http) trên Render. |

### Chạy lại các kiểm tra tự động

<details><summary>Chuẩn bị cơ sở dữ liệu và chạy kiểm thử bằng PowerShell</summary>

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

Hai lớp `*SmokeIT` chạy riêng với Mailpit cục bộ trên cổng SMTP `1025` và HTTP `8025`. Cài [phụ thuộc Python](../load-tests/requirements-kaggle.txt) trong môi trường ảo trước khi chạy hai bộ kiểm thử công cụ.

```powershell
.\mvnw.cmd -B "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" "-Dmailpit.burst=true" test
python -B -m unittest discover -s load-tests/tests -v
python -B -m unittest discover -s load-tests/phase-comparison -v
```

- Dừng container tạm sau khi kiểm thử bằng `docker stop busbooking-test-db`. Docker tự xóa container đã chạy với `--rm`.
- [Kiểm thử frontend](../frontend/README.md#verification)
- [Kiểm tải trên Kaggle](../load-tests/README.md)
- [Kiểm tra kế hoạch truy vấn SQL](../load-tests/sql/README.md)

</details>

---

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 09 · Kiến trúc bảo mật](09-security-architecture.md)
