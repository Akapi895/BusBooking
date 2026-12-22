# 8. Kiểm chứng và đánh giá (Verification and Validation)

Chương này đối chiếu [yêu cầu nghiệp vụ](01-overview-and-requirements.md) và [8 yêu cầu có ý nghĩa kiến trúc (ASR)](02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) với kết quả kiểm thử trên CI, môi trường local và Kaggle.

- [8.1. Phạm vi và kết quả chính](#81-phạm-vi-và-kết-quả-chính)
- [8.2. Nghiệp vụ và tính nhất quán](#82-nghiệp-vụ-và-tính-nhất-quán)
- [8.3. Kiến trúc và kiểm toán](#83-kiến-trúc-và-kiểm-toán)
- [8.4. Đánh giá hiệu năng](#84-đánh-giá-hiệu-năng)
- [8.5. Đối chiếu tiêu chuẩn](#85-đối-chiếu-tiêu-chuẩn)
- [8.6. Ma trận kiểm chứng ASR](#86-ma-trận-kiểm-chứng-asr)
- [8.7. Giới hạn và kiểm chứng tiếp theo](#87-giới-hạn-và-kiểm-chứng-tiếp-theo)

## 8.1. Phạm vi và kết quả chính

| Phạm vi | Kết quả chính | Giới hạn kết luận |
|---|---|---|
| [Nghiệm thu kiến trúc](#ma-trận-nghiệm-thu) | 30/30 tiêu chí của 8 ASR đạt trong phạm vi đo. | Bằng chứng đến từ nhiều đợt kiểm thử. Mỗi kết quả gắn với phiên bản và môi trường đã ghi. |
| [So sánh Phase 1 và Phase 2](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | Khi có tranh ghế, P95 đặt vé trên chuyến thường giảm 84,4%. Ở tải Normal, P95 đặt vé tăng 11,1%. | 50/60 cặp hợp lệ. Phase 1 dừng sớm ở Peak. |
| [Toàn vẹn dữ liệu](../load-tests/results/kaggle-370ee33/reconciliation.csv) | 140/140 lượt đối soát S1–S4 khớp. Mỗi vòng S2 bán đúng 40 ghế trên chuyến nóng. | Đối soát dữ liệu bao gồm cả các lượt thiếu đối chứng về độ trễ. |
| [Ngưỡng tải và phục hồi](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) | S6 đạt ở 264 VU và vượt SLO ở 277 VU. S7 phục hồi sau 7–9 giây. | P95 đọc vượt 300 ms ở đỉnh 528 VU trong cả ba lượt S7. |
| [Khả năng mở rộng](#s8--khả-năng-mở-rộng) | S8 đạt 23/24 lượt. Phiên riêng ở 20 lượt giữ ghế/s đạt 3/3 trên cùng JAR. | Đủ bằng chứng theo từng mức cho ASR-03.4. Phiên đầy đủ chưa đạt `SCALABILITY_PASS`. |

### CI trên nhánh dev

[GitHub Actions tại commit `1d45844`](https://github.com/Akapi895/BusBooking/actions/runs/50835653102) hoàn tất **3/3 tác vụ** trong 3 phút 21 giây. Các kịch bản S1–S8 chạy riêng trên Kaggle.

<details>
<summary>Kết quả từng tác vụ CI</summary>

| Job | Kết quả |
|---|---|
| `verify` | Maven 593/593, gồm Redis. Frontend 82/82. Kiểm tra ranh giới 9 module đạt. Hai ca HTTP và SMTP cơ bản đạt, hai ca gửi theo lô chạy riêng [tại local](#xử-lý-bất-đồng-bộ-và-phục-hồi). |
| `load-harness` | 108/108 kiểm thử bộ phát tải và 41/41 kiểm thử so sánh theo cặp. |
| `docker-image` | Build image, quét Trivy và kiểm tra cấu hình Docker Compose đạt. |

</details>

[Hướng dẫn chạy lại các kiểm tra tự động](#chạy-lại-các-kiểm-tra-tự-động)

## 8.2. Nghiệp vụ và tính nhất quán

### Hợp đồng OpenAPI của luồng xác thực

[OpenApiConsoleContractTest](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) đối chiếu [đặc tả trong kho mã](openapi.json) với Springdoc. [Chương 05](05-api-design.md#52-danh-sách-các-api-đã-triển-khai) liệt kê các API và quyền truy cập.

<details>
<summary>Điều kiện kiểm chứng của 5 luồng xác thực</summary>

| Luồng | Điều kiện kiểm chứng |
|---|---|
| Xác minh email | Mã OTP và mật khẩu đăng ký phải khớp tài khoản đang chờ xác minh. |
| Làm mới phiên | Có refresh cookie `HttpOnly`, CSRF cookie và header `X-XSRF-TOKEN`. |
| Đăng xuất | Kiểm tra CSRF khi dùng cookie. Có thể dùng Bearer JWT khi không có refresh cookie. Phiên đã thu hồi không được làm mới. |
| Thiết lập 2FA lần đầu cho `ADMIN` | Kiểm tra mật khẩu và mã thiết lập do người vận hành cấp. API quản trị chỉ khả dụng sau khi bật 2FA và đăng nhập lại. |
| Giới hạn tần suất | Kiểm tra `429` khi vượt hạn mức và `503` khi kho bộ đếm không khả dụng. Kiểm tra `Retry-After` ở các API có quy định thử lại. |

</details>

### Đặt vé và quản lý chuyến

Khi hết thời gian chờ khóa trước khi ghi, API trả `503` kèm `Retry-After`. Tồn ghế giữ nguyên. Sau khi nhả khóa, yêu cầu thử lại tạo đúng một vé.

<details>
<summary>11 tình huống đặt vé, đổi lịch và hủy chuyến</summary>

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

</details>

### Email, xác thực và giới hạn tần suất

Hai yêu cầu gửi lại OTP đồng thời chỉ tạo một thư trong Mailpit. Khi hai backend dùng chung Redis với hạn mức thử nghiệm hai lần đăng nhập, yêu cầu thứ ba nhận `429`.

<details>
<summary>5 tình huống với OTP, SMTP và Redis</summary>

| Tình huống | Kết quả quan sát |
|---|---|
| Gửi lại OTP đồng thời (`concurrency.otp`) | Mỗi tài khoản nhận hai phản hồi `202` giống nhau, có một tác vụ gửi thành công và một thư trong Mailpit. Mã dùng lần đầu trả `204`, dùng lại trả `400`. Với tài khoản khác, sau 5 lần nhập sai, mã đúng cũng bị từ chối. |
| SMTP gián đoạn | API đăng ký nhận yêu cầu. Worker gửi lại khi Mailpit hoạt động. [Kết quả hàng đợi](#xử-lý-bất-đồng-bộ-và-phục-hồi). |
| Hai backend dùng chung Redis | Với hạn mức thử nghiệm 2 lần đăng nhập, yêu cầu thứ ba nhận `429`. Thay `X-Forwarded-For` từ client vẫn bị giới hạn. |
| Redis gián đoạn | API xác thực trả `503` kèm `Retry-After`. API công khai vẫn trả `200`. |
| Yêu cầu đặt lại mật khẩu | [Kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) xác nhận cùng phản hồi `202` cho email không đủ điều kiện và yêu cầu trong thời gian chờ gửi lại. |

</details>

### Giới hạn thân yêu cầu HTTP

| Đường truy cập | Bằng chứng |
|---|---|
| Nginx của dự án | Thử `POST` với [cấu hình local](../deploy/nginx/nginx-app.conf) và upstream giả lập. Nginx chuyển tiếp đúng 1 MiB (1.048.576 byte), upstream trả `204`. Thêm 1 byte, Nginx trả `413`. |
| API trực tiếp và Render | Chưa xác minh được ngưỡng tương đương cho JSON trên các đường này. Xem [giới hạn kích thước yêu cầu tại mục 9.3](09-security-architecture.md#chống-lạm-dụng). |

### Truy vết yêu cầu đến dữ liệu

<details>
<summary>Đối chiếu 26 yêu cầu chức năng và 20 quy tắc nghiệp vụ</summary>

[Ma trận FR và BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) phân công 26 FR và 20 BR cho 27 Logical Components. [Bảng tra mã nguồn](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) dẫn đến các lớp triển khai. Kiểm tra phụ thuộc xác nhận ranh giới của 9 module. Mức đạt từng ASR còn phụ thuộc vào [kết quả kiểm chứng](#86-ma-trận-kiểm-chứng-asr).

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| `FR-01–FR-04`, `BR-01–BR-03` | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh bằng mã và mật khẩu rồi đăng nhập. |
| `FR-05–FR-06`, `FR-08–FR-09`, `BR-04`, `BR-19` | `password_resets` lưu mã băm đặt lại mật khẩu, cấp cho cả tài khoản chưa xác minh. Đặt lại thành công thì xác minh email. `token_version` và `refresh_tokens` ràng buộc [phiên](09-security-architecture.md#xác-thực-và-phiên) với tài khoản. Phiên `ADMIN` có hạn 12 giờ và 30 phút không hoạt động. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest`. |
| `FR-07`, `BR-04` | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| `FR-10`, `BR-04`, `BR-15` | `ADMIN` cần mã thiết lập cho lần đầu, phải xác nhận TOTP và đăng nhập lại. Ứng dụng khóa TOTP sau 5 lần sai. V1 thu hồi phiên khi đổi yếu tố và chặn tài khoản ứng dụng cấp quyền ADMIN. V5 ghi nhật ký khi đổi vai trò bằng SQL. | `AdminEnrollmentIntegrationTest`, `FlywaySchemaIntegrationTest`, `MigrationPreflightIntegrationTest`. |
| `FR-11–FR-13` | LC-09 tra địa điểm trong `catalogue`. LC-10 của `discovery` lấy ID tuyến từ `catalogue` và chuyến còn ghế từ `reservation`. | Tra cứu địa điểm, thử tìm chuyến có và không lọc (Q1, Q2), mở chi tiết. |
| `FR-14–FR-16`, `BR-09–BR-11`, `BR-16`, `BR-18` | `booking_idempotency`, `trips.available_seats` và `bookings` thay đổi trong cùng giao dịch. Hết hạn giữ chỗ phải hoàn ghế. | Gửi lại cùng khóa, tranh ghế cuối, kiểm tra rollback và quá hạn (Q4, Q6). |
| `FR-17–FR-18`, `BR-05`, `BR-12` | `USER` chỉ thao tác với vé của mình. LC-21 kiểm tra quyền và mốc báo trước trên vé. LC-17 trả ghế đúng một lần. | `TripBookingIntegrationTest`, lịch sử vé (Q3) và số ghế đã lấy (Q4). |
| `FR-19–FR-22`, `BR-06–BR-08`, `BR-14` | Khóa duy nhất bảo vệ tên, email, tuyến và biển số. [CatalogueUsageGuard](03-system-architecture.md#332-ranh-giới-và-giao-tiếp-giữa-các-module) kiểm tra các chuyến liên quan đến nhà xe, phương tiện hoặc tuyến. | Kiểm thử quản lý nhà xe, địa điểm, tuyến và phương tiện. |
| `FR-23`, `BR-13`, `BR-15`, `BR-17`, `BR-20` | GiST ngăn trùng lịch xe. Giờ đi và đến theo `Asia/Ho_Chi_Minh`. Hủy chuyến đưa vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và ghi job email cùng audit. | `AdminManagementIntegrationTest`, vòng đời chuyến (Q5), email (Q7) và danh sách chuyến (A5–A7). |
| `FR-24`, `BR-05`, `BR-13`, `BR-15` | `ADMIN` tra cứu booking theo bộ lọc và ghi nhận `REFUNDED` sau khi hoàn tiền bên ngoài. | [Luồng trình duyệt trên DB tạm](../frontend/local.e2e.cjs) và lọc booking (A1–A4). |
| `FR-25`, `BR-15` | [Nhật ký](09-security-architecture.md#nhật-ký-bảo-mật) ghi cùng giao dịch nghiệp vụ hoặc ghi riêng một số lần từ chối. | [Giao dịch và quyền](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [bộ lọc nhật ký](07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) (Q8) và [kiểm thử quyền, khoảng thời gian](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java). |
| `FR-26` | Dashboard tổng hợp số lượng bản ghi danh mục, chuyến và booking theo trạng thái, kể cả trạng thái có số đếm bằng 0. | [Đối chiếu số đếm với DB và kiểm tra quyền](../src/test/java/com/example/busbooking/api/AdminConsoleIntegrationTest.java) và [kiểm tra trên trình duyệt](../frontend/admin.browser.test.cjs). |

</details>

## 8.3. Kiến trúc và kiểm toán

### Kiểm tra ranh giới 9 module

| Phép kiểm tra | Kết quả |
|---|---|
| [Spring Modulith](../src/test/java/com/example/busbooking/architecture/ModularityTests.java) và [ArchUnit](../src/test/java/com/example/busbooking/architecture/ArchitectureRulesTest.java) | Nhận diện đủ 9 module và kiểm tra các phụ thuộc được phép. Các thành phần chuyến và đặt vé cùng thuộc `reservation`. |
| [Kiểm tra JAR](../load-tests/scripts/bbtest/architecture.py) | Duyệt 375 lớp của JAR `9a6b0ab6`. Đủ 9 module. Không phát hiện tham chiếu gói trái quy định trong constant pool. |
| [Dashboard](../src/test/java/com/example/busbooking/reporting/ReportingModuleTest.java) | `reporting` tổng hợp dữ liệu danh mục và phân biệt số chuyến với số vé có cùng tên trạng thái. |

### Kiểm thử phục hồi và phiên local

<details>
<summary>Kết quả Maven, HTTP, Mailpit và bộ công cụ kiểm tải theo phiên bản</summary>

| Bộ kiểm thử local | Kết quả |
|---|---|
| Maven `verify` · JAR `9a6b0ab6` | 592 đạt, 0 lỗi, 1 bỏ qua trong 593 ca. `RedisRateLimitIntegrationTest` cần Redis riêng. |
| Hợp đồng HTTP · JAR `9a6b0ab6` | 47/47 ca trong [ErrorContractTest](../src/test/java/com/example/busbooking/api/ErrorContractTest.java) và [PoolTimeoutContractTest](../src/test/java/com/example/busbooking/api/PoolTimeoutContractTest.java), đã tính trong Maven `verify`. |
| HTTP và Mailpit · `1d45844` | 4/4 ca đạt, gồm 20 đăng ký và thử gửi bù. |
| Công cụ kiểm tải · `1d45844` | 108/108 ca trong `load-tests/tests`, 41/41 ca trong `load-tests/phase-comparison`. Đây là kiểm thử công cụ, không phải lượt đo hiệu năng. |

</details>

[Kiểm thử tích hợp qua HTTP](../load-tests/scripts/check_asr_recovery.py) dùng JDK 21, PostgreSQL 16.4 với ICU và Mailpit 1.32.0 trên loopback. Mỗi lần chạy tạo cụm DB riêng, không khôi phục snapshot giữa các bước. JAR local kiểm thử mất kết nối trên mã nguồn của `1d45844` có SHA-256 `9a6b0ab6172be3fc5f13cd63a626d3d54c16c25e3c5a5e8d45bf4775c0c9c6be`.

Khi PostgreSQL mất kết nối, cả 13 yêu cầu thử nghiệm trên JAR `9a6b0ab6` đều trả HTTP 503. Trước khi sửa, 4/5 yêu cầu giữ ghế trên `007bf3bc` trả HTTP 500 khi DB dừng.

<details>
<summary>Mất kết nối, hoàn tác giao dịch và thu hồi phiên (ASR-04, ASR-05)</summary>

| Tình huống | Kết quả quan sát |
|---|---|
| Khởi động lại API, sau đó dừng và khởi động lại PostgreSQL | Trước và sau mỗi lần thử lại cùng khóa, vẫn có một vé CONFIRMED cho đúng người, giá 150.000 đồng và còn 2/3 ghế. |
| PostgreSQL dừng 5 lần, luân phiên gửi yêu cầu đọc hoặc ghi trước | 5/5 lượt `GET /api/trips/{id}` và 5/5 lượt `POST /api/bookings` trả 503 `SERVICE_UNAVAILABLE` kèm `Retry-After: 1`. Không phát sinh vé hoặc khóa chống trùng mới. Sau mỗi lần khôi phục, đối soát khớp trước khi thử lại. |
| Ngắt kết nối khi giao dịch đang chờ cập nhật tồn ghế | 3/3 lượt trả 503 kèm `Retry-After: 1`. Sau hoàn tác còn 3/3 ghế, không có vé hoặc khóa chống trùng. Gửi lại cùng `Idempotency-Key` hai lần chỉ tạo một vé, còn 2/3 ghế. |
| Cố ý chặn ghi thông báo hủy chuyến | HTTP 500, giao dịch hoàn tác toàn bộ. Sau khi bỏ lỗi, hủy lại trả 200, vé đã xác nhận chuyển sang REFUND_PENDING, vé giữ sang CANCELLED, còn đủ 3 ghế và có một thông báo. |
| Đăng xuất, đổi mật khẩu, đặt lại mật khẩu qua OTP và dùng lại refresh token đã xoay | Mỗi ca dùng hai phiên USER độc lập. JVM B làm mới được phiên do A cấp. Sau từng thao tác, cả A và B trả 401 cho access token và refresh cookie cũ của cả hai phiên. |
| Thu hồi quyền ADMIN | Đăng nhập bằng TOTP, đọc API quản trị thành công trên cả hai JVM. Sau thao tác thu hồi bằng SQL của [admin-account.sql](../deploy/admin-account.sql), cả hai từ chối truy cập và làm mới phiên cũ. |

[Bộ xử lý lỗi](../src/main/java/com/example/busbooking/platform/api/ApiErrorWriter.java) nhận diện `SQLSTATE 08006` khi xác thực JWT và khi xử lý nghiệp vụ. Nếu Hibernate hoàn tác trên kết nối đã đóng, API vẫn trả 503 dù lỗi hoàn tác che mất mã `57P01`. Các lỗi này không làm tăng bộ đếm hết thời gian chờ lấy kết nối.

</details>

#### Mất một instance khi hai JVM đang phục vụ

**ASR-05.4 đạt 3/3 lượt** trên JAR `9a6b0ab6`. JVM còn lại tiếp tục nhận đặt vé. Bộ kiểm thử gọi trực tiếp từng JVM và chủ động gửi lại yêu cầu. Các số đo trên chưa phản ánh thời gian chuyển hướng qua Nginx hay thời gian gián đoạn mà người dùng gặp trên Render.

<details>
<summary>Cách dừng một JVM, đối soát giao dịch và đo thời gian khởi động lại</summary>

JAR trước (`007bf3bc`) đạt 6/6 lượt. Mỗi lượt, bộ kiểm thử khóa hai dòng chuyến khác nhau, xác nhận cả hai JVM đang chờ cập nhật tồn ghế trong PostgreSQL rồi buộc dừng một JVM và nhả khóa.

| Kiểm tra | Kết quả cả 3 lượt trên bản mới |
|---|---|
| JVM bị dừng | Kết nối HTTP bị ngắt. Giao dịch dở dang không để lại vé hoặc khóa chống trùng. Chuyến vẫn còn 3/3 ghế. |
| JVM còn lại | Yêu cầu đang xử lý trả 201. Gửi lại yêu cầu bị ngắt với cùng khóa tạo đúng một vé. Vé đã ghi trước sự cố giữ nguyên ID. Khi hết ghế, yêu cầu mới trả 409. |
| JVM khởi động lại | Ghi thêm vé thành công. Hai JVM đọc cùng số ghế còn lại trên cả ba chuyến. Đối soát DB không phát hiện sai lệch tồn ghế hoặc thành tiền. |

Bảng dưới ghi nhận ba lượt trên bản mới khi chạy đồng thời Maven `verify`. Cột thứ hai tính từ lúc phát lệnh dừng JVM đến khi nhận phản hồi của JVM còn lại. Cột cuối tính từ lúc khởi động lại đến lần đầu quan sát `/readyz` trả 200, kiểm tra mỗi giây.

| JVM bị dừng | JVM còn lại trả 201 | JVM khởi động lại sẵn sàng |
|---|---:|---:|
| A | 19,0 ms | 15,48 s |
| B | 5,7 ms | 16,37 s |
| A | 6,8 ms | 16,03 s |

</details>

### Xử lý bất đồng bộ và phục hồi

Với 20 lượt đăng ký tuần tự, P95 từ lúc đăng ký đến khi SMTP thử nghiệm chấp nhận OTP là **1,035 giây**. Thời gian đến hộp thư của người dùng nằm ngoài phép đo.

<details>
<summary>Độ trễ email, thử lại khi SMTP lỗi và thu hồi ghế quá hạn</summary>

Hai lớp SmokeIT chạy lại trên PostgreSQL 16.4 và Mailpit 1.32.0 với backend `1d45844` và `-Dmailpit.burst=true`, đạt 4/4 ca. Các thử nghiệm dừng JVM và thu hồi ghế giữ số liệu ngày 14/12/2026.

- Độ trễ HTTP tính từ khi gửi đăng ký. Độ trễ hàng đợi tính từ `created_at`.
- Cả hai dùng thời điểm worker ghi `finished_at` sau khi SMTP chấp nhận thư, chưa tính thời gian đến hộp thư người nhận.

| Tình huống | Kết quả |
|---|---|
| [Đăng ký qua HTTP](../src/test/java/com/example/busbooking/api/AuthLiveHttpSmokeIT.java) | 20 yêu cầu tuần tự, bật outbox và nâng giới hạn đăng ký lên 30 trong môi trường kiểm thử. Mailpit nhận đúng một OTP mỗi địa chỉ. P95 theo thứ hạng gần nhất đạt 1,035 giây. |
| [Mất phản hồi SMTP](../src/test/java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) | Ngắt phản hồi `250` sau khi Mailpit đã nhận thư hủy chuyến. Sau ba lần gọi worker, hộp thư có một bản. Tác vụ chờ đối soát. Phản hồi từ chối `451` vẫn cho phép thử lại. |
| Dừng đột ngột JVM | Dừng sau khi nhận việc và trước lời chào SMTP. Chạy lại JAR trên cùng DB, không chỉnh lease. Mailpit nhận một OTP, ghi nhận hoàn tất sau 61,33 giây tính từ khi dừng. 10.000 lượt giữ chỗ quá hạn tạo lúc ứng dụng dừng được thu hồi sau 14,01 giây tính từ khi khởi động lại. |
| [SMTP từ chối lô đầu](../src/test/java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) | Thử lại 8 OTP và 2 thư hủy chuyến. Mailpit nhận đủ 20 OTP và 40 thư hủy chuyến, mỗi địa chỉ một thư. P95 hàng đợi là 6,41 giây cho OTP và 7,41 giây cho thư hủy chuyến. |
| [Mất xác nhận sau khi gửi](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | Giả lập lỗi ghi kết quả tạm thời, chỉ ghi lại DB. Khi worker dừng hai lần ngay sau khi gửi thư hủy chuyến, bộ gửi giả nhận hai lần cùng định danh. Lượt nhận thứ ba chuyển sang đối soát. |
| [Worker ngừng chạy](../src/test/java/com/example/busbooking/platform/internal/config/WorkerWatchdogTest.java) | Đồng hồ giả lập đạt 180 giây, log báo ngừng một lần rồi báo phục hồi. |
| [Thu hồi ghế](../src/main/java/com/example/busbooking/reservation/internal/persistence/SpringDataBookingRepository.java) | Chạy trực tiếp truy vấn trên 10.000 lượt giữ quá hạn của 250 chuyến. Trả đủ 10.000 ghế trong 361 ms, chạy lại trả 0 ghế. Giao dịch kiểm thử được rollback. |
| Một chuyến bị khóa trong 4 giây | Trên DB kiểm thử riêng, `SKIP LOCKED` bỏ qua chuyến bận, trả 9.960 ghế trên 249 chuyến. Chạy lại sau khi nhả khóa trả nốt 40 ghế. Chưa đo độ trễ API đặt vé đồng thời. |
| Gửi bù thư hủy chuyến | [NotificationQueueIntegrationTest](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) mô phỏng gián đoạn 7 ngày. Thư lỗi giữ payload mã hóa và chỉ được xếp lại một lần cho mỗi lần thất bại. |

</details>

### Nâng cấp cơ sở dữ liệu và quyền quản trị

**Đối chiếu schema trên PostgreSQL 16.** Hai DB trống được tạo độc lập từ 14 migration tại `1b0082c` và [5 migration theo module](04-database-design.md#41-tổng-quan). Dùng cùng tài khoản chủ sở hữu và cùng role ứng dụng tách biệt. Hai bản `pg_dump --schema-only` khớp sau khi loại `public.flyway_schema_history`, chuẩn hóa xuống dòng và bỏ mã ngẫu nhiên của `\restrict` và `\unrestrict`. Phép so sánh bao gồm quyền, hàm và trigger. Lịch sử Flyway cũ vẫn không tương thích với bộ mới.

<details>
<summary>Kiểm thử Flyway, quyền quản trị và lần chuyển đổi trên Render với Neon</summary>

| Bài kiểm thử | Điều kiện được kiểm tra |
|---|---|
| [`MigrationPreflightIntegrationTest`](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Sai mật khẩu runtime, thiếu quyền migration, dùng chung tài khoản ở production, cấp thừa quyền sửa audit và cấp `UPDATE (role_id)` trên `users` đều bị từ chối. Với role ứng dụng tách biệt, thêm ADMIN và đổi `role_id` bị từ chối, mọi cột ứng dụng cần ghi vẫn cập nhật được, thay đổi vai trò bằng role chủ sở hữu sinh `admin.role_changed`. |
| [`FlywaySchemaIntegrationTest`](../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. Kiểm tra giá trị mặc định, chỉ mục, rollback phiên bản danh mục và khôi phục thư hủy chuyến. |
| [`AdminEnrollmentIntegrationTest`](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. V1 yêu cầu mã thiết lập do người vận hành cấp cho lần đầu bật 2FA. |

**Triển khai trên Render với Neon**

- Khi khởi động lại với DB V1–V5, bản `0b269b8` dùng V1–V14 dừng vì `Migration checksum mismatch`. API gián đoạn trong lúc chờ bản mới.
- Bản `9746723` xác thực đủ 5 migration. API và web lên `Live`. Kiểm tra `/readyz` và tìm chuyến trực tiếp qua API cũng như qua web trả `200`.
- Đợt này tạo lại DB demo, giữ tài khoản `ADMIN` và nạp lại dữ liệu mẫu. Lần triển khai này chưa kiểm tra quay lui có bảo toàn giao dịch trên Neon.

</details>

### Chuyển phiên bản và phục hồi local

[Kiểm thử chuyển phiên bản](../load-tests/scripts/check_asr_transition.py) chỉ tạo và dọn cụm PostgreSQL 16.4 tạm với dữ liệu giả lập. DB local đang dùng và Neon không cần chạy lại migration. Bản `b930d98` dùng 14 migration (JAR `eb4162fc`). Nhánh `dev` tại `c4a0944` dùng lại JAR `007bf3bc` của `a523a90` vì `src/main` và `pom.xml` không đổi.

<details>
<summary>Đổi cấu hình, chuyển phiên bản, sao lưu và phục hồi</summary>

| Tình huống | Kết quả |
|---|---|
| Thay đổi cấu hình | Đổi `booking.hold-minutes` từ 10 lên 15. Vé đã giữ vẫn có hạn 10 phút. Chỉ đổi cổng SMTP từ Mailpit sang aiosmtpd, đăng ký và xác minh OTP thành công trên cả hai. |
| [Chuyển phiên bản và quay lui](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) | Dừng API và worker trước khi sao lưu. Tạo DB mới bằng Flyway của bản đích, chỉ chuyển dữ liệu nghiệp vụ và audit. V1–V14 → V1–V5 mất 39,75 giây, chiều ngược lại mất 38,72 giây, tính tới khi kiểm tra lại API, email và hoàn tiền. |
| Dữ liệu và hợp đồng | Khớp dữ liệu của 15 bảng và trạng thái 10 sequence ở cả hai chiều, gồm các giao dịch mới sau khi chuyển sang V5. `paths` và `components` của OpenAPI trùng nhau. Đăng nhập, tìm chuyến, gửi lại cùng khóa đặt vé và ghi mới sau quay lui đều thành công. |
| Worker và vé | Mỗi chiều có một thư hủy chuyến đang chờ. Worker đích gửi đúng mã vé tới đúng người nhận, hàng đợi còn 0 tác vụ chưa hoàn tất. Đối soát ghế, số tiền và trạng thái hoàn tiền thành công. |
| Bản sao lưu | Mã hóa bản `pg_dump` bằng Fernet, giữ khóa riêng trong tiến trình kiểm thử. Role ứng dụng không đọc được bản sao. Role khôi phục chỉ đọc được bản mã. Sai khóa hoặc bản sao bị cắt đều bị từ chối. |
| Quyền audit sau phục hồi | Role ứng dụng đọc được nhưng bị từ chối `UPDATE`, `DELETE`, `TRUNCATE`. API trả 401 cho GUEST, 403 cho USER và 200 cho ADMIN. |

**Giới hạn** · Hai bản có cùng mã Java. Flyway từ chối chạy JAR cũ trực tiếp trên DB mới vì checksum khác. Kết quả chỉ áp dụng cho hai lịch sử migration đã thử. Kho sao lưu và hai máy chủ SMTP đều chạy local. Chưa đo RPO/RTO, quyền truy cập bản sao trên Neon hoặc khả năng gửi thư thực tế.

</details>

### Tính toàn vẹn của nhật ký kiểm toán

| Tình huống | Kết quả |
|---|---|
| Ghi nhật ký | PostgreSQL nhận `auth.login`, `auth.logout`, `trip.cancelled` và `booking.refunded`. |
| [Quyền trên bảng](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](../src/test/java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](../src/test/java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

### Đối chiếu Java với schema

[Quyền sở hữu bảng](04-database-design.md#41-tổng-quan) và [bảng ánh xạ thành phần logic](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) xác định module xử lý từng lỗi. Bảng sau liên kết các rủi ro với mã nguồn và [kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/).

<details>
<summary>M1–M7 · Đối chiếu ràng buộc trong Java và PostgreSQL</summary>

| Mã | Tình huống | Cách xử lý và bằng chứng |
|---|---|---|
| M1 | Hai giao dịch cùng lưu lịch chồng lấn có thể vượt qua bước kiểm tra trước khi lưu. | `TripRepositoryAdapter` nhận diện `trips_vehicle_schedule_no_overlap` và ném `TripConflictException`. `AdminManagementIntegrationTest.databaseOverlapGuardIsReportedAsATripConflict` gọi trực tiếp repository để kiểm tra ràng buộc GiST. |
| M2 | Lỗi CHECK hoặc FK từng bị báo nhầm là trùng dữ liệu. | Chỉ chuyển lỗi của đúng khóa duy nhất thành lỗi trùng. `OperatorManagementIntegrationTest` và `LocationManagementIntegrationTest` kiểm tra các vi phạm CHECK. |
| M3 | Hủy một vé `HELD` có thể để lại thời hạn giữ chỗ. | `SpringDataBookingRepository.updateStatus` xóa `hold_expires_at` khi hủy. `TripBookingIntegrationTest.cancellingAHoldClearsItsExpiry` đọc lại cả hai cột từ DB. |
| M4 | Giờ tạo nhà xe và phương tiện phụ thuộc múi giờ JVM. | PostgreSQL đặt `created_at` bằng giá trị mặc định trong phiên `Asia/Ho_Chi_Minh`. Hibernate đọc lại bằng `@Generated`. Hai bài kiểm thử tạo nhà xe và xe so sánh với `LOCALTIMESTAMP`. |
| M5 | Độ dài mặc định của JPA khác DDL. | `BookingEntity` khai báo độ dài mã vé 30, họ tên 100, điện thoại 20 và trạng thái 30. `TripEntity.status` dài 30. |
| M6 | Tổng tiền phải bằng đơn giá nhân số lượng. | `unit_price` dùng `NUMERIC(12,2)`, `total_amount` dùng `NUMERIC(22,2)`. Java dùng `BigDecimal`. V3 kiểm tra đẳng thức bằng `ck_bookings_amount`. |
| M7 | Thông báo hủy chuyến. | Workflows chuyển `NotificationRequest` cho Notification. Worker chỉ đọc `notification_jobs`. |

</details>

<details>
<summary>Phân loại lỗi PostgreSQL</summary>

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

| Phép đo | Điểm kết thúc và phạm vi |
|---|---|
| [So sánh theo cặp S1–S4](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) | Đặt vé đến `CONFIRMED`. Hai phiên bản chạy cùng lịch tải, mỗi lượt dùng DB riêng và một JVM. |
| [Tải cố định S1](#tải-cố-định-trên-phase-2) và [tranh ghế S2](#giữ-ghế-trên-chuyến-thường-asr-02) | Giữ ghế đến `HELD` trên Phase 2. Dùng kết quả này để đánh giá SLO giữ ghế. |
| [S5–S7](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) và [S8](#s8--khả-năng-mở-rộng) | Đo độ bền, ngưỡng tải, phục hồi và khả năng mở rộng của Phase 2 trên cấu hình Kaggle đã thử. |

**Cách đọc số liệu.** P95 là phân vị thứ 95 của độ trễ trong một lượt. Mean ± Std biểu thị trung bình và độ lệch chuẩn mẫu giữa các lượt hợp lệ cùng điều kiện. VU là người dùng ảo.

<details>
<summary>Quy trình kiểm tải và 6 tài liệu tham chiếu</summary>

**[Nguồn tham chiếu kiểm tải](../load-tests/ACCEPTANCE.md#1-tổng-quan)**

- **Quy trình và thiết kế** · [ISO/IEC/IEEE 29119-2:2021](https://www.iso.org/standard/79428.html) · [ISO/IEC/IEEE 29119-3:2021](https://www.iso.org/standard/79429.html) · [ISTQB CT-PT v1.0](https://istqb.org/wp-content/uploads/2024/11/ISTQB-CT-PT_Syllabus_v1.0_2018.pdf#page=33)
- **Đo lường và so sánh** · [ISO/IEC 25010:2023](https://www.iso.org/standard/78176.html) · [ISO/IEC 25023:2016](https://www.iso.org/standard/35747.html) · [ISO/IEC 14756:1999](https://www.iso.org/standard/25492.html)

</details>

### Đối chiếu hiệu năng Phase 1 và Phase 2

Kaggle CPU · `97886a6` → `370ee33` · [50/60 cặp hợp lệ](../load-tests/results/kaggle-370ee33/pairs.csv) · [140/140 lượt đối soát DB đạt](../load-tests/results/kaggle-370ee33/reconciliation.csv).

Mỗi mức có 10 vòng. Mức giảm P95 được tính cho từng cặp rồi lấy trung bình. Giá trị âm cho biết Phase 2 chậm hơn. Các vòng cùng cấu hình dùng chung phiên CPU.

| Kịch bản | Thao tác | P95 Phase 1 (ms) | P95 Phase 2 (ms) | Giảm theo cặp (%) |
|---|---|---:|---:|---:|
| S1 Normal | Tìm chuyến | 13,01 ± 0,39 | 5,07 ± 0,06 | 61,0 ± 1,2 |
| S1 Normal | Chi tiết chuyến | 4,38 ± 0,18 | 4,78 ± 0,07 | -9,1 ± 4,1 |
| S1 Normal | Đặt vé | 23,51 ± 1,41 | 26,06 ± 1,31 | -11,1 ± 7,9 |
| S1 High | Tìm chuyến | 15,65 ± 0,91 | 3,84 ± 0,15 | 75,4 ± 1,4 |
| S1 High | Chi tiết chuyến | 5,73 ± 0,72 | 3,50 ± 0,13 | 38,1 ± 6,6 |
| S1 High | Đặt vé | 27,64 ± 3,37 | 20,99 ± 1,16 | 23,2 ± 8,9 |
| S1 Peak | Đặt vé | Dừng sớm | 25,80 ± 2,43 | Thiếu đối chứng |
| S2 Hotspot | Đặt vé chuyến thường khi tranh ghế | 2.670,66 ± 118,89 | 416,48 ± 53,42 | 84,4 ± 2,3 |
| S2 Hotspot | Đặt vé chuyến nóng | 2.254,20 ± 62,66 | 919,66 ± 58,08 | 59,2 ± 2,9 |
| S3 Mixed | Tìm chuyến | 21,52 ± 4,17 | 4,90 ± 0,49 | 76,8 ± 2,6 |
| S3 Mixed | Đặt vé | 36,13 ± 8,45 | 26,31 ± 3,26 | 25,2 ± 11,4 |
| S4 High | Toàn hành trình USER | 377,49 ± 46,08 | 232,35 ± 16,41 | 37,5 ± 10,1 |

- **Normal** · P95 xem chi tiết tăng 0,40 ms, đặt vé tăng 2,55 ms. Phép đo toàn hệ thống chưa tách được nguyên nhân.
- **Peak** · Phase 1 dừng sau 4.546–7.753 thao tác. Phase 2 hoàn tất 61.200/61.200 mỗi vòng. Cả 10 cặp bị loại khỏi so sánh.

<details>
<summary>Đối soát S2–S4 và dữ liệu từng cặp đo</summary>

- **S2 Hotspot** · Mỗi vòng, mỗi phiên bản bán đủ 40 ghế, ghi nhận 120 kết quả hết ghế và phục vụ 20/20 yêu cầu chuyến thường.
- **S3 Mixed** · [Đọc ngay sau xác nhận](../load-tests/results/kaggle-370ee33/s3-freshness.csv) trên mỗi phiên bản có 12.000 lượt tìm chuyến và 12.000 lượt xem chi tiết, 0 phản hồi cũ, 0 lỗi kiểm tra. P95 từ lúc nhận xác nhận đến phản hồi mới đầu tiên qua 10 vòng giảm từ **23,66 ± 4,27 xuống 4,57 ± 0,56 ms** khi tìm chuyến và từ **8,78 ± 1,89 xuống 4,01 ± 0,46 ms** khi xem chi tiết. Số đo gồm cả thời gian gọi API.
- **S4 High** · Mỗi phiên bản hoàn tất 1.000/1.000 hành trình, 100 mỗi vòng.

[So sánh theo cặp](../load-tests/phase-comparison/README.md) gồm 120 lượt chính và 20 lượt đối chứng chuyến thường khi đối soát dữ liệu.

[Thống kê](../load-tests/results/kaggle-370ee33/statistics.csv) · [Từng cặp P95](../load-tests/results/kaggle-370ee33/rounds.csv) · [Cửa sổ đo](../load-tests/results/kaggle-370ee33/windows.csv) · [Peak và hành trình Phase 2](../load-tests/results/kaggle-370ee33/phase2.csv) · [Baseline Locust riêng](../load-tests/phase1-baseline/README.md)

</details>

### Tải cố định trên Phase 2

[`fixed` đạt 12/12 lượt](../load-tests/results/kaggle-370ee33/fixed.csv) gồm 9 lượt S1 và 3 cặp S2. Đo đến `HELD`. S1 báo Mean ± Std của P95 qua ba vòng, mỗi vòng đo 120 giây sau 30 giây làm nóng.

| S1 | Lượt đọc/s | Lượt giữ ghế/s | P95 tìm chuyến (ms) | P95 giữ ghế (ms) |
|---|---:|---:|---:|---:|
| Normal | 50 | 1 | 5,14 ± 0,13 | 16,03 ± 1,37 |
| High | 200 | 10 | 4,34 ± 0,13 | 12,87 ± 0,55 |
| Peak | 500 | 10 | 5,55 ± 0,16 | 17,52 ± 0,45 |

### Giữ ghế trên chuyến thường (ASR-02)

**S2 đạt 3/3 cặp.** Sau 30 giây tải Normal, mỗi nhóm thường giữ đủ 20/20 ghế. Khi thêm 160 yêu cầu tranh 40 ghế trên một chuyến nóng, P95 chuyến thường vẫn dưới SLO 500 ms.

| P95 giữ ghế (ms) | Mean ± Std (n = 3) | Cao nhất |
|---|---:|---:|
| Chạy riêng | 14,23 ± 0,81 | 14,91 |
| Khi có tranh ghế trên chuyến nóng | 220,45 ± 148,16 | 391,49 |

### Kiểm chứng quyết định kiến trúc

[6/6 cặp đối chứng](../load-tests/results/kaggle-370ee33/adr.csv) trên cùng JAR Phase 2 ở High. Mỗi thử nghiệm dùng ba cặp.

| Cơ chế | Kết quả | Giới hạn |
|---|---|---|
| Ghép dữ liệu và lưu đệm danh mục | TTL danh mục 0 → 30 giây. P95 tìm chuyến 7,14 ± 0,59 → 4,51 ± 0,24 ms. Mỗi vòng 90.173 → 32.693 lệnh SQL. | SQL tính toàn DB. Chưa đo riêng tác động của việc ghép dữ liệu chuyến qua hợp đồng module. |
| Xác thực hai giai đoạn | Thêm 2 đăng nhập/s. Thành công 720/720, P95 146,67 ± 5,91 ms. | Hạn mức IP 150 lượt/phút. Cả hai cấu hình dùng xác thực hai giai đoạn. |
| Tồn ghế và kiểm soát đồng thời | S2 bán đúng sức chứa, giữ ghế chuyến thường đạt SLO. | Chưa tách tác động của kiểm soát tiếp nhận và thu hồi ghế. |

### S5–S7 · Tải dài, ngưỡng tải và phục hồi

Phase 2 `370ee33` trên Kaggle CPU, một JVM. S5 và S7 lấy 264 VU làm mốc tính tải. Phiên gốc thiếu ba phản hồi S7 nên vẫn mang trạng thái `FAIL_OR_INCOMPLETE`. Bảng dưới dùng ba lượt xác nhận S7 độc lập.

| Kịch bản | Kết quả | Kết luận |
|---|---|---|
| [S5 · Soak](../load-tests/results/kaggle-370ee33/s5-soak.csv) | 171 VU trong 60 phút, 1.770.993 yêu cầu. P95 đọc/ghi 28/34 ms. | 0 lỗi ngoài dự kiến, đối soát khớp 309.945 booking. |
| [S6 · Capacity](../load-tests/results/kaggle-370ee33/s6-capacity.csv) | 264 VU đạt 3/3, 277 VU vượt SLO 3/3. | Khoảng rộng 4,92%, RSD thông lượng cận dưới 2,65%. |
| S7 · Spike | 52 → 528 → 52 VU. Phục hồi lần lượt 7, 9 và 9 giây. | [Xác nhận trực tiếp 3/3](../load-tests/results/kaggle-370ee33/s7-confirmation.csv). Đối soát đủ 227.822 request và 54.186 booking, gồm cả booking khi làm nóng. |

**Ở đỉnh 528 VU, P95 đọc vượt ngưỡng 300 ms trong cả ba lượt S7.** Tiêu chí phục hồi được chấm riêng từ lúc bắt đầu hạ tải. Sau khi trở về 52 VU, P95 đọc đạt 9,00 ± 1,00 ms và P95 ghi đạt 13,67 ± 2,08 ms.

<details>
<summary>S5 · So sánh tài nguyên trong 10 phút đầu và 10 phút cuối</summary>

| [Trung bình theo cửa sổ](../load-tests/results/kaggle-370ee33/s5-resources.csv) | 10 phút đầu | 10 phút cuối |
|---|---:|---:|
| CPU Java (% một lõi) | 81,65 | 74,63 |
| RSS Java (MiB) | 608,07 | 612,91 |
| Số phiên PostgreSQL đang hoạt động có sự kiện chờ | 1,14 | 1,14 |

RSS tăng 4,84 MiB (+0,8%). Không thấy phiên bị chặn trong 118 mẫu DB mỗi cửa sổ. Một lượt Soak chỉ phản ánh 60 phút quan sát.

</details>

<details>
<summary>S6 · Thông lượng và độ trễ tại 264, 277, 305 và 336 VU</summary>

| VU | Loại phép đo | Request thành công/s | P95 đọc (ms) | P95 ghi (ms) | Đạt SLO |
|---:|---|---:|---:|---:|---:|
| 264 | Xác nhận | 658,12 ± 17,44 | 239,33 ± 30,66 | 120,67 ± 10,41 | 3/3 |
| 277 | Xác nhận | 649,38 ± 19,93 | 339,67 ± 42,85 | 147,00 ± 14,42 | 0/3 |
| 305 | Quá tải | 634,67 | 449 | 182 | 0/1 |
| 336 | Quá tải | 622,73 | 587 | 230 | 0/1 |

- **Giới hạn** · Khi tăng tải vượt 264 VU, thông lượng trung bình giảm và độ trễ đọc tăng. Ở một lượt 277 VU, P95 đọc chung là 292 ms nhưng tìm chuyến có lọc đạt 318 ms, vượt SLO 300 ms.
- **Toàn vẹn** · Cả tám lượt trên đều khớp DB, 0 lỗi ngoài dự kiến và 0 yêu cầu bị từ chối. CSV lưu cả các bước thăm dò quá tải và xác nhận trước đó. Chỉ dùng `final_confirmation=true` để tính Mean ± Std cho hai đầu khoảng cuối.

</details>

<details>
<summary>S7 · Phân biệt thời gian hạ tải, thời gian phục hồi và độ trễ sau đỉnh</summary>

Ba phiên Kaggle độc lập dùng cùng JAR, mốc S6 và tiêu chí đã chốt trước khi chạy. [Chấm lại từ nhật ký](../load-tests/scripts/rescore_spike.py) khớp cả ba kết quả trực tiếp. Không có lỗi, timeout hay request chưa kết thúc. Hậu kiểm API đạt 5/5 mỗi lượt.

| Chỉ số | Lượt 1 | Lượt 2 | Lượt 3 | Mean ± Std |
|---|---:|---:|---:|---:|
| P95 đọc tại đỉnh (ms) | 565 | 1.029 | 754 | 782,67 ± 233,32 |
| Thời gian hạ tải (s) | 10,46 | 9,87 | 9,58 | 9,97 ± 0,45 |
| Thời gian phục hồi (s) | 7 | 9 | 9 | **8,33 ± 1,15** |
| P95 đọc sau khi về 52 VU (ms) | 8 | 10 | 9 | **9,00 ± 1,00** |
| P95 ghi sau khi về 52 VU (ms) | 12 | 16 | 13 | **13,67 ± 2,08** |
| P95 đọc cả 120 giây, gồm hạ tải (ms) | 215 | 358 | 350 | 307,67 ± 80,35 |

- **Tại đỉnh** · P95 đọc vượt 300 ms ở cả ba lượt. Trạng thái chung của giai đoạn phát tải là `SLO_BREACH`. Kết quả S7 xác nhận khả năng phục hồi, chưa chứng minh hệ thống duy trì SLO ở 528 VU.
- **Phục hồi** · Tính từ lúc bắt đầu hạ tải đến hết 5 giây liên tiếp đạt SLO, giới hạn 30 giây. Độ trễ có thể trở lại ngưỡng trước khi số VU giảm về 52. Chấm riêng 50.380 request ở mức nền sau đỉnh.
- **Đối chiếu** · [Ba lượt chấm hồi cứu](../load-tests/results/s7-370ee33-reassessment.csv) trước đây phục hồi trong 9–10 giây. Giữ riêng dữ liệu này, không đưa vào thống kê xác nhận.

</details>

### S8 · Khả năng mở rộng

**[Phiên đầy đủ](../load-tests/results/kaggle-370ee33/s8-full.csv) · 23/24 lượt đạt** trên Phase 2 `370ee33`. User 9/9, Transaction 8/9, Data 9/9. Transaction và Data dùng chung ba lượt ở 10 giữ ghế/s với 100.000 vé. Mỗi lượt chạy trên một JVM mới.

| Trục · thao tác | Mức | Đạt | P95 (ms) | Thông lượng | P99 tối đa (ms) | 503 trước đo |
|---|---|---:|---:|---:|---:|---:|
| User · đọc / ghi | 50 VU | 3/3 | 10,00 ± 1,00 / 13,67 ± 0,58 | 146,19 ± 0,14 | 41,00 | 0 |
| User · đọc / ghi | 100 VU | 3/3 | 12,67 ± 1,53 / 18,33 ± 1,53 | 292,04 ± 1,58 | 62,00 | 0 |
| User · đọc / ghi | 200 VU | 3/3 | 60,00 ± 28,00 / 65,33 ± 22,12 | 559,44 ± 13,67 | 217,00 | 26 |
| Transaction · giữ ghế | 5 giữ/s | 3/3 | 22,04 ± 3,29 | 5,00 ± 0,00 | 67,05 | 0 |
| Transaction · giữ ghế | 10 giữ/s | 3/3 | 19,83 ± 1,16 | 10,00 ± 0,00 | 59,28 | 0 |
| Transaction · giữ ghế | 20 giữ/s | 2/3 | Chỉ có 2 lượt hợp lệ | — | — | 104 |
| Data · lịch sử | 100 nghìn vé | 3/3 | 13,38 ± 0,46 | 10,00 ± 0,00 | 59,28 | 0 |
| Data · lịch sử | 1 triệu vé | 3/3 | 13,42 ± 0,98 | 10,00 ± 0,00 | 46,74 | 0 |
| Data · lịch sử | 5 triệu vé | 3/3 | 14,90 ± 2,55 | 10,00 ± 0,00 | 53,23 | 0 |

- **Thống kê** · Mean ± Std của ba lượt hợp lệ cùng mức. User đo request/s, hai trục còn lại đo lượt giữ ghế/s với 200 lượt đọc/s. P99 lấy giá trị cao nhất trong các thao tác và lượt cùng mức.
- **Khởi động** · 0 lỗi 500 và 130 lỗi 503 trước đo. Lượt 06 dừng sau 5,63 giây với 104 phản hồi 503 ở các API đọc. Hai lượt còn lại tại 20 giữ ghế/s có P95 giữ ghế 20,49 và 18,06 ms. Không gộp với phiên chạy riêng.

<details>
<summary>Phân tích 130 phản hồi HTTP 503 trước cửa sổ đo</summary>

| Lượt gốc | Phạm vi | HTTP 503 trước đo | Hết thời gian chờ hàng đợi đọc | Hết thời gian chờ kết nối DB khi xử lý HTTP |
|---|---|---:|---:|---:|
| 06 | 20 giữ ghế/s | 104 | 104 | 0 |
| 14 | 200 VU | 20 | 19 | 1 |
| 19 | 200 VU | 6 | 6 | 0 |

Bộ đếm Micrometer cộng dồn theo JVM. Tổng số lần hết thời gian chờ khớp số phản hồi 503, nhưng chưa có liên kết theo từng request. 23 lượt vào được cửa sổ đo đều không ghi nhận lỗi.

</details>

#### Transaction Scalability ở 20 lượt giữ ghế/s

**[Chạy riêng đạt 3/3](../load-tests/results/kaggle-370ee33/s8-transaction20.csv)** · Cùng JAR, 100.000 vé lịch sử. Mỗi JVM làm nóng 30 giây và đo 120 giây. Đủ 72.000/72.000 lượt đọc và 7.200/7.200 lượt giữ ghế, không lỗi trong cửa sổ đo. Đối soát dữ liệu khớp cả ba lượt.

<details>
<summary>P95 và thông lượng của 3 lượt xác nhận riêng</summary>

| Lượt | HTTP 500 / 503 trước đo | P95 cao nhất trong các API đọc (ms) | P95 giữ ghế (ms) | Giữ ghế/s |
|---|---:|---:|---:|---:|
| 1 | 0 / 0 | 37,06 | 18,64 | 20,00 |
| 2 | 0 / 0 | 34,84 | 17,18 | 20,00 |
| 3 | 0 / 0 | 33,19 | 16,09 | 20,00 |
| Mean ± Std | — | 35,03 ± 1,94 | 17,30 ± 1,28 | 20,00 ± 0,00 |

</details>

[Chấm lại từ ZIP](../load-tests/scripts/evaluate_s8.py) · [SHA-256 và mã thoát](../load-tests/results/kaggle-370ee33/receipts.csv). Phiên riêng xác nhận mức 20 giữ ghế/s, không thay thế lượt 06. Phiên đầy đủ vẫn là **23/24**, chưa đạt `SCALABILITY_PASS`. Ba lần khởi động thành công chưa chứng minh đã loại bỏ lỗi 503.

#### User Scalability ở 200 VU

| Lượt | HTTP 500 / 503 trước đo | P95 đọc (ms) | P95 ghi (ms) | Request thành công/s | Lỗi khi đo |
|---|---:|---:|---:|---:|---:|
| 3 | 0 / 0 | 32 | 42 | 573,70 | 0 |
| 14 | 0 / 20 | 88 | 86 | 546,45 | 0 |
| 19 | 0 / 6 | 60 | 68 | 558,16 | 0 |

<details>
<summary>Lịch sử S8 trên các JAR trước đây, tách riêng khỏi kết quả của 370ee33</summary>

| JAR | Phạm vi và kết quả |
|---|---|
| [`007bf3bc`](../load-tests/results/kaggle-s8-007bf3bc-evaluation.csv) | Phiên trước đạt 24/24, 1 phản hồi 503 trước đo. |
| [`1586bcf4`](../load-tests/results/kaggle-s8-1586bcf4-user-200.csv) | Chỉ 200 VU, 3/3 đạt. Trung vị P95 đọc/ghi 28/35 ms, 4 lỗi 503 trước đo. |
| [Ban đầu](../load-tests/results/kaggle-1d9940a/scalability.csv) | Đạt 34/48 lượt theo cách chấm gốc. Tại 200 VU, P95 đọc cao nhất 685 ms. |
| [`58c295db`](../load-tests/results/kaggle-s8-58c295db.csv) | Tối ưu truy vấn và làm nóng. Đạt 48/48, còn 50 phản hồi 503 trước đo ở 200 VU. |
| [`9e29318b`](../load-tests/results/kaggle-s8-9e29318b.csv) | Chia sẻ truy vấn trùng. [48/48 lượt đạt](../load-tests/results/kaggle-s8-9e29318b-evaluation.csv), 0 lỗi khi đo. Trước đo có 2 phản hồi 500 và 1 phản hồi 503. |
| [`d9549ecd`](../load-tests/results/kaggle-s8-d9549ecd.csv) | 47/48 theo cách chấm gốc, [48/48 theo SLO](../load-tests/results/kaggle-s8-d9549ecd-evaluation.csv). Có 71 lỗi 503 trước đo và 4 khi đo. Lượt 11 phiên A đạt 199,967/200 lượt đọc/s, tỷ lệ lỗi cao nhất theo thao tác 0,0417%. |
| [`a59ca155`](../load-tests/results/kaggle-s8-a59ca155-evaluation.csv) | Bản kết hợp đạt 24/24, 0 lỗi khi đo. [Trước đo](../load-tests/results/kaggle-s8-a59ca155-diagnostics.csv) ở 200 VU có 1 phản hồi 500 và 17 phản hồi 503. |

[Trung vị theo mức tải](../load-tests/results/kaggle-s8-a59ca155-comparison.csv) · Các phiên độc lập, chưa tách được ảnh hưởng của CPU và thay đổi mã nguồn.

| Chỉ số | `9e29318b` · 2 phiên | `a59ca155` · 1 phiên |
|---|---:|---:|
| Thông lượng thành công ở 200 VU | 579,23 request/s | 566,21 request/s |
| P95 đọc / ghi ở 200 VU | 23 / 29,5 ms | 42 / 52 ms |
| P95 giữ ghế ở 20 lượt/s | 16,33 ms | 20,05 ms |
| P95 lịch sử với 5 triệu vé | 11,18 ms | 13,30 ms |

[Quy tắc chấm S8](../load-tests/ACCEPTANCE.md#s8--scalability-testing) · [Công cụ và dữ liệu từng phiên](../load-tests/README.md#kết-quả-kaggle)

</details>

### Đối chiếu kiểm tra Kaggle và local

Nhóm kiểm tra nghiệp vụ, đồng thời và lỗi giả lập được chấm riêng với các cặp đo hiệu năng.

| Môi trường | Kết quả | Phạm vi |
|---|---|---|
| Kaggle · bộ cũ | `acceptance` 15/18, `two` 15/18, `reference` 14/18 | Cả ba phiên trả mã 2. Giữ nguyên kết quả gốc. |
| Local · bộ mới | [20/20 ca](../load-tests/ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập), 44/44 thao tác API | Đối soát DB sau từng ca. Chưa có kết quả chạy lại trọn bộ 20 ca này trên Kaggle. |

<details>
<summary>Bốn khác biệt giữa hai bộ kiểm tra</summary>

- Môi trường cô lập, một JVM Java 21 với `-XX:TieredStopAtLevel=1` để rút ngắn thời gian khởi động, PostgreSQL 16 và Mailpit 1.32.0.
- JAR local có SHA-256 `898536ab13082e9316d35b5a9d82ed20601242681996a91afbcb41da523b4c3c`. Dùng cấu hình `acceptance` với 10.000 người dùng, 50.000 chuyến và 100 vòng tranh ghế.

| Kiểm tra | Kết quả Kaggle với bộ cũ | Kết quả local với bộ mới |
|---|---|---|
| Hủy vé | `concurrency.cancel` kỳ vọng 10 lần `200`. Lượt đầu có 2 lần `200` và 8 lần `503`. | [Hủy lặp](#đặt-vé-và-quản-lý-chuyến) trả cùng vé. Khi giữ đủ hai suất, 8 yêu cầu vượt hạn mức nhận `503`. Sau khi thử lại, số ghế khớp. |
| Gửi lại OTP | `concurrency.otp` kỳ vọng `202` và `429`, thực tế cùng trả `202`. | Hai phản hồi `202` đúng [hợp đồng](05-api-design.md#531-authentication). Mỗi tài khoản có một thư, mã dùng được một lần. |
| Thử lại sau timeout | `fault.timeout_retry` nhận `503` trước hạn đọc 400 ms của client. | [Chờ khóa DB](#đặt-vé-và-quản-lý-chuyến) trả `503` và không ghi vé. Khi mất phản hồi sau `201`, thử lại nhận đúng vé đã ghi. |
| Phục hồi sau chờ khóa | `fault.db_lock_wait_recovery` trượt riêng ở phiên `reference`. | Quan sát được 2 giao dịch chờ khóa. Trong 50 yêu cầu, 48 nhận `503` và 2 nhận `201`. Tồn ghế khớp. S7 đo riêng phục hồi sau quá tải. |

</details>

## 8.5. Đối chiếu tiêu chuẩn

Nhóm tự đánh giá **54 tiêu chí** theo các tiêu chuẩn và hướng dẫn dưới đây. Phạm vi này rộng hơn [30 tiêu chí nghiệm thu ASR](#ma-trận-nghiệm-thu). Kết quả tự đánh giá không thay thế chứng nhận độc lập.

| Tiêu chuẩn | Đáp ứng | Đáp ứng một phần | Không áp dụng |
|---|---:|---:|---:|
| [ISO/IEC 25010:2023](#851-isoiec-250102023) | 7 | 1 | 1 |
| [OWASP API Security Top 10 (2023)](#852-owasp-api-security-top-10-2023) | 7 | 1 | 2 |
| [OWASP ASVS v4.0.3 (Levels 1–2)](#853-owasp-asvs-v403-levels-12) | 12 | 1 | 1 |
| [NIST SP 800-63B](#854-nist-sp-800-63b) | 8 | 1 | 0 |
| [RFC 7519, RFC 8725, RFC 6238 & RFC 9110](#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) | 7 | 0 | 1 |
| [ISTQB CT-PT & ISO/IEC 25023](#856-istqb-ct-pt--isoiec-25023) | 4 | 0 | 0 |
| **Tổng** | 45 | 4 | 5 |

<details>
<summary>Nguồn tiêu chuẩn và đặc tả</summary>

- [Nguồn tham chiếu kiểm tải (ISO và ISTQB)](#84-đánh-giá-hiệu-năng)
- [OWASP API Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x00-header/)
- [OWASP ASVS v4.0.3 (L1–L2)](https://owasp.org/www-project-application-security-verification-standard/)
- [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html)
- [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519)
- [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725)
- [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238)
- [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110)
- [OpenAPI 3](https://spec.openapis.org/oas/latest.html)

</details>

### 8.5.1. ISO/IEC 25010:2023

<details>
<summary>Hiệu năng còn giới hạn ở S8 · Xem 9 tiêu chí</summary>

| Đặc tính | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Phù hợp chức năng | Đáp ứng | Kiểm thử tích hợp, kiểm thử HTTP và SMTP chạy thật, kiểm thử giao diện trên trình duyệt. Xem [kiểm thử tự động](#ci-trên-nhánh-dev) và [kiểm chứng nghiệp vụ](#82-nghiệp-vụ-và-tính-nhất-quán). |
| Hiệu quả hiệu năng | Đáp ứng một phần | [Tải cố định](#tải-cố-định-trên-phase-2) đạt 12/12 lượt, gồm [3/3 cặp tranh ghế](#giữ-ghế-trên-chuyến-thường-asr-02). [S8](#s8--khả-năng-mở-rộng) trên `370ee33` đạt 23/24, chạy riêng 20 giữ ghế/s đạt 3/3. [S6](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) xác nhận 264–277 VU trên Kaggle. |
| Tương thích | Đáp ứng | API REST/JSON có đặc tả OpenAPI 3 đầy đủ. Hệ thống chạy được bằng Docker Compose và trên Render. |
| Khả năng tương tác | Đáp ứng | Giao diện phủ các luồng tìm chuyến, giữ và quản lý vé, tài khoản, 2FA và quản trị. Tuân theo các yêu cầu WCAG 2.1 AA về điều hướng, nhãn và độ tương phản. |
| Độ tin cậy | Đáp ứng | Khóa chống gửi trùng, ràng buộc chống trùng lịch xe, hàng đợi thư ghi cùng giao dịch nghiệp vụ, vòng đời giữ chỗ và hoàn tiền. Đối soát không phát hiện lệch ghế hay doanh thu. |
| Bảo mật | Đáp ứng | Phiên ngắn hạn có thu hồi, 2FA bắt buộc cho quản trị, giới hạn số lần thử, nhật ký kiểm toán chỉ thêm. Chi tiết ở [chương 09](09-security-architecture.md). |
| Khả năng bảo trì | Đáp ứng | 9 module với ranh giới được kiểm tra tự động trong CI, migration theo module. |
| Tính linh hoạt | Đáp ứng | Cấu hình qua biến môi trường, bộ đếm giới hạn tần suất chạy trong bộ nhớ hoặc Redis, các cấu hình Compose mở rộng cho nhiều backend và HTTPS. |
| An toàn | Không áp dụng | Hệ thống bán vé không điều khiển thiết bị vật lý. |

</details>

### 8.5.2. OWASP API Security Top 10 (2023)

<details>
<summary>API4 còn thiếu bằng chứng về giới hạn tài nguyên · Xem 10 tiêu chí</summary>

| Rủi ro | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| API1: Phân quyền theo đối tượng | Đáp ứng | Vé của tài khoản khác trả `404` như vé không tồn tại, ở cả xem, xác nhận và hủy. |
| API2: Xác thực | Đáp ứng | Access token được đối chiếu với trạng thái tài khoản ở mỗi yêu cầu. Refresh token xoay vòng và thu hồi khi bị dùng lại. Giới hạn số lần thử. Đăng ký không tiết lộ email đã tồn tại. |
| API3: Phân quyền theo thuộc tính | Đáp ứng | Request từ chối trường lạ và enum dạng số. Không có API đổi vai trò. |
| API4: Tiêu thụ tài nguyên | Đáp ứng một phần | Phân trang tối đa 100 dòng, giới hạn tần suất xác thực và số yêu cầu đặt vé đồng thời. [Ngưỡng 1 MiB](#giới-hạn-thân-yêu-cầu-http) mới được xác minh qua Nginx local. |
| API5: Phân quyền theo chức năng | Đáp ứng | Mỗi route khai báo vai trò, route không khai báo bị từ chối; API quản trị cần ADMIN đã bật 2FA. Danh sách route được cố định bằng kiểm thử. |
| API6: Luồng nghiệp vụ nhạy cảm | Đáp ứng | Giới hạn tần suất cho đăng ký, đăng nhập và mã email. Tối đa 10 ghế mỗi tài khoản mỗi chuyến. |
| API7: SSRF | Không áp dụng | Không API nào nhận URL hay gọi ra ngoài theo dữ liệu người dùng. |
| API8: Cấu hình bảo mật | Đáp ứng | CORS chỉ nhận nguồn khai báo; Swagger tắt mặc định; Actuator chỉ lắng nghe nội bộ; CSP, các header bảo mật, TLS 1.2/1.3 và HSTS. Cơ sở dữ liệu và cổng quản trị chỉ mở trên loopback. |
| API9: Quản lý danh mục API | Đáp ứng | Đặc tả OpenAPI phủ đủ 44 thao tác và được kiểm thử đối chiếu với mã nguồn. |
| API10: Dùng API bên thứ ba | Không áp dụng | Hệ thống chỉ kết nối PostgreSQL, Redis và SMTP đã cấu hình. |

</details>

### 8.5.3. OWASP ASVS v4.0.3 (Levels 1–2)

<details>
<summary>V13 chưa xác minh giới hạn JSON trên API trực tiếp và Render · Xem 14 tiêu chí</summary>

| Nhóm yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| V1: Kiến trúc và mô hình mối đe dọa | Đáp ứng | Ranh giới module và quy tắc kiến trúc được kiểm tra trong CI. Mô hình mối đe dọa ở [chương 09](09-security-architecture.md). |
| V2: Xác thực | Đáp ứng | Mật khẩu băm bằng BCrypt. Thời gian phản hồi đăng nhập không phụ thuộc email có tồn tại. Mã email 8 số hạn 10 phút, tối đa 5 lần sai; ADMIN bắt buộc TOTP, khóa 1 giờ sau 5 lần sai. |
| V3: Quản lý phiên | Đáp ứng | Access token 15 phút. Phiên `USER` tối đa 7 ngày, phiên `ADMIN` tối đa 12 giờ và hết sau 30 phút không hoạt động. Đăng xuất, đổi hoặc đặt lại mật khẩu thu hồi mọi phiên. |
| V4: Kiểm soát truy cập | Đáp ứng | Mỗi yêu cầu kiểm tra trạng thái, vai trò và phiên bản phiên của tài khoản. Mặc định từ chối. Kiểm tra chủ vé. |
| V5: Kiểm tra đầu vào | Đáp ứng | Kiểm tra kiểu và giá trị ở lớp web, từ chối trường lạ, truy vấn SQL tham số hóa. |
| V6: Mật mã lưu trữ | Đáp ứng | Bộ sinh số ngẫu nhiên an toàn cho mã và token; HMAC cho mã email. Băm refresh token; AES-256-GCM cho secret TOTP và nội dung thư chờ gửi. |
| V7: Xử lý lỗi và ghi nhật ký | Đáp ứng | Sự kiện kiểm toán ghi cùng giao dịch nghiệp vụ. Nhật ký chỉ thêm, ứng dụng không sửa hay xóa được. Lần bị từ chối thường xuyên ghi vào log bảo mật kèm IP. |
| V8: Bảo vệ dữ liệu | Đáp ứng | Phản hồi xác thực không được cache. Dữ liệu nhạy cảm bị che khi ghi log. Lỗi cơ sở dữ liệu không lộ nội dung dòng. |
| V9: Truyền thông | Đáp ứng | TLS 1.2/1.3 với HSTS; SMTP bắt buộc STARTTLS ngoài môi trường phát triển. |
| V10: Mã độc và chuỗi cung ứng | Đáp ứng | Image nền ghim theo digest, cập nhật phụ thuộc tự động, CI quét lỗ hổng. Container chạy bằng user không phải root. |
| V11: Logic nghiệp vụ | Đáp ứng | Khóa chống gửi trùng, giữ ghế bằng một lệnh cập nhật có điều kiện, giới hạn đồng thời, chống trùng lịch xe, hết hạn giữ chỗ, vòng đời hoàn tiền. |
| V12: Tệp và tài nguyên | Không áp dụng | Không có tải lên hay phục vụ tệp của người dùng. |
| V13: API và dịch vụ web | Đáp ứng một phần | Có hợp đồng JSON, CORS, giới hạn tần suất và OpenAPI. Chưa xác minh [giới hạn thân yêu cầu JSON](#giới-hạn-thân-yêu-cầu-http) trên API trực tiếp và Render. |
| V14: Cấu hình | Đáp ứng | Swagger tắt mặc định, Actuator chỉ nội bộ. Ứng dụng không khởi động khi thiếu hoặc yếu khóa bí mật, thiếu tài khoản migration riêng hay CORS dùng ký tự đại diện. |

</details>

### 8.5.4. NIST SP 800-63B

<details>
<summary>Xác thực đa yếu tố cho ADMIN đáp ứng một phần · Xem 9 tiêu chí</summary>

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

<details>
<summary>Token, OTP và ngữ nghĩa HTTP · Xem 8 tiêu chí</summary>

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

<details>
<summary>Loại kiểm thử, SLO, phép đo và công cụ · Xem 4 tiêu chí</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Loại kiểm thử | Đáp ứng | [Kế hoạch kiểm thử hiệu năng](../load-tests/ACCEPTANCE.md#72-các-loại-kiểm-thử) phân biệt tải dự kiến, tranh ghế, khả năng mở rộng, ngưỡng tải, tải đột biến và tải dài. Smoke kiểm tra môi trường. Phục hồi được đo sau quá tải. |
| Mục tiêu độ trễ và lỗi | Đáp ứng | [ASR-03](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) đặt SLO nội bộ. [Cấu hình](../load-tests/config/acceptance.yaml) dùng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và lỗi ngoài dự kiến ≤ 0,1%. |
| Phép đo hiệu năng | Đáp ứng | [Quy tắc đo](../load-tests/ACCEPTANCE.md#78-chỉ-số-hiệu-năng) tách độ trễ, thông lượng, tài nguyên và năng lực phục vụ. [Kết quả so sánh theo cặp](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) chỉ áp dụng cho phiên bản và môi trường đã đo. |
| Kiểm tra bộ công cụ | Đáp ứng | [CI](../.github/workflows/ci.yml) chạy kiểm thử bộ phát tải. [Quy trình Kaggle](../load-tests/README.md#2-chạy-trên-kaggle) cần chạy riêng để đánh giá ứng dụng. |

</details>

## 8.6. Ma trận kiểm chứng ASR

### Ma trận nghiệm thu

**30/30 tiêu chí đạt trong phạm vi đo.** Mã `01.2` là tiêu chí thứ hai của ASR-01.

| Yêu cầu | Đạt | Phạm vi kiểm chứng |
|---|:---:|---|
| [`ASR-01`](02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch) · Toàn vẹn giao dịch | 4/4 | PostgreSQL khởi động lại với dữ liệu còn nguyên. Mất lưu trữ thuộc ASR-05. |
| [`ASR-02`](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) · Cô lập chuyến nóng | 2/2 | Một JVM sau 30 giây tải Normal. |
| [`ASR-03`](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) · Đáp ứng và mở rộng | 4/4 | S8 trên `370ee33` đạt 23/24 lượt. Mức 20 lượt giữ ghế/s đạt 3/3 trong phiên riêng. |
| [`ASR-04`](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) · Xác thực và truy cập | 4/4 | Phiên trên hai JVM và hạn mức Redis được kiểm tra riêng. |
| [`ASR-05`](02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi) · Chịu lỗi và phục hồi | 5/5 | Hai JVM dùng chung PostgreSQL trên một máy. Chưa đo chuyển hướng tự động qua bộ cân bằng tải. |
| [`ASR-06`](02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo) · Độ tin cậy của thông báo | 4/4 | Đến khi SMTP thử nghiệm nhận thư. |
| [`ASR-07`](02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp) · Thay đổi và tích hợp | 4/4 | Đổi cấu hình và SMTP, chuyển dữ liệu giữa hai lịch sử Flyway. |
| [`ASR-08`](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) · Kiểm toán và bảo vệ dữ liệu | 3/3 | Quyền audit và bản sao mã hóa trong môi trường thử nghiệm local. |

**Phạm vi AC-06** — S8 đo từng JVM. Các ca 04.3 và 05.4 dùng hai JVM để kiểm tra hiệu lực phiên và tính toàn vẹn giao dịch khi mất một instance. Chưa đo thông lượng khi tăng số instance.

<details>
<summary>Động lực thiết kế và quy tắc nghiệm thu</summary>

| [Động lực thiết kế](02-architecture-drivers.md#21-ba-động-lực-thiết-kế) | Bằng chứng chính | Giới hạn kết luận |
|---|---|---|
| Hotspot Booking | ASR-01, ASR-02 · Đối soát ghế và vé, đo độ trễ chuyến thường trong S2. | S2 đánh giá tranh chấp trên một chuyến sau khi làm nóng. |
| Peak Load Handling | ASR-03, ASR-05 · S1 đo tải cố định, S8 đo khả năng mở rộng, S7 đo phục hồi. | S7 vượt SLO đọc tại đỉnh, phục hồi trong 7–9 giây. S6 xác nhận 264–277 VU. |
| Architecture Evolution | ASR-07 · Kiểm tra ranh giới module và phạm vi thay đổi mã nguồn. | Kết quả chỉ áp dụng cho các thay đổi đã kiểm thử. |

[Security](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) được kiểm chứng qua ASR-04 và ASR-08. ASR-06 đánh giá riêng độ tin cậy của thông báo.

| Trạng thái tiêu chí | Quy tắc chấm |
|---|---|
| Đạt | Có phép kiểm chứng đúng điều kiện và kết quả đạt yêu cầu. |
| Không đạt | Đã chạy đúng điều kiện và quan sát thấy vi phạm. |
| Chưa kiểm chứng | Chưa đo, thiếu đối chứng cần thiết hoặc chưa đủ phạm vi. |
| Không áp dụng | Nằm ngoài phạm vi đã thống nhất. Phải ghi lý do và loại khỏi kết luận. |

**Kết luận theo ASR.** Tất cả tiêu chí áp dụng phải đạt để kết luận **Đạt trong phạm vi đo**. Một tiêu chí không đạt làm ASR không đạt. Nếu chỉ còn thiếu bằng chứng, kết luận **Một phần**. Không cộng điểm giữa các tiêu chí hoặc ghép kết quả nhiều JAR thành chứng nhận cho một bản phát hành.

</details>

<details>
<summary>ASR-01 đến ASR-03 · Giao dịch và hiệu năng</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 01.1 | Không bán vượt ghế hoặc tạo vé trùng. Vé, tồn ghế và khóa chống trùng cùng ghi hoặc cùng hoàn tác. | Đạt | [42/42 lượt đối soát](../load-tests/results/kaggle-370ee33/reconciliation.csv). [Chờ khóa và mất phản hồi](#đặt-vé-và-quản-lý-chuyến) cho hai kết quả khác nhau trước và sau commit. |
| 01.2 | Giữ giá và điều kiện hủy đã chốt. Hết hạn hoặc hủy chỉ trả ghế một lần. Từ chối xác nhận quá hạn kể cả khi worker chưa chạy. | Đạt | [TripBookingIntegrationTest](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) kiểm tra xác nhận, hủy lặp và tranh chấp với job hết hạn. |
| 01.3 | Hủy chuyến cập nhật vé, ghế và trạng thái hoàn tiền trong cùng giao dịch. | Đạt | [Quản lý chuyến](#đặt-vé-và-quản-lý-chuyến), [AdminManagementIntegrationTest](../src/test/java/com/example/busbooking/integration/AdminManagementIntegrationTest.java) và [hoàn tác khi ghi thông báo lỗi](#kiểm-thử-phục-hồi-và-phiên-local). |
| 01.4 | Khởi động lại API hoặc PostgreSQL vẫn giữ vé đã xác nhận. Thử lại trong 24 giờ trả vé cũ. | Đạt | [Thử nghiệm phục hồi local](#kiểm-thử-phục-hồi-và-phiên-local) đối soát mã vé, chủ vé, giá, số ghế và khóa trước và sau mỗi lần khởi động lại. |
| 02.1 | Cả 3 cặp giữ đủ 20/20 ghế thường ở từng nhóm, P95 đến HELD ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1%. | Đạt | [S2](#giữ-ghế-trên-chuyến-thường-asr-02) có P95 cao nhất 391,49 ms khi thêm 160 yêu cầu tranh 40 ghế. |
| 02.2 | Phân biệt hết ghế với quá tải tạm thời, cho phép thử lại và đối soát tồn ghế. | Đạt | [S2 theo cặp](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) bán đủ 40 ghế, 120 kết quả hết ghế. [Từ chối tạm thời](#đặt-vé-và-quản-lý-chuyến) trả 503 và Retry-After. |
| 03.1 | P95 tìm chuyến, chi tiết và địa điểm ≤ 300 ms, giữ ghế thường ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1% từng thao tác. | Đạt | [Tải cố định](#tải-cố-định-trên-phase-2) đạt 12/12 lượt S1 và S2. |
| 03.2 | P95 đăng nhập, xác nhận và hủy ≤ 500 ms, lỗi ngoài dự kiến ≤ 0,1% từng thao tác. | Đạt | [720/720 đăng nhập](#kiểm-chứng-quyết-định-kiến-trúc). [S4 High](../load-tests/results/kaggle-370ee33/phase2.csv) hoàn tất 1.000/1.000 hành trình, P95 cao nhất trong 10 vòng khi xác nhận 13,09 ms, khi hủy 15,19 ms. |
| 03.3 | Đọc lại đúng vé, lịch sử và tồn ghế sau xác nhận hoặc hủy. | Đạt | [S3 và S4](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) không ghi nhận mẫu sai trong phạm vi đo. |
| 03.4 | Kiểm tra tải thực phát và SLO theo User, Transaction và Data trên cùng bản. | Đạt | [S8](#s8--khả-năng-mở-rộng) đạt 23/24. [Phiên riêng](#transaction-scalability-ở-20-lượt-giữ-ghếs) đạt 3/3 cùng JAR, đủ tải và đối soát khớp. Lỗi khởi động được báo riêng. |

</details>

<details>
<summary>ASR-04 đến ASR-06 · Xác thực, phục hồi và thông báo</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 04.1 | Chặn truy cập sai vai trò, sai chủ vé và ADMIN chưa bật 2FA. Phiên cũ mất hiệu lực sau khôi phục 2FA. | Đạt | [Phân quyền và thiết lập ADMIN](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị), [ma trận API](05-api-design.md#ma-trận-quyền-tổng-quát) và kiểm thử quyền trên từng vé. |
| 04.2 | OTP chỉ dùng một lần. Không dùng lại refresh token đã xoay. Kiểm tra CSRF khi dùng cookie. | Đạt | [OTP đồng thời](#email-xác-thực-và-giới-hạn-tần-suất), [hợp đồng phiên](#hợp-đồng-openapi-của-luồng-xác-thực) và ca dùng lại token trên hai JVM. |
| 04.3 | Đăng xuất, đổi hoặc đặt lại mật khẩu và thu hồi quyền ADMIN vô hiệu hóa phiên cũ trên cả hai instance. | Đạt | [Kiểm thử hai JVM](#kiểm-thử-phục-hồi-và-phiên-local) kiểm tra cả access token và refresh cookie. |
| 04.4 | Dùng chung hạn mức xác thực khi chạy nhiều instance. | Đạt | [Hai backend dùng Redis](#email-xác-thực-và-giới-hạn-tần-suất) trả 429 ở lần thứ ba với hạn mức 2. Bằng chứng từ lần đo trước, chưa bao phủ Redis đầy bộ nhớ. |
| 05.1 | Khi không xác minh được tồn ghế, không bán vé. Đối soát trước khi thử đặt lại. | Đạt | [Dừng DB và ngắt kết nối giữa giao dịch](#kiểm-thử-phục-hồi-và-phiên-local) cho 13/13 phản hồi 503 kèm `Retry-After: 1`. Không mất vé hoặc trừ ghế hai lần. Bộ kiểm thử chủ động đối soát trước khi gửi lại. |
| 05.2 | Dịch vụ phụ trợ gián đoạn chỉ làm dừng chức năng không còn an toàn. | Đạt | [Redis lỗi](#email-xác-thực-và-giới-hạn-tần-suất) chặn xác thực nhưng API công khai vẫn trả 200. SMTP lỗi vẫn lưu yêu cầu gửi theo ASR-06. |
| 05.3 | Phục hồi sau đỉnh tải trên cùng JVM. | Đạt | [S7](#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) đạt 3/3 lượt xác nhận trực tiếp. Phục hồi trong 7–9 giây, hậu kiểm API đạt 5/5 mỗi lượt. Chưa đo thời gian xử lý hết hàng đợi. |
| 05.4 | Mất một instance khi đang phục vụ, các yêu cầu còn lại tiếp tục an toàn. | Đạt | [Dừng đột ngột một JVM](#mất-một-instance-khi-hai-jvm-đang-phục-vụ) khi cả hai đang giữ ghế. JVM còn lại trả 201. Không mất vé đã ghi, không trừ ghế hai lần khi thử lại. |
| 05.5 | Khôi phục bản sao lưu và quay lui API, worker, DB tương thích. Đối soát giao dịch phát sinh trước khi mở bán lại. | Đạt | [Diễn tập local](#chuyển-phiên-bản-và-phục-hồi-local) bảo toàn cả giao dịch sau chuyển đổi. Đối soát dữ liệu trước khi chạy lại API và worker. |
| 06.1 | Ghi outbox cùng nghiệp vụ, giữ tác vụ hợp lệ qua lần khởi động lại. | Đạt | [Kiểm thử hàng đợi](#xử-lý-bất-đồng-bộ-và-phục-hồi) kiểm tra rollback và nhận lại việc sau khi hết lease. Lần dừng JVM trước ghi nhận một OTP sau khi chạy lại. |
| 06.2 | Giữ thông báo hủy chuyến ít nhất 7 ngày khi SMTP lỗi. Gửi bù đúng người nhận. | Đạt | [NotificationQueueIntegrationTest](../src/test/java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) mô phỏng 7 ngày. [Mailpit](#xử-lý-bất-đồng-bộ-và-phục-hồi) nhận đủ 60 thư sau khi thử lại 10 thư. |
| 06.3 | Bỏ OTP hết hạn hoặc bị thay thế. Chuyển tác vụ chưa rõ kết quả SMTP sang đối soát. | Đạt | Kiểm thử hàng đợi và [mất phản hồi SMTP](#xử-lý-bất-đồng-bộ-và-phục-hồi). Không cam kết gửi đúng một lần khi mất xác nhận. |
| 06.4 | Khi SMTP hoạt động, P95 từ đăng ký đến SMTP chấp nhận OTP ≤ 60 giây. | Đạt | [HTTP và Mailpit](#xử-lý-bất-đồng-bộ-và-phục-hồi) ghi nhận P95 1,035 giây với 20 yêu cầu tuần tự. Không đo thời gian đến hộp thư thật. |

</details>

<details>
<summary>ASR-07 và ASR-08 · Thay đổi, tích hợp và kiểm toán</summary>

| Mã | Tiêu chí nghiệm thu | Kết quả | Bằng chứng và giới hạn |
|---|---|---|---|
| 07.1 | Duy trì ranh giới 9 module và hợp đồng API hiện hành. | Đạt | [Spring Modulith và ArchUnit](#kiểm-tra-ranh-giới-9-module), [OpenAPI](#hợp-đồng-openapi-của-luồng-xác-thực). |
| 07.2 | Thay đổi chính sách không sửa điều kiện đã chốt trên vé cũ. | Đạt | [Hai vé cùng chuyến](#đặt-vé-và-quản-lý-chuyến) áp dụng đúng mốc hủy 30 và 60 phút. |
| 07.3 | Đổi thời hạn giữ qua cấu hình và thay nhà cung cấp email mà không sửa controller hay nghiệp vụ đặt vé. | Đạt | [Cùng JAR](#chuyển-phiên-bản-và-phục-hồi-local), đổi hạn giữ từ 10 lên 15 phút và thay SMTP độc lập. Vé cũ giữ nguyên hạn. |
| 07.4 | Kiểm tra tương thích API, schema và worker với dữ liệu cũ hoặc chứng minh phương án chuyển đổi. | Đạt | [Chuyển ứng dụng và DB theo cặp](#chuyển-phiên-bản-và-phục-hồi-local) giữ nguyên hợp đồng, vé và thư đang chờ. [Quay lui riêng JAR](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) vẫn lỗi checksum. |
| 08.1 | Truy vết tác nhân, thời điểm, kết quả và bảo vệ dữ liệu nhạy cảm trong các luồng đã kiểm tra. | Đạt | [Nhật ký kiểm toán](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) và kiểm thử đăng nhập thất bại không ghi email thô. |
| 08.2 | Không xóa audit trước 90 ngày. Chỉ cho phép đọc và dọn theo quyền. | Đạt | [MigrationPreflightIntegrationTest](../src/test/java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) giữ bản ghi 89 ngày, dọn 1.001 bản ghi 91 ngày theo lô. Quyền đọc theo 04.1, quyền ghi và xóa theo [V5](../src/main/resources/db/migration/V5__audit.sql). |
| 08.3 | Bảo vệ dữ liệu cá nhân và audit trong bản sao lưu. | Đạt | [Bản sao local](#chuyển-phiên-bản-và-phục-hồi-local) được mã hóa, phân quyền đọc và kiểm tra toàn vẹn. Dữ liệu cá nhân và audit khớp sau phục hồi. |

</details>

## 8.7. Giới hạn và kiểm chứng tiếp theo

| Ưu tiên kiểm chứng | Điều kiện để kết luận |
|---|---|
| Phát hành và quay lui | Đo thời gian CI, phát hiện lỗi và quay lui. Các mốc tham khảo 15, 5 và 5 phút chỉ dùng theo dõi. Kiểm tra quyền backup và [quay lui phiên bản](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) trên môi trường tương đương production. |
| Khởi động và khả năng mở rộng | Đối chiếu thời gian giữ kết nối và mức sử dụng pool trong lúc làm nóng ở 200 VU để giải thích [lỗi 503 ở lượt 14](#user-scalability-ở-200-vu). |
| Đối chứng Peak | Cần hai phiên bản cùng hoàn tất lịch tải. Tách ảnh hưởng của bộ phát, JVM và DB trước khi giải thích chênh lệch. |
| Ngưỡng tải và độ bền | Xác nhận lại S6 khi đổi cấu hình trước khi dùng ngưỡng mới cho S5 và S7. |
| Tính đúng đắn và phục hồi | Đo thời gian bộ cân bằng tải phát hiện và loại instance lỗi. Chạy lại [các ca đã tách](#đối-chiếu-kiểm-tra-kaggle-và-local) trên Kaggle và đối soát trạng thái DB, số thư và phản hồi HTTP. |
| Triển khai thực tế | [Bản `9746723`](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) đã qua kiểm tra sau triển khai. Cần đo riêng hiệu năng và [giới hạn thân yêu cầu](#giới-hạn-thân-yêu-cầu-http) trên Render. |

<details>
<summary>Chỉ số theo dõi và mục tiêu đề xuất ngoài tiêu chí nghiệm thu</summary>

| Phạm vi | Nội dung |
|---|---|
| ASR-01, ASR-02 | Độ trễ trả ghế hết hạn, P99 chuyến nóng, thời gian giữ đủ ghế và mức tăng P95 theo cặp. Mốc tăng 20% và P99 nóng 2 giây chỉ dùng để so sánh. |
| ASR-03 | Theo dõi P99 từng thao tác. Đề xuất độ trễ hiển thị tồn ghế tối đa 30 giây ở Normal và 60 giây ở High, Peak. Giá và thống kê ADMIN tối đa 60 giây, trạng thái hủy chuyến tối đa 30 giây. |
| ASR-05 | Khi mất máy chủ dữ liệu, đề xuất RPO ≤ 1 phút cho vé, ≤ 5 phút cho dữ liệu khác và RTO ≤ 1 giờ. Cần xác nhận qua diễn tập. Theo dõi tính sẵn sàng theo chức năng. Chưa cam kết tỷ lệ sẵn sàng ở production. |
| ASR-06 | Đo tỷ lệ gửi trùng, số công việc tồn và số thư chưa rõ kết quả. Kiểm tra [gửi bù thủ công](07-deployment-and-operations.md#đối-soát-thư-hủy-chuyến) khi SMTP mất xác nhận. |
| ASR-08 | Chưa xác nhận thời hạn tra cứu và lưu trữ booking hay chính sách xóa tài khoản. Mốc 90 ngày chỉ áp dụng cho nhật ký kiểm toán. |

</details>

### Chạy lại các kiểm tra tự động

Dùng đúng tên DB `busbooking_test` để qua kiểm tra an toàn của `AdminManagementIntegrationTest`. Với PostgreSQL cài trực tiếp, chọn locale hỗ trợ chuyển hoa/thường tiếng Việt. Trên Windows, PostgreSQL 16.4 với ICU `und` xử lý đúng bốn ca tìm kiếm và kiểm tra trùng từng thất bại với libc `C`.

<details>
<summary>Chuẩn bị cơ sở dữ liệu và chạy kiểm thử bằng PowerShell</summary>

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

**Kiểm tra phục hồi và thu hồi phiên** sau khi build JAR. Dừng Mailpit thử nghiệm trước khi chạy để trống cổng 1025 và 8025. Dùng PostgreSQL 16 có ICU, tài khoản hệ điều hành có thể chạy `initdb` và hai biến đường dẫn `PG_BIN` (thư mục chứa `pg_ctl`) và `MAILPIT_BIN` (tệp thực thi). Script tạo cụm DB riêng, dừng PostgreSQL 5 lần và ngắt 3 kết nối đang cập nhật ghế. Script tự dọn cụm DB, hai JVM và Mailpit. Thêm `--instance-loss-only` để chỉ chạy 05.4.

```powershell
python -B load-tests/scripts/check_asr_recovery.py target/busbooking-0.0.1-SNAPSHOT.jar --pg-bin "$env:PG_BIN" --mailpit "$env:MAILPIT_BIN"
```

**Kiểm tra chuyển phiên bản** dùng cùng môi trường và hai JAR. Build JAR cũ từ `b930d98` trong thư mục riêng bằng `.\mvnw.cmd -B -DskipTests package`, đặt `OLD_JAR` trỏ tới tệp đó. Chỉ cài hai phụ thuộc bổ sung trong môi trường Python local.

```powershell
python -m pip install aiosmtpd==1.4.6 cryptography==51.0.1
python -B load-tests/scripts/check_asr_transition.py "$env:OLD_JAR" target/busbooking-0.0.1-SNAPSHOT.jar --pg-bin "$env:PG_BIN" --mailpit "$env:MAILPIT_BIN"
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
