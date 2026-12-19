# 8. Kiểm chứng và đánh giá (Verification and Validation)

- [8.1. Phạm vi và kết quả chính](#81-phạm-vi-và-kết-quả-chính)
- [8.2. Nghiệp vụ và tính nhất quán](#82-nghiệp-vụ-và-tính-nhất-quán)
- [8.3. Kiến trúc và kiểm toán](#83-kiến-trúc-và-kiểm-toán)
- [8.4. Đánh giá hiệu năng](#84-đánh-giá-hiệu-năng)
- [8.5. Đối chiếu tiêu chuẩn](#85-đối-chiếu-tiêu-chuẩn)
- [8.6. Ma trận kiểm chứng ASR](#86-ma-trận-kiểm-chứng-asr)
- [8.7. Giới hạn và kiểm chứng tiếp theo](#87-giới-hạn-và-kiểm-chứng-tiếp-theo)

## 8.1. Phạm vi và kết quả chính

| Câu hỏi | Kết quả | Bằng chứng |
|---|---|---|
| Bản tích hợp đã qua kiểm thử chưa? | Cả 3 job CI đạt trên `dev` tại [`102b973`](https://github.com/Akapi895/BusBooking/commit/102b973798219fe5e702b601f3ba3ec1b29185da). | [Kiểm tra tự động](#ci-trên-nhánh-dev) |
| Dữ liệu có khớp sau khi tranh ghế? | Trên Kaggle, cả hai phase bán đủ 40 ghế mỗi vòng, 120 yêu cầu còn lại nhận kết quả hết ghế. | [Đối soát Hotspot](../load-tests/results/kaggle-78d0e088.md#so-sánh-với-phase-1) |
| Chuyến thường có giữ ghế trong 500 ms ở P95? | Đạt 3/3 cặp local sau 30 giây tải Normal. P95 cao nhất khi có tranh chấp là 159,74 ms. | [ASR-02](#giữ-ghế-trên-chuyến-thường-asr-02) |
| Phase 2 cải thiện ở đâu? | Tìm chuyến theo tuyến và ngày nhanh hơn. Đặt vé nhanh hơn ở High và Hotspot, chậm hơn ở Write, Normal và Soak. | [Bảy kịch bản](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) |
| Có thể kết luận về khả năng chịu tải của bản đã merge chưa? | Đã chạy bảy kịch bản trên bản tích hợp `102b973`. Ở Peak, Phase 1 dừng sớm nên thiếu đối chứng cùng tải. | [Bản tích hợp](../load-tests/results/kaggle-102b973.md) |

### CI trên nhánh dev

Ngày 17/12/2026, [GitHub Actions](https://github.com/Akapi895/BusBooking/actions/runs/49932557173) hoàn tất trên `102b973`. Bản kiểm thử local `39b8259` có cùng cây mã nguồn và dùng Flyway V1–V14. Số bài bên dưới lấy từ lần chạy local.

| Nhóm | Kết quả | Nội dung |
|---|---:|---|
| Backend | 569/569 | Maven `verify`, Java 21, PostgreSQL 16, Redis 7 |
| HTTP và SMTP | 4/4 | Mailpit, gồm 2 bài bổ sung khi bật `mailpit.burst` |
| Frontend | 82/82 | Node.js và trình duyệt Chromium |
| Bộ kiểm tải | 74/74 | Bộ phát tải, phép đo, điều kiện dừng và đối soát |
| So sánh A/B | 14/14 | Lịch gửi, tách thời gian giữ ghế và xác nhận, thử lại và tính hợp lệ của cặp |
| Cấu hình triển khai | 6/6 | Compose mặc định, metrics và dashboard, mỗi cấu hình có và không có overlay scale/TLS |

CI chạy `verify`, `load-harness` và `docker-image`. Hai bài Mailpit bổ sung, 14 bài A/B và smoke A/B được chạy riêng. [Quy trình kiểm thử lại](#chạy-lại-các-kiểm-tra-tự-động).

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
| Client hết thời gian chờ khi dòng chuyến bị khóa | Khi nhả khóa, yêu cầu đầu tiên hoàn tất. Gửi lại cùng `Idempotency-Key` nhận đúng mã booking và chỉ trừ ghế một lần. Đổi nội dung nhưng giữ khóa trả `409`. |
| Tranh ghế cuối, hủy lặp hoặc đặt vé đồng thời với đổi xe và hủy chuyến | Đối soát không phát hiện chênh lệch ghế hoặc doanh thu. Nếu ghi booking lỗi sau khi trừ ghế, giao dịch hoàn lại ghế. |
| Hai chuyến dùng cùng xe | GiST ở `V3` chặn lịch chồng lấn và cho phép hai chuyến nối tiếp. Tuyến và giờ bị khóa khi đã có vé. |
| Chuyến khởi hành | Chuyến đi qua `SCHEDULED → IN_PROGRESS → COMPLETED`. Hệ thống chặn đặt vé khi chuyến đã khởi hành. |
| Giữ chỗ rồi xác nhận hoặc hết hạn | `HELD` chuyển sang `CONFIRMED` khi xác nhận. Quá hạn, vé sang `EXPIRED` và ghế được trả lại (`V3`). |
| Job hết hạn chạy trên nhiều instance trong lúc `USER` xác nhận | Mỗi booking kết thúc ở đúng một trạng thái. Vé hết hạn chỉ hoàn ghế một lần. |
| Hủy chuyến đã có vé xác nhận | Vé sang `REFUND_PENDING`, `USER` nhận email và `ADMIN` đánh dấu `REFUNDED` sau khi hoàn tiền (`V3`). |
| Hai vé cùng chuyến có chính sách hủy khác nhau | Khi còn 45 phút trước giờ đi, `USER` hủy được vé có mốc 30 phút và bị từ chối với vé có mốc 60 phút. [Kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java). |

### Email, xác thực và giới hạn tần suất

| Tình huống | Kết quả quan sát |
|---|---|
| SMTP gián đoạn | API đăng ký nhận yêu cầu. Worker gửi lại khi Mailpit hoạt động. [Kết quả hàng đợi](#xử-lý-bất-đồng-bộ-và-phục-hồi). |
| Hai backend dùng chung Redis | Với hạn mức thử nghiệm 2 lần đăng nhập, yêu cầu thứ ba nhận `429`. Thay `X-Forwarded-For` từ client vẫn bị giới hạn. |
| Redis gián đoạn | API xác thực trả `503` kèm `Retry-After`. API công khai vẫn trả `200`. |
| Yêu cầu đặt lại mật khẩu | [Kiểm thử tích hợp](../src/test/java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) xác nhận cùng phản hồi `202` cho email không đủ điều kiện và yêu cầu trong thời gian chờ gửi lại. |

### Truy vết yêu cầu đến dữ liệu

<details><summary>Đối chiếu 26 yêu cầu chức năng và 20 quy tắc nghiệp vụ</summary>

[Ma trận FR và BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) phân công 26 FR và 20 BR cho 27 Logical Components. [Bảng tra mã nguồn](06-code-organization.md#tra-cứu-theo-logical-component) dẫn đến các lớp triển khai. Kiểm tra phụ thuộc xác nhận ranh giới của 9 module. Mức đạt từng ASR còn phụ thuộc vào [kết quả kiểm chứng](#86-ma-trận-kiểm-chứng-asr).

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| `FR-01–FR-04`, `BR-01–BR-03` | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh bằng mã và mật khẩu rồi đăng nhập. |
| `FR-05–FR-06`, `FR-08–FR-09`, `BR-04`, `BR-19` | `password_resets` lưu mã băm đặt lại mật khẩu, cấp cho cả tài khoản chưa xác minh. Đặt lại thành công thì xác minh email. `token_version` và `refresh_tokens` ràng buộc [phiên](adr/ADR-011-secure-browser-sessions.md) với tài khoản. Phiên `ADMIN` có hạn 12 giờ và 30 phút không hoạt động. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest`. |
| `FR-07`, `BR-04` | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| `FR-10`, `BR-04`, `BR-15` | Từ V14, `ADMIN` cần mã thiết lập cho lần đầu, phải xác nhận TOTP và đăng nhập lại. Trigger V1 thu hồi phiên cũ khi thay yếu tố. V11 khóa TOTP sau 5 lần sai, chặn tài khoản ứng dụng cấp ADMIN và ghi audit khi vai trò đổi bằng SQL. | `AdminEnrollmentIntegrationTest`, `FlywaySchemaIntegrationTest`, `MigrationPreflightIntegrationTest`. |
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
| [Kiểm tra JAR](../load-tests/scripts/bbtest/architecture.py) | Duyệt 371 lớp của bản tích hợp. Đủ 9 module. Không phát hiện tham chiếu gói trái quy định trong constant pool. |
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
| [`FlywaySchemaIntegrationTest`](../src/test/java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. Nâng cấp V10 lên V11 giữ nguyên tài khoản cũ và đặt bộ đếm TOTP về 0. |
| [`AdminEnrollmentIntegrationTest`](../src/test/java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. V14 yêu cầu mã thiết lập do người vận hành cấp cho lần đầu bật 2FA. |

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

[Kế hoạch kiểm tải](../load-tests/ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc) chia 8 kịch bản thành ba nhóm. Đối soát mọi giao dịch phát sinh theo ASR-01.

| Nhóm | Phạm vi | Kết luận có thể rút ra |
|---|---|---|
| Core Architecture Verification | S1 Load, S2 Hotspot, S3 Mixed Read-Write, S4 User Journey | 18 cặp A/B mặc định, gồm 9 cặp S1 và 3 cặp cho từng kịch bản S2, S3, S4. S4 dùng High. So sánh đến CONFIRMED. Dùng `fixed` trên Phase 2 để đo riêng đến `HELD` cho ASR-02 và ASR-03. |
| Scalability Evaluation | [S8 User, Transaction, Data](../load-tests/ACCEPTANCE.md#s8--scalability-testing) | 24 lượt Phase 2 trên cùng cấu hình. Báo xu hướng theo từng trục của ASR-03. Chưa xác định mức tải tối đa. |
| Supplementary Testing | S6 Capacity và Stress, S5 Endurance, S7 Spike tùy chọn | Mặc định S6 tìm ngưỡng Mixed cho S5. Có thể chọn thêm Write, Read, Hotspot và đo phục hồi sau đỉnh tải. S7 chỉ cung cấp một phần bằng chứng cho ASR-05. |

Bộ chạy ghi `phase2_adrs` theo [ma trận kịch bản](../load-tests/ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc). Trường này truy vết quyết định Phase 2 liên quan tới phép đo. Số lượt trên là kế hoạch. Các báo cáo lịch sử giữ nguyên số bài, phiên bản và phạm vi đã đo. [Thí nghiệm kiểm chứng ADR](../load-tests/ACCEPTANCE.md#kiểm-chứng-quyết-định-kiến-trúc) chạy riêng trên cùng JAR Phase 2.

| Phép đo | Phạm vi kết luận |
|---|---|
| `adr.py --experiment cache` | Tác động của TTL danh mục (ADR-008) lên luồng đọc ADR-002. Không tách được chi phí riêng của việc ghép dữ liệu. |
| `adr.py --experiment login` | P95 đăng nhập và ảnh hưởng lên tải High với ADR-009. Chưa đối chứng với xác thực một giai đoạn. |
| S2 trong `fixed` | Kiểm tra cô lập theo ADR-012 và đối soát theo ADR-004. Ảnh hưởng riêng của worker thu hồi ghế cần đo thêm. |

**Peak và Hotspot sau khi thay đổi warm-up** — [Bản local `78d0e088`](../load-tests/results/kaggle-78d0e088.md) giảm trung vị P95 giữ ghế trong 30 giây đầu ở Peak từ 643 xuống 51 ms so với `b13d4d65`. Thời gian đến readiness tăng 2,42 giây. Khi tranh ghế, P95 đặt vé chuyến thường giảm 84,3% so với Phase 1. Riêng bước giữ ghế vẫn có một vòng mất 631 ms.

**Bảy kịch bản trước khi đổi warm-up** — [So sánh với Phase 1 trên Kaggle](../load-tests/results/kaggle-b13d4d65.md) dùng JAR Phase 2 `b13d4d65` và có 16/19 cặp gốc hợp lệ. P95 đặt vé giảm 18,8% ở High và 83,5% trên chuyến thường khi có tranh ghế. P95 tăng ở Write, Normal và Soak. Phase 2 hoàn tất tải Peak, Phase 1 dừng sớm.

**Bản tích hợp `102b973`** — [Kiểm tải trên cùng cặp JAR](../load-tests/results/kaggle-102b973.md) có 16/19 cặp A/B gốc hợp lệ, 3/3 cặp Mixed Read-Write hợp lệ và 90/90 hành trình USER hoàn tất. Trong phép đo chẩn đoán Hotspot sau làm nóng, 11/11 lượt hợp lệ có P95 giữ ghế chuyến thường trong ngưỡng 500 ms. P95 ngay sau khởi động còn dao động trên ngưỡng 500 ms.

Các mục dưới đây giữ kết quả trước khi tích hợp để đối chiếu lịch sử.

- [Bảy kịch bản A/B](#đối-chiếu-hiệu-năng-phase-1-và-phase-2)
- [Phiên bản và phương pháp đo](#phiên-bản-và-phương-pháp-đo)
- [Peak và thời gian khởi động](#peak-và-thời-gian-khởi-động)
- [Hotspot và độ trễ đặt vé](#hotspot-và-độ-trễ-đặt-vé)
- [Đồng bộ bộ kiểm tải A/B](#kiểm-tra-tính-đồng-bộ-của-bộ-kiểm-tải-ab)
- [Nghiệm thu ASR-02](#giữ-ghế-trên-chuyến-thường-asr-02)

### Đối chiếu hiệu năng Phase 1 và Phase 2

**Kết quả chính.** Khi có 160 người tranh ghế, P95 đặt vé thành công trên chuyến thường giảm từ 2.804,12 xuống 656,80 ms. Ở tải Write, P95 tăng từ 17,92 lên 23,33 ms. Phase 1 đặt trực tiếp, Phase 2 thực hiện hai bước giữ ghế và xác nhận.

| Kịch bản | Tải mục tiêu | Cặp hợp lệ | P95 tìm chuyến (ms) | P95 đặt vé (ms) |
|---|---|---:|---:|---:|
| Read | 50 đọc/s | 3/3 | 12,06 → 5,82 | — |
| Write | 10 đặt/s | 3/3 | — | 17,92 → 23,33 |
| Normal | 50 đọc + 1 đặt/s | 3/3 | 13,12 → 5,64 | 24,80 → 28,62 |
| High | 200 đọc + 10 đặt/s | 3/3 | 15,20 → 3,72 | 24,56 → 21,83 |
| Peak | 500 đọc + 10 đặt/s | 0/3 | Không đủ cặp | Không đủ cặp |
| Hotspot | 160 tranh 40 ghế + 20 chuyến thường | 2/3 | — | 2.804,12 → 656,80 trên chuyến thường |
| Soak | 50 đọc + 10 đặt/s trong 60 phút | 1/1 | 10,92 → 5,15 | 11,76 → 17,80 |

- **Cách đọc.** Mỗi ô độ trễ ghi Phase 1 → Phase 2. Tìm chuyến theo điểm đi, điểm đến và ngày. Đặt vé tính tới kết quả thành công cuối cùng. Dấu `—` chỉ thao tác ngoài kịch bản.
- **Cách tính lịch sử.** Lấy trung vị P95 của từng pha trên cùng tập cặp hợp lệ. Thay đổi tương đối bằng `(P95 Phase 2 / P95 Phase 1 − 1) × 100%`, tính trước khi làm tròn.
- **Phạm vi.** Kết quả tra cứu phụ thuộc API. Ví dụ ở Read, P95 xem chi tiết chuyến tăng từ 4,60 lên 6,22 ms dù tìm kiếm nhanh hơn.
- **Đối soát.** [CSV từng vòng](../load-tests/results/kaggle-ab-2026-12.csv) giữ cả vòng bị loại. Lọc `comparable=True` rồi chọn `measure` cho tải cố định, `during` cho chuyến thường khi có tranh ghế. Dùng `pair_all_p95_ms` cho tìm kiếm và `booking_ok_p95_ms` cho đặt thành công.

#### Cách tổng hợp P95 theo cặp

[Quy trình hiện tại](../load-tests/ACCEPTANCE.md#đối-chứng-phase-1-và-phase-2) ghép cùng vòng, cùng tải, cùng nhóm đo và cùng thao tác. Với A là P95 Phase 1 dương và B là P95 Phase 2, tính `100 × (A − B) / A` cho từng cặp hợp lệ rồi lấy trung vị. Số dương biểu thị độ trễ giảm. Một cặp chỉ mô tả lượt đo đó.

| Tính lại từ cùng [CSV lịch sử](../load-tests/results/kaggle-ab-2026-12.csv) | Cặp | So sánh hai trung vị | Trung vị tỷ lệ từng cặp |
|---|---:|---:|---:|
| Read · Tìm chuyến theo tuyến và ngày | 3/3 | Giảm 51,7% | Giảm 50,1% |
| Write · Đặt vé thành công | 3/3 | Tăng 30,2% | Tăng 27,6% |

Hai dòng trên minh họa ảnh hưởng của cách tổng hợp trên JAR Phase 2 `4f2018a1`. Các lượt đọc trong ví dụ đều thành công. [Bộ A/B hiện tại](../load-tests/phase-comparison/README.md) dùng độ trễ thao tác thành công và lưu từng cặp trong `suite.json` tại `scenarios.<mã>.paired_p95`.

### Phiên bản và phương pháp đo

| JAR Phase 2 | Kịch bản lấy số liệu | Nguồn |
|---|---|---|
| `4f2018a1` | Read, Write, Normal, Soak | [Tải cố định](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-fixed-c3e4f5e/1) và [Soak](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-soak-c3e4f5e/1) |
| `b722f1cd` | High | [Đo lại High, Peak và Hotspot](https://www.kaggle.com/code/thanhhaiuet/busbooking-ab-retest-b722f1cd/1) |
| `fa604bf6` | Peak, Hotspot và ASR-02 | [Đối chiếu A/B](https://www.kaggle.com/code/thanhhaiuet/busbooking-hold-ab-fa604bf6/1) và [giữ ghế độc lập](https://www.kaggle.com/code/thanhhaiuet/busbooking-hold-asr03-fa604bf6/1) |

- **Chọn kết quả.** Lấy đợt đo gần nhất của từng kịch bản ngày 16–17/12/2026, kể cả khi thiếu cặp hợp lệ. Mã JAR là 8 ký tự đầu của SHA-256. Các notebook Kaggle có thể yêu cầu quyền truy cập.
- **Đối chứng.** Phase 1 dùng cùng JAR `3ad657a9`. Phase 2 xuất phát từ `c3e4f5e`, hai đợt sau có thay đổi local. Cả ba đợt diễn ra trước khi tích hợp vào `dev` tại `102b973`.
- **Môi trường A/B.** Kaggle CPU, Java 21, PostgreSQL 16, 10.000 tài khoản và 50.000 chuyến. JVM và bộ phát tải dùng hai nhóm CPU riêng, mỗi nhóm 2 CPU. PostgreSQL chạy cùng máy. Mỗi lượt có JVM và bản sao DB riêng.
- **Lịch phát.** Ba vòng ngắn đảo thứ tự AB, BA, AB. Tải cố định có 30 giây khởi động và 120 giây đo. Soak có một cặp, mỗi pha đo 60 phút. Hotspot phát theo đợt. [Quy tắc đối chiếu](../load-tests/phase-comparison/README.md#đọc-kết-quả).
- **Mốc lịch sử.** [Baseline Locust Phase 1](../load-tests/phase1-baseline/README.md) dùng 20 người dùng ảo. [Các phép đo local](appendices/performance-history.md) dùng nhiều phiên bản và cấu hình. Hai nguồn này không tham gia tính tỷ lệ A/B bên trên.

### Peak và thời gian khởi động

Phase 1 dừng phát tải sớm ở cả ba vòng. Phase 2 phát đủ 61.200 thao tác mỗi vòng đo, gồm 60.000 lượt đọc và 1.200 lượt đặt. Mỗi lần đặt được tính là một thao tác nghiệp vụ.

| Vòng | Phase 1 đã phát | Phase 2 hoàn tất trong 120 giây | P95 tìm chuyến (ms) | P95 giữ (ms) | P95 xác nhận (ms) | P95 đặt vé (ms) |
|---|---:|---:|---:|---:|---:|---:|
| 1 | 5.165 | 61.199 | 4,53 | 17,20 | 14,05 | 30,89 |
| 2 | 7.046 | 61.199 | 4,03 | 16,07 | 12,79 | 27,41 |
| 3 | 8.826 | 61.199 | 3,71 | 15,60 | 12,10 | 27,41 |

Các cột P95 là số đo của Phase 2. P95 toàn trình được tính từ thời gian của từng lượt đặt, không cộng hai phân vị thành phần.

| Giai đoạn Phase 2 | Kết quả | Giới hạn |
|---|---|---|
| Khởi động sau readiness | 45.900/45.900 thao tác thành công, 0 lỗi 503. Đợt `b722f1cd` từng có 17 lỗi đọc 503. | P95 giữ ghế vẫn từ 1,55 đến 2,03 giây. Chưa tách riêng tác động của từng thay đổi. |
| Cửa sổ đo | 183.597/183.600 thao tác hoàn tất đúng cửa sổ, tương đương 509,99 thao tác/s. | Mỗi vòng có một thao tác hoàn tất sau cửa sổ. |
| Sau khi nhận phản hồi cuối | 183.600/183.600 thao tác thành công. Không ghi nhận lỗi kỹ thuật. | Thiếu đối chứng Phase 1 cùng tải. Chưa kiểm tra đầy đủ độ mới dữ liệu của ASR-03. |

### Hotspot và độ trễ đặt vé

Vòng 2 bị loại vì 98/160 yêu cầu chuyến nóng của Phase 1 được phát trễ hơn 100 ms. Hai cặp còn lại cho thấy xu hướng trên tải đã đo.

| Nhóm | P95 Phase 1 (ms) | P95 Phase 2 (ms) | Mức giảm |
|---|---:|---:|---:|
| Chuyến thường chạy riêng | 615,71 | 98,47 | 84,0% |
| Chuyến thường khi có tranh ghế | 2.804,12 | 656,80 | 76,6% |
| Chuyến nóng, chỉ tính vé thành công | 2.393,95 | 1.419,04 | 40,7% |

Đối soát DB của đợt Peak và Hotspot đạt 18/18 lượt, bao gồm các lượt đối chứng. Đối soát đúng vé và tồn ghế vẫn chưa đủ để chấp nhận cặp có lịch phát tải sai.

### Kiểm tra tính đồng bộ của bộ kiểm tải A/B

[Bộ đóng gói hiện tại](../load-tests/phase-comparison/build_kit.py) đối chiếu 16 tệp chung. Kế hoạch mặc định gồm 6 cặp smoke cho S1–S4. Chọn `--group all --diagnostics` để chạy 11 cặp smoke gồm cả S5, Read, Write và S4 trên nền Normal, Peak.

**Smoke local** · `176facf` (Phase 1) và `c3271c7` (Phase 2) khớp SHA-256 của 16 tệp chung. Cả 6/6 cặp S1–S4 khớp lịch phát và qua đối soát. Trên cùng JAR Phase 2, cả hai đối chứng ADR chạy được. Bộ đếm ghi 0 cache hit khi tắt và 36 khi bật. Cả 6 lượt đăng nhập thử thành công. Các mẫu này chỉ xác minh công cụ.

**Đối chiếu lịch sử.** Bản `4272a6a` (Phase 1) và `8f1e7a7` (Phase 2) dùng chung 11 tệp đã đối chiếu SHA-256. Smoke local đạt 11/11 cặp gồm 7 kịch bản gốc, Mixed Read-Write và User Journey trên 3 mức tải nền. Mỗi cặp khớp lịch phát và đối soát dữ liệu. Phase 1 đặt trực tiếp, Phase 2 giữ ghế rồi xác nhận.

Windows ghi một lỗi đóng socket sau khi phát tải Hotspot. Nhóm nóng và hai nhóm thường nhận đủ 55/55 phản hồi HTTP ở Phase 1 và 105/105 ở Phase 2.

Smoke chỉ kiểm tra luồng thực thi. Cửa sổ đo Soak rút còn 3 giây. Các kết quả hiệu năng lịch sử giữ nguyên theo từng phiên bản đã đo.

### Giữ ghế trên chuyến thường (ASR-02)

[ASR-02](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng) yêu cầu P95 giữ ghế chuyến thường ≤ 500 ms ở cả hai điều kiện. Mỗi vòng dùng 1 JVM mới, chạy 30 giây tải Normal trên các chuyến riêng, sau đó đo 20 chuyến thường chạy riêng rồi đo tải tương đương cùng 160 yêu cầu tranh 40 ghế. Mỗi yêu cầu giữ một ghế, thử lại tối đa một lần. Độ trễ ngay sau readiness được báo cáo riêng cho ASR-03.

| Phép đo | Điểm kết thúc | Cách sử dụng |
|---|---|---|
| [`fixed` · S2](../load-tests/scripts/bbtest/fixed.py) trên Phase 2 | `HELD`, gồm thời gian thử lại | Nghiệm thu ASR-02. Đọc `scenarios.S2.status` trong `summary.json`. |
| A/B `hotspot` | `CONFIRMED` | So sánh đặt vé hoàn tất giữa hai pha. |
| [`extended.py`](../load-tests/extended-scenarios.md) · `cold-*`, `steady-*` | `HELD` hoặc `CONFIRMED` | Chẩn đoán ảnh hưởng của khởi động và xác nhận. Mỗi nhóm dùng JVM riêng. |

Trong `fixed`, [bộ chấm](../load-tests/scripts/assess_hotspot.py) yêu cầu cả ba cặp đạt `asr02_pair_pass=true`. Mỗi nhóm thường phải giữ đủ 20/20 ghế trong ngưỡng P95 và đối soát khớp. Thiếu tải chuẩn bị hợp lệ thì cặp chưa đủ điều kiện chấm.

#### Kết quả ở trạng thái ổn định

[Ba vòng local với JAR `78d0e088`](../load-tests/results/asr02-steady-78d0e088.csv) dùng PostgreSQL 16 và một JVM mới mỗi vòng. Mỗi lần chuẩn bị hoàn tất 1.500 lượt đọc và 30 lượt giữ ghế trên các chuyến riêng.

| Vòng | P95 chạy riêng (ms) | P95 cùng chuyến nóng (ms) | Giữ ghế chuyến thường | Kết quả |
|---|---:|---:|---|---|
| 1 | 30,00 | 101,67 | 20/20 và 20/20 | Đạt |
| 2 | 37,24 | 114,12 | 20/20 và 20/20 | Đạt |
| 3 | 35,85 | 159,74 | 20/20 và 20/20 | Đạt |

Mỗi vòng chuyến nóng giữ đủ 40 ghế, 120 yêu cầu nhận kết quả hết ghế và tồn cuối bằng 0. Không có HTTP 503. Đối soát khớp cả ba vòng. Phạm vi đo kết thúc ở `HELD` trên một JVM.

#### Đối chiếu lịch sử trước khi tách giai đoạn khởi động

| Vòng | Chạy riêng (ms) | Cùng chuyến nóng (ms) | Mức tăng P95 | Giữ thành công trên chuyến thường | Kết luận |
|---|---:|---:|---:|---:|---|
| 1 | 28,57 | 277,42 | 871,02% | 20/20 và 20/20 | Đạt |
| 2 | 26,84 | 293,61 | 993,93% | 20/20 và 20/20 | Đạt |
| 3 | 38,52 | 232,58 | 503,79% | 20/20 và 20/20 | Đạt |

- **Theo tiêu chí tại thời điểm đo**, 3/3 cặp đạt, 120/120 lượt thường giữ được ghế. Mỗi vòng chuyến nóng có 40 lượt giữ thành công, 120 lượt hết ghế, tồn cuối bằng 0 và không có `503`. Mức tăng tương đối dùng để theo dõi.
- **A/B có xác nhận.** Riêng bước giữ ghế thường khi chạy cùng chuyến nóng mất 502,28 / 569,49 / 505,17 ms ở P95. Cả ba vượt 500 ms. Vòng 2 chỉ dùng để mô tả Phase 2.
- **Khác biệt phép đo.** Bài độc lập tính từ lúc gọi giữ ghế, không gọi xác nhận và dùng chung JVM trong mỗi cặp. A/B tính từ lịch gửi ban đầu tới `201 HELD`, có các yêu cầu xác nhận chạy đồng thời, tách JVM giữa hai điều kiện và gán CPU riêng. Chưa xác định mức ảnh hưởng của từng yếu tố.

## 8.5. Đối chiếu tiêu chuẩn

Nhóm tự đánh giá 54 tiêu chí đã chọn. **Đáp ứng** yêu cầu có cơ chế và phép kiểm tra tương ứng. **Đáp ứng một phần** còn điều kiện chưa thỏa. **Không áp dụng** nằm ngoài phạm vi dự án. Bảng này không thay thế chứng nhận độc lập.

| Tiêu chuẩn | Đáp ứng | Đáp ứng một phần | Không áp dụng |
|---|---:|---:|---:|
| [ISO/IEC 25010:2023](#851-isoiec-250102023) | 7 | 1 | 1 |
| [OWASP API Security Top 10 (2023)](#852-owasp-api-security-top-10-2023) | 8 | 0 | 2 |
| [OWASP ASVS v4.0.3 (Levels 1–2)](#853-owasp-asvs-v403-levels-12) | 13 | 0 | 1 |
| [NIST SP 800-63B](#854-nist-sp-800-63b) | 8 | 1 | 0 |
| [RFC 7519, RFC 8725, RFC 6238 & RFC 9110](#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) | 7 | 0 | 1 |
| [ISTQB CT-PT & ISO/IEC 25023](#856-istqb-ct-pt--isoiec-25023) | 4 | 0 | 0 |
| **Tổng** | 47 | 2 | 5 |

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
| Hiệu quả hiệu năng | Đáp ứng một phần | [Peak](#peak-và-thời-gian-khởi-động) hoàn tất đủ tải sau khi nhận phản hồi cuối. [Giữ ghế](#giữ-ghế-trên-chuyến-thường-asr-02) còn vượt 500 ms trong A/B có xác nhận. |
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
| API4: Tiêu thụ tài nguyên | Đáp ứng | Phân trang tối đa 100 dòng, giới hạn tần suất cho API xác thực, giới hạn yêu cầu đặt vé đồng thời, thân request tối đa 1 MB. |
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
| V13: API và dịch vụ web | Đáp ứng | Chỉ nhận JSON, CORS tường minh, giới hạn kích thước request và tần suất, có đặc tả OpenAPI. |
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
| Loại kiểm thử | Đáp ứng | [Kế hoạch kiểm thử hiệu năng](../load-tests/ACCEPTANCE.md#72-các-loại-kiểm-thử) phân biệt tải dự kiến, cạnh tranh, năng lực, quá tải, tải đột biến và tải dài. Smoke kiểm tra môi trường. Phục hồi được đo sau quá tải. |
| Mục tiêu độ trễ và lỗi | Đáp ứng | [ASR-03](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) đặt SLO nội bộ. [Cấu hình](../load-tests/config/acceptance.yaml) dùng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và lỗi ngoài dự kiến ≤ 0,1%. |
| Phép đo hiệu năng | Đáp ứng | [Quy tắc đo](../load-tests/ACCEPTANCE.md#78-chỉ-số-hiệu-năng) tách độ trễ, thông lượng, tài nguyên và năng lực phục vụ. [Kết quả A/B](#đối-chiếu-hiệu-năng-phase-1-và-phase-2) chỉ áp dụng cho phiên bản và môi trường đã đo. |
| Kiểm tra bộ công cụ | Đáp ứng | [CI](../.github/workflows/ci.yml) chạy kiểm thử bộ phát tải. [Quy trình Kaggle](../load-tests/README.md#2-chạy-trên-kaggle) cần chạy riêng để đánh giá ứng dụng. |

</details>

## 8.6. Ma trận kiểm chứng ASR

[Chương 02](02-architecture-drivers.md#27-truy-vết-yêu-cầu-requirements-traceability) xác định tiêu chí. Ma trận tổng hợp bằng chứng theo [quy trình kiểm tải](../load-tests/ACCEPTANCE.md). Mỗi kết luận chỉ áp dụng cho phiên bản và điều kiện đã nêu.

| ASR | Kết luận | Bằng chứng | Phạm vi còn thiếu |
|---|---|---|---|
| [`ASR-01`](02-architecture-drivers.md#asr-01--tính-toàn-vẹn-giao-dịch)<br>Tính toàn vẹn giao dịch | Một phần | [Đặt và hủy vé](#đặt-vé-và-quản-lý-chuyến), 18/18 lượt đối soát Peak và Hotspot đạt. Xem [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md) và [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md). | Kiểm tra thêm giao dịch đồng thời và độ bền sau khi PostgreSQL khởi động lại. |
| [`ASR-02`](02-architecture-drivers.md#asr-02--cô-lập-ảnh-hưởng-của-chuyến-nóng)<br>Cô lập ảnh hưởng của chuyến nóng | Đạt trong phạm vi đo | [Ba cặp local sau tải Normal](#kết-quả-ở-trạng-thái-ổn-định) đạt 3/3, theo [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md). | Một JVM, đo đến `HELD`. Theo dõi riêng độ trễ khởi động trong ASR-03. |
| [`ASR-03`](02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng)<br>Khả năng đáp ứng và mở rộng | Một phần | [Peak trên `78d0e088`](../load-tests/results/kaggle-78d0e088.md#so-sánh-với-phase-1) hoàn tất 183.600 thao tác, hai phản hồi đến sau cửa sổ đo. | Độ trễ lúc khởi động còn vượt ngưỡng. Cần đo độ mới, đăng nhập, hủy vé và đủ ba trục S8 trên cùng bản. |
| [`ASR-04`](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập)<br>Xác thực và kiểm soát truy cập | Một phần | [Xác thực](#hợp-đồng-openapi-của-luồng-xác-thực), [thiết lập và khôi phục 2FA](#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị), giới hạn tần suất. | Đối chiếu quyền, thu hồi phiên và bộ đếm khi có nhiều instance. |
| [`ASR-05`](02-architecture-drivers.md#asr-05--khả-năng-chịu-lỗi-và-phục-hồi)<br>Khả năng chịu lỗi và phục hồi | Một phần | [Readiness](appendices/performance-history.md#dashboard-kiểm-tra-sẵn-sàng-và-giới-hạn-giữ-ghế), [dừng worker](#xử-lý-bất-đồng-bộ-và-phục-hồi) và sự cố Redis. | Diễn tập mất instance, phục hồi PostgreSQL và quay lui ứng dụng cùng worker. Đối chiếu bằng chứng toàn vẹn theo ASR-01 và gửi bù theo ASR-06. Chưa đo RPO/RTO khi mất máy chủ. |
| [`ASR-06`](02-architecture-drivers.md#asr-06--độ-tin-cậy-của-thông-báo)<br>Độ tin cậy của thông báo | Một phần | [Mailpit](#xử-lý-bất-đồng-bộ-và-phục-hồi) ghi nhận P95 từ HTTP đến SMTP là 1,117 giây với 20 lần đăng ký tuần tự. | Đo trên SMTP thực và kiểm tra thời gian phục hồi khi tải tăng. |
| [`ASR-07`](02-architecture-drivers.md#asr-07--khả-năng-thay-đổi-và-tích-hợp)<br>Khả năng thay đổi và tích hợp | Một phần | [Ranh giới module](#kiểm-tra-ranh-giới-9-module) và chính sách hủy theo vé đã được kiểm tra. | Kiểm tra tương thích API, phiên bản trước trên schema mới và tác vụ nền sau nâng cấp. |
| [`ASR-08`](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu)<br>Khả năng kiểm toán và bảo vệ dữ liệu | Một phần | [Quyền và tính toàn vẹn audit](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [chính sách lưu trữ](adr/ADR-006-isolate-audit-schema.md). | Kiểm chứng bảo vệ bản sao lưu, đối chiếu kết quả phân quyền đọc và xóa theo ASR-04. |

**Phép đo bổ sung theo AC-06.** [Đối chứng trên 1–3 JVM](appendices/performance-history.md#kết-quả-kiểm-tải-trên-bản-chốt) đo tranh ghế trên bản `9932085`. Chưa đo thông lượng duy trì theo số instance. Kết quả này không quyết định nghiệm thu tám ASR.

## 8.7. Giới hạn và kiểm chứng tiếp theo

| Ưu tiên kiểm chứng | Điều kiện để kết luận |
|---|---|
| Phát hành và quay lui | Đo thời gian CI, phát hiện lỗi và quay lui. Các mốc tham khảo 15, 5 và 5 phút chỉ dùng theo dõi. Diễn tập [quay lui phiên bản](07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) trên môi trường thử. |
| Cùng một bản phát hành | Cố định SHA-256 của hai JAR. Chạy đủ [18 cặp A/B](../load-tests/phase-comparison/README.md) của S1–S4 trên cùng cặp JAR và công bố cả những cặp bị loại. |
| Nghiệm thu Peak | Đối chiếu số lượt phát, số lượt hoàn tất trong cửa sổ và độ mới dữ liệu theo [quy trình tải cố định](../load-tests/README.md#23-đo-tải-cố-định-và-tranh-ghế). |
| Tải kéo dài | Soak 60 phút ở tốc độ cố định chỉ có một cặp. [Endurance Testing](../load-tests/ACCEPTANCE.md#cách-tìm-ngưỡng-và-đo-tải-dài) ở 65% mức người dùng ảo đã xác nhận là phép đo riêng. |
| Triển khai thực tế | Xác minh phiên bản trên Render và lịch sử Flyway trên Neon trước khi áp dụng kết luận cho môi trường cloud. |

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

Hai lớp `*SmokeIT` chạy riêng với [Mailpit cục bộ](06-code-organization.md#67-gỡ-lỗi-backend-bằng-ide) trên cổng SMTP `1025` và HTTP `8025`. Cài [phụ thuộc Python](../load-tests/requirements-kaggle.txt) trong môi trường ảo trước khi chạy hai bộ kiểm thử công cụ.

```powershell
.\mvnw.cmd -B "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" "-Dmailpit.burst=true" test
python -B -m unittest discover -s load-tests/tests -v
python -B -m unittest discover -s load-tests/phase-comparison -v
```

- Dừng container tạm sau khi kiểm thử bằng `docker stop busbooking-test-db`. Docker tự xóa container đã chạy với `--rm`.
- [Kiểm thử frontend](../frontend/README.md#verification) · [Kiểm tải trên Kaggle](../load-tests/README.md) · [Kiểm tra kế hoạch truy vấn SQL](../load-tests/sql/README.md)

</details>
