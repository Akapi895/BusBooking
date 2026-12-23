# Kiểm thử và đối chiếu tiêu chuẩn

- [Chạy lại các kiểm tra tự động](#chạy-lại-các-kiểm-tra-tự-động)
- [CI trên nhánh dev](#ci-trên-nhánh-dev)
- [Nghiệp vụ và tính nhất quán](#nghiệp-vụ-và-tính-nhất-quán)
- [Kiến trúc và phục hồi](#kiến-trúc-và-phục-hồi)
- [Đối chiếu tiêu chuẩn](#đối-chiếu-tiêu-chuẩn)

Chạy lệnh từ thư mục gốc của repository. Xem [ma trận nghiệm thu](../../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix) để đối chiếu từng tiêu chí với bằng chứng.

## Chạy lại các kiểm tra tự động

Dùng đúng tên DB `busbooking_test` để qua kiểm tra an toàn của `AdminManagementIntegrationTest`. Với PostgreSQL cài trực tiếp, chọn locale hỗ trợ chuyển hoa/thường tiếng Việt. Trên Windows, PostgreSQL 16.4 với ICU `und` xử lý đúng bốn ca tìm kiếm và kiểm tra trùng từng thất bại với libc `C`.

<details>
<summary>Chuẩn bị cơ sở dữ liệu và chạy kiểm thử bằng PowerShell</summary>

Dùng JDK 21 và PostgreSQL 16 riêng cho profile `test`. [Cấu hình kiểm thử](resources/application-test.properties) (chỉ có trong classpath kiểm thử, không đóng gói vào JAR) đọc `TEST_DB_URL`, `TEST_DB_USERNAME` và `TEST_DB_PASSWORD`. Không trỏ bộ kiểm thử vào cơ sở dữ liệu có dữ liệu cần giữ.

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

Hai lớp `*SmokeIT` chạy riêng với Mailpit cục bộ trên cổng SMTP `1025` và HTTP `8025`. Cài [phụ thuộc Python](../../load-tests/requirements.txt) trong môi trường ảo trước khi chạy hai bộ kiểm thử công cụ.

```powershell
.\mvnw.cmd -B "-Dtest=AuthLiveHttpSmokeIT,SmtpMailpitSmokeIT" "-Dmailpit.burst=true" test
python -B -m unittest discover -s load-tests/tests/runner -v
python -B -m unittest discover -s load-tests/tests/comparison -v
```

**Kiểm tra phục hồi và thu hồi phiên** sau khi build JAR. Dừng Mailpit thử nghiệm trước khi chạy để trống cổng 1025 và 8025. Dùng PostgreSQL 16 có ICU, tài khoản hệ điều hành có thể chạy `initdb` và hai biến đường dẫn `PG_BIN` (thư mục chứa `pg_ctl`) và `MAILPIT_BIN` (tệp thực thi). Script tạo cụm DB riêng, dừng PostgreSQL 5 lần và ngắt 3 kết nối đang cập nhật ghế. Script tự dọn cụm DB, hai JVM và Mailpit. Thêm `--instance-loss-only` để chỉ chạy 05.4.

```powershell
python -B load-tests/tools/recovery/check_asr_recovery.py target/busbooking-0.0.1-SNAPSHOT.jar --pg-bin "$env:PG_BIN" --mailpit "$env:MAILPIT_BIN"
```

**Kiểm tra chuyển phiên bản** dùng cùng môi trường và hai JAR. Build JAR cũ từ `b930d98` trong thư mục riêng bằng `.\mvnw.cmd -B -DskipTests package`, đặt `OLD_JAR` trỏ tới tệp đó. Chỉ cài hai phụ thuộc bổ sung trong môi trường Python local.

```powershell
python -m pip install aiosmtpd==1.4.6 cryptography==51.0.1
python -B load-tests/tools/recovery/check_asr_transition.py "$env:OLD_JAR" target/busbooking-0.0.1-SNAPSHOT.jar --pg-bin "$env:PG_BIN" --mailpit "$env:MAILPIT_BIN"
```

- Dừng container tạm sau khi kiểm thử bằng `docker stop busbooking-test-db`. Docker tự xóa container đã chạy với `--rm`.
- [Kiểm thử frontend](../../frontend/README.md#verification)
- [Kiểm tải trên Kaggle](../../load-tests/README.md)
- [Kiểm tra kế hoạch truy vấn SQL](../../load-tests/sql/README.md)

</details>

### Kiểm tra và cập nhật OpenAPI

[OpenApiConsoleContractTest](java/com/example/busbooking/api/OpenApiConsoleContractTest.java) sinh đặc tả từ mã nguồn ra `target/openapi.actual.json` rồi đối chiếu với bản trong repo, bỏ qua `servers` và thứ tự khóa. CI chạy test này trong `mvn verify`. Dùng [cơ sở dữ liệu kiểm thử](#chạy-lại-các-kiểm-tra-tự-động) khi chạy riêng.

```powershell
.\mvnw.cmd -B "-Dtest=OpenApiConsoleContractTest" test
```

Khi thay đổi hợp đồng có chủ đích, dùng lệnh sau để cập nhật bản trong repo. Xem diff, chạy lại kiểm thử rồi commit đặc tả cùng mã nguồn.

```powershell
@"
import json
from pathlib import Path

spec = json.loads(Path("target/openapi.actual.json").read_text(encoding="utf-8"))
Path("docs-improvement/openapi.json").write_text(
    json.dumps(spec, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
"@ | python -
git diff -- docs-improvement/openapi.json
```

## CI trên nhánh dev

[GitHub Actions tại commit `1d45844`](https://github.com/Akapi895/BusBooking/actions/runs/50835653102) hoàn tất **3/3 tác vụ** trong 3 phút 21 giây. Các kịch bản S1–S8 chạy riêng trên Kaggle.

<details>
<summary>Kết quả từng tác vụ CI</summary>

| Job | Kết quả |
|---|---|
| `verify` | Maven 593/593, gồm Redis. Frontend 82/82. Kiểm tra ranh giới 9 module đạt. Hai ca HTTP và SMTP cơ bản đạt, hai ca gửi theo lô chạy riêng [tại local](#xử-lý-bất-đồng-bộ-và-phục-hồi). |
| `load-harness` | 108/108 kiểm thử bộ phát tải và 41/41 kiểm thử so sánh theo cặp. |
| `docker-image` | Build image, quét Trivy và kiểm tra cấu hình Docker Compose đạt. |

</details>

## Nghiệp vụ và tính nhất quán

### Hợp đồng OpenAPI của luồng xác thực

[OpenApiConsoleContractTest](java/com/example/busbooking/api/OpenApiConsoleContractTest.java) đối chiếu [đặc tả trong kho mã](../../docs-improvement/openapi.json) với Springdoc. [Chương 05](../../docs-improvement/05-api-design.md#52-danh-sách-các-api-đã-triển-khai) liệt kê các API và quyền truy cập.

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
| Hai vé cùng chuyến có chính sách hủy khác nhau | Khi còn 45 phút trước giờ đi, `USER` hủy được vé có mốc 30 phút và bị từ chối với vé có mốc 60 phút. [Kiểm thử tích hợp](java/com/example/busbooking/integration/TripBookingIntegrationTest.java). |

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
| Yêu cầu đặt lại mật khẩu | [Kiểm thử tích hợp](java/com/example/busbooking/integration/PasswordResetIntegrationTest.java) xác nhận cùng phản hồi `202` cho email không đủ điều kiện và yêu cầu trong thời gian chờ gửi lại. |

</details>

### Giới hạn thân yêu cầu HTTP

| Đường truy cập | Bằng chứng |
|---|---|
| Nginx của dự án | Thử `POST` với [cấu hình local](../../deploy/nginx/nginx-app.conf) và upstream giả lập. Nginx chuyển tiếp đúng 1 MiB (1.048.576 byte), upstream trả `204`. Thêm 1 byte, Nginx trả `413`. |
| API trực tiếp và Render | Chưa xác minh được ngưỡng tương đương cho JSON trên các đường này. Xem [giới hạn kích thước yêu cầu tại mục 9.3](../../docs-improvement/09-security-architecture.md#chống-lạm-dụng). |

### Truy vết yêu cầu đến dữ liệu

<details>
<summary>Đối chiếu 26 yêu cầu chức năng và 20 quy tắc nghiệp vụ</summary>

[Ma trận FR và BR](../../docs-improvement/03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) phân công 26 FR và 20 BR cho 27 Logical Components. [Bảng tra mã nguồn](../../docs-improvement/06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) dẫn đến các lớp triển khai. Kiểm tra phụ thuộc xác nhận ranh giới của 9 module. Mức đạt từng ASR còn phụ thuộc vào [kết quả kiểm chứng](../../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix).

Các mã dưới đây tham chiếu [yêu cầu chức năng và quy tắc nghiệp vụ](../../docs-improvement/01-overview-and-requirements.md). Cột cuối chỉ cách đối chiếu. Các truy vấn Q1–Q8 và A1–A7 thuộc [bộ script SQL](../../load-tests/sql/README.md), chỉ kiểm tra một phần của từng luồng.

| Yêu cầu | Dữ liệu và cơ chế | Cách đối chiếu |
|---|---|---|
| `FR-01–FR-04`, `BR-01–BR-03` | `GUEST` đăng ký `USER`. `users` và `email_verifications` lưu trạng thái xác minh và mã băm. | Đăng ký, nhận OTP qua Mailpit, xác minh bằng mã và mật khẩu rồi đăng nhập. |
| `FR-05–FR-06`, `FR-08–FR-09`, `BR-04`, `BR-19` | `password_resets` lưu mã băm đặt lại mật khẩu, cấp cho cả tài khoản chưa xác minh. Đặt lại thành công thì xác minh email. `token_version` và `refresh_tokens` ràng buộc [phiên](../../docs-improvement/09-security-architecture.md#xác-thực-và-phiên) với tài khoản. Phiên `ADMIN` có hạn 12 giờ và 30 phút không hoạt động. | Thử lại phiên cũ sau khi đăng xuất, đổi hoặc đặt lại mật khẩu. `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest`. |
| `FR-07`, `BR-04` | Cập nhật tên và số điện thoại trên `users`, giữ nguyên email và vai trò. | Đọc lại `GET /api/users/me` sau khi cập nhật. |
| `FR-10`, `BR-04`, `BR-15` | `ADMIN` cần mã thiết lập cho lần đầu, phải xác nhận TOTP và đăng nhập lại. Ứng dụng khóa TOTP sau 5 lần sai. V1 thu hồi phiên khi đổi yếu tố và chặn tài khoản ứng dụng cấp quyền ADMIN. V5 ghi nhật ký khi đổi vai trò bằng SQL. | `AdminEnrollmentIntegrationTest`, `FlywaySchemaIntegrationTest`, `MigrationPreflightIntegrationTest`. |
| `FR-11–FR-13` | LC-09 tra địa điểm trong `catalogue`. LC-10 của `discovery` lấy ID tuyến từ `catalogue` và chuyến còn ghế từ `reservation`. | Tra cứu địa điểm, thử tìm chuyến có và không lọc (Q1, Q2), mở chi tiết. |
| `FR-14–FR-16`, `BR-09–BR-11`, `BR-16`, `BR-18` | `booking_idempotency`, `trips.available_seats` và `bookings` thay đổi trong cùng giao dịch. Hết hạn giữ chỗ phải hoàn ghế. | Gửi lại cùng khóa, tranh ghế cuối, kiểm tra rollback và quá hạn (Q4, Q6). |
| `FR-17–FR-18`, `BR-05`, `BR-12` | `USER` chỉ thao tác với vé của mình. LC-21 kiểm tra quyền và mốc báo trước trên vé. LC-17 trả ghế đúng một lần. | `TripBookingIntegrationTest`, lịch sử vé (Q3) và số ghế đã lấy (Q4). |
| `FR-19–FR-22`, `BR-06–BR-08`, `BR-14` | Khóa duy nhất bảo vệ tên, email, tuyến và biển số. [CatalogueUsageGuard](../../docs-improvement/03-system-architecture.md#332-ranh-giới-và-giao-tiếp-giữa-các-module) kiểm tra các chuyến liên quan đến nhà xe, phương tiện hoặc tuyến. | Kiểm thử quản lý nhà xe, địa điểm, tuyến và phương tiện. |
| `FR-23`, `BR-13`, `BR-15`, `BR-17`, `BR-20` | GiST ngăn trùng lịch xe. Giờ đi và đến theo `Asia/Ho_Chi_Minh`. Hủy chuyến đưa vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và ghi job email cùng audit. | `AdminManagementIntegrationTest`, vòng đời chuyến (Q5), email (Q7) và danh sách chuyến (A5–A7). |
| `FR-24`, `BR-05`, `BR-13`, `BR-15` | `ADMIN` tra cứu booking theo bộ lọc và ghi nhận `REFUNDED` sau khi hoàn tiền bên ngoài. | [Luồng trình duyệt trên DB tạm](../../frontend/local.e2e.cjs) và lọc booking (A1–A4). |
| `FR-25`, `BR-15` | [Nhật ký](../../docs-improvement/09-security-architecture.md#nhật-ký-bảo-mật) ghi cùng giao dịch nghiệp vụ hoặc ghi riêng một số lần từ chối. | [Giao dịch và quyền](#tính-toàn-vẹn-của-nhật-ký-kiểm-toán), [bộ lọc nhật ký](../../docs-improvement/07-deployment-and-operations.md#tra-cứu-nhật-ký-kiểm-toán) (Q8) và [kiểm thử quyền, khoảng thời gian](java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java). |
| `FR-26` | Dashboard tổng hợp số lượng bản ghi danh mục, chuyến và booking theo trạng thái, kể cả trạng thái có số đếm bằng 0. | [Đối chiếu số đếm với DB và kiểm tra quyền](java/com/example/busbooking/api/AdminConsoleIntegrationTest.java) và [kiểm tra trên trình duyệt](../../frontend/admin.browser.test.cjs). |

</details>

## Kiến trúc và phục hồi

### Kiểm tra ranh giới 9 module

| Phép kiểm tra | Kết quả |
|---|---|
| [Spring Modulith](java/com/example/busbooking/architecture/ModularityTests.java) và [ArchUnit](java/com/example/busbooking/architecture/ArchitectureRulesTest.java) | Nhận diện đủ 9 module và kiểm tra các phụ thuộc được phép. Các thành phần chuyến và đặt vé cùng thuộc `reservation`. |
| [Kiểm tra JAR](../../load-tests/runner/bbtest/architecture.py) | Duyệt 375 lớp của JAR `9a6b0ab6`. Đủ 9 module. Không phát hiện tham chiếu gói trái quy định trong constant pool. |
| [Dashboard](java/com/example/busbooking/reporting/ReportingModuleTest.java) | `reporting` tổng hợp dữ liệu danh mục và phân biệt số chuyến với số vé có cùng tên trạng thái. |

### Kiểm thử phục hồi và phiên local

<details>
<summary>Kết quả Maven, HTTP, Mailpit và bộ công cụ kiểm tải theo phiên bản</summary>

| Bộ kiểm thử local | Kết quả |
|---|---|
| Maven `verify` · JAR `9a6b0ab6` | 592 đạt, 0 lỗi, 1 bỏ qua trong 593 ca. `RedisRateLimitIntegrationTest` cần Redis riêng. |
| Hợp đồng HTTP · JAR `9a6b0ab6` | 47/47 ca trong [ErrorContractTest](java/com/example/busbooking/api/ErrorContractTest.java) và [PoolTimeoutContractTest](java/com/example/busbooking/api/PoolTimeoutContractTest.java), đã tính trong Maven `verify`. |
| HTTP và Mailpit · `1d45844` | 4/4 ca đạt, gồm 20 đăng ký và thử gửi bù. |
| Công cụ kiểm tải · `1d45844` | 108/108 ca kiểm thử runner và 41/41 ca kiểm thử so sánh. Đây là kiểm thử công cụ, không phải lượt đo hiệu năng. |

</details>

[Kiểm thử tích hợp qua HTTP](../../load-tests/tools/recovery/check_asr_recovery.py) dùng JDK 21, PostgreSQL 16.4 với ICU và Mailpit 1.32.0 trên loopback. Mỗi lần chạy tạo cụm DB riêng, không khôi phục snapshot giữa các bước. JAR local kiểm thử mất kết nối trên mã nguồn của `1d45844` có SHA-256 `9a6b0ab6172be3fc5f13cd63a626d3d54c16c25e3c5a5e8d45bf4775c0c9c6be`.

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
| Thu hồi quyền ADMIN | Đăng nhập bằng TOTP, đọc API quản trị thành công trên cả hai JVM. Sau thao tác thu hồi bằng SQL của [admin-account.sql](../../deploy/admin-account.sql), cả hai từ chối truy cập và làm mới phiên cũ. |

[Bộ xử lý lỗi](../main/java/com/example/busbooking/platform/api/ApiErrorWriter.java) nhận diện `SQLSTATE 08006` khi xác thực JWT và khi xử lý nghiệp vụ. Nếu Hibernate hoàn tác trên kết nối đã đóng, API vẫn trả 503 dù lỗi hoàn tác che mất mã `57P01`. Các lỗi này không làm tăng bộ đếm hết thời gian chờ lấy kết nối.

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
| [Đăng ký qua HTTP](java/com/example/busbooking/api/AuthLiveHttpSmokeIT.java) | 20 yêu cầu tuần tự, bật outbox và nâng giới hạn đăng ký lên 30 trong môi trường kiểm thử. Mailpit nhận đúng một OTP mỗi địa chỉ. P95 theo thứ hạng gần nhất đạt 1,035 giây. |
| [Mất phản hồi SMTP](java/com/example/busbooking/notification/internal/SmtpDeliveryTest.java) | Ngắt phản hồi `250` sau khi Mailpit đã nhận thư hủy chuyến. Sau ba lần gọi worker, hộp thư có một bản. Tác vụ chờ đối soát. Phản hồi từ chối `451` vẫn cho phép thử lại. |
| Dừng đột ngột JVM | Dừng sau khi nhận việc và trước lời chào SMTP. Chạy lại JAR trên cùng DB, không chỉnh lease. Mailpit nhận một OTP, ghi nhận hoàn tất sau 61,33 giây tính từ khi dừng. 10.000 lượt giữ chỗ quá hạn tạo lúc ứng dụng dừng được thu hồi sau 14,01 giây tính từ khi khởi động lại. |
| [SMTP từ chối lô đầu](java/com/example/busbooking/notification/SmtpMailpitSmokeIT.java) | Thử lại 8 OTP và 2 thư hủy chuyến. Mailpit nhận đủ 20 OTP và 40 thư hủy chuyến, mỗi địa chỉ một thư. P95 hàng đợi là 6,41 giây cho OTP và 7,41 giây cho thư hủy chuyến. |
| [Mất xác nhận sau khi gửi](java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) | Giả lập lỗi ghi kết quả tạm thời, chỉ ghi lại DB. Khi worker dừng hai lần ngay sau khi gửi thư hủy chuyến, bộ gửi giả nhận hai lần cùng định danh. Lượt nhận thứ ba chuyển sang đối soát. |
| [Worker ngừng chạy](java/com/example/busbooking/platform/internal/config/WorkerWatchdogTest.java) | Đồng hồ giả lập đạt 180 giây, log báo ngừng một lần rồi báo phục hồi. |
| [Thu hồi ghế](../main/java/com/example/busbooking/reservation/internal/persistence/SpringDataBookingRepository.java) | Chạy trực tiếp truy vấn trên 10.000 lượt giữ quá hạn của 250 chuyến. Trả đủ 10.000 ghế trong 361 ms, chạy lại trả 0 ghế. Giao dịch kiểm thử được rollback. |
| Một chuyến bị khóa trong 4 giây | Trên DB kiểm thử riêng, `SKIP LOCKED` bỏ qua chuyến bận, trả 9.960 ghế trên 249 chuyến. Chạy lại sau khi nhả khóa trả nốt 40 ghế. Chưa đo độ trễ API đặt vé đồng thời. |
| Gửi bù thư hủy chuyến | [NotificationQueueIntegrationTest](java/com/example/busbooking/notification/internal/NotificationQueueIntegrationTest.java) mô phỏng gián đoạn 7 ngày. Thư lỗi giữ payload mã hóa và chỉ được xếp lại một lần cho mỗi lần thất bại. |

</details>

### Nâng cấp cơ sở dữ liệu và quyền quản trị

**Đối chiếu schema trên PostgreSQL 16.** Hai DB trống được tạo độc lập từ 14 migration tại `1b0082c` và [5 migration theo module](../../docs-improvement/04-database-design.md#41-tổng-quan). Dùng cùng tài khoản chủ sở hữu và cùng role ứng dụng tách biệt. Hai bản `pg_dump --schema-only` khớp sau khi loại `public.flyway_schema_history`, chuẩn hóa xuống dòng và bỏ mã ngẫu nhiên của `\restrict` và `\unrestrict`. Phép so sánh bao gồm quyền, hàm và trigger. Lịch sử Flyway cũ vẫn không tương thích với bộ mới.

<details>
<summary>Kiểm thử Flyway, quyền quản trị và lần chuyển đổi trên Render với Neon</summary>

| Bài kiểm thử | Điều kiện được kiểm tra |
|---|---|
| [`MigrationPreflightIntegrationTest`](java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Sai mật khẩu runtime, thiếu quyền migration, dùng chung tài khoản ở production, cấp thừa quyền sửa audit và cấp `UPDATE (role_id)` trên `users` đều bị từ chối. Với role ứng dụng tách biệt, thêm ADMIN và đổi `role_id` bị từ chối, mọi cột ứng dụng cần ghi vẫn cập nhật được, thay đổi vai trò bằng role chủ sở hữu sinh `admin.role_changed`. |
| [`FlywaySchemaIntegrationTest`](java/com/example/busbooking/integration/FlywaySchemaIntegrationTest.java) | Cài DB trống, chạy lại, từ chối checksum sai và thu hồi phiên khi đổi yếu tố TOTP. Kiểm tra giá trị mặc định, chỉ mục, rollback phiên bản danh mục và khôi phục thư hủy chuyến. |
| [`AdminEnrollmentIntegrationTest`](java/com/example/busbooking/integration/AdminEnrollmentIntegrationTest.java) | Cấp quyền, thiết lập lại 2FA, khôi phục và thu hồi quyền phải vô hiệu hóa phiên cũ. V1 yêu cầu mã thiết lập do người vận hành cấp cho lần đầu bật 2FA. |

**Triển khai trên Render với Neon**

- Khi khởi động lại với DB V1–V5, bản `0b269b8` dùng V1–V14 dừng vì `Migration checksum mismatch`. API gián đoạn trong lúc chờ bản mới.
- Bản `9746723` xác thực đủ 5 migration. API và web lên `Live`. Kiểm tra `/readyz` và tìm chuyến trực tiếp qua API cũng như qua web trả `200`.
- Đợt này tạo lại DB demo, giữ tài khoản `ADMIN` và nạp lại dữ liệu mẫu. Lần triển khai này chưa kiểm tra quay lui có bảo toàn giao dịch trên Neon.

</details>

### Chuyển phiên bản và phục hồi local

[Kiểm thử chuyển phiên bản](../../load-tests/tools/recovery/check_asr_transition.py) chỉ tạo và dọn cụm PostgreSQL 16.4 tạm với dữ liệu giả lập. DB local đang dùng và Neon không cần chạy lại migration. Bản `b930d98` dùng 14 migration (JAR `eb4162fc`). Nhánh `dev` tại `c4a0944` dùng lại JAR `007bf3bc` của `a523a90` vì `src/main` và `pom.xml` không đổi.

<details>
<summary>Đổi cấu hình, chuyển phiên bản, sao lưu và phục hồi</summary>

| Tình huống | Kết quả |
|---|---|
| Thay đổi cấu hình | Đổi `booking.hold-minutes` từ 10 lên 15. Vé đã giữ vẫn có hạn 10 phút. Chỉ đổi cổng SMTP từ Mailpit sang aiosmtpd, đăng ký và xác minh OTP thành công trên cả hai. |
| [Chuyển phiên bản và quay lui](../../docs-improvement/07-deployment-and-operations.md#quay-lui-phiên-bản-rollback) | Dừng API và worker trước khi sao lưu. Tạo DB mới bằng Flyway của bản đích, chỉ chuyển dữ liệu nghiệp vụ và audit. V1–V14 → V1–V5 mất 39,75 giây, chiều ngược lại mất 38,72 giây, tính tới khi kiểm tra lại API, email và hoàn tiền. |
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
| [Quyền trên bảng](java/com/example/busbooking/audit/internal/MigrationPreflightIntegrationTest.java) | Tài khoản runtime riêng không thể sửa, xóa, truncate hay drop bảng, kể cả với sự kiện 91 ngày tuổi. Chủ bảng xóa được sự kiện này. Backend từ chối khởi động nếu tài khoản runtime được cấp thêm `DELETE`. |
| [Ghi audit thất bại](java/com/example/busbooking/audit/internal/AuditFailureRollsBackChangeIntegrationTest.java) | Lỗi khi gọi `record` khiến thao tác vô hiệu hóa nhà xe rollback hoặc đăng nhập không tạo được phiên. |
| [Rollback và dữ liệu nhạy cảm](java/com/example/busbooking/audit/internal/AuditTrailIntegrationTest.java) | Khi giao dịch rollback, PostgreSQL không lưu sự kiện từ `record`. `recordOutcome` ghi được kết quả trong giao dịch riêng. Test đăng nhập thất bại xác nhận nhật ký không chứa email thô. |

### Đối chiếu Java với schema

[Quyền sở hữu bảng](../../docs-improvement/04-database-design.md#41-tổng-quan) và [bảng ánh xạ thành phần logic](../../docs-improvement/06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) xác định module xử lý từng lỗi. Bảng sau liên kết các rủi ro với mã nguồn và [kiểm thử tích hợp](java/com/example/busbooking/integration).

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

[ConstraintViolations](../main/java/com/example/busbooking/platform/api/ConstraintViolations.java) đọc trường `constraint` trong lỗi PostgreSQL qua chuỗi nguyên nhân. Cách này xử lý cả SQLSTATE `23P01` khi Hibernate không trích được tên ràng buộc. Nếu không có tên phù hợp, adapter ném lại lỗi gốc.

| Adapter | Tên ràng buộc hoặc chỉ mục được nhận diện |
|---|---|
| `BusOperatorRepositoryAdapter` | `uk_bus_operators_normalized_name`, `uk_bus_operators_normalized_email` |
| `LocationRepositoryAdapter` | `uk_locations_normalized_identity` |
| `RouteRepositoryAdapter` | `uk_routes_origin_destination` |
| `VehicleRepositoryAdapter` | `uk_vehicles_license_plate` |
| `TripRepositoryAdapter` | `trips_vehicle_schedule_no_overlap` |

</details>

## Đối chiếu tiêu chuẩn

Nhóm tự đánh giá **54 tiêu chí** theo các tiêu chuẩn và hướng dẫn dưới đây. Phạm vi này rộng hơn [30 tiêu chí nghiệm thu ASR](../../docs-improvement/08-verification-and-validation.md#84-ma-trận-nghiệm-thu-asr-asr-acceptance-matrix). Kết quả tự đánh giá không thay thế chứng nhận độc lập.

| Tiêu chuẩn | Đáp ứng | Đáp ứng một phần | Không áp dụng |
|---|---:|---:|---:|
| [ISO/IEC 25010:2023](#isoiec-250102023) | 7 | 1 | 1 |
| [OWASP API Security Top 10 (2023)](#owasp-api-security-top-10-2023) | 7 | 1 | 2 |
| [OWASP ASVS v4.0.3 (Levels 1–2)](#owasp-asvs-v403-levels-12) | 12 | 1 | 1 |
| [NIST SP 800-63B](#nist-sp-800-63b) | 8 | 1 | 0 |
| [RFC 7519, RFC 8725, RFC 6238 & RFC 9110](#rfc-7519-rfc-8725-rfc-6238--rfc-9110) | 7 | 0 | 1 |
| [ISTQB CT-PT & ISO/IEC 25023](#istqb-ct-pt--isoiec-25023) | 4 | 0 | 0 |
| **Tổng** | 45 | 4 | 5 |

<details>
<summary>Nguồn tiêu chuẩn và đặc tả</summary>

- [Nguồn tham chiếu kiểm tải (ISO và ISTQB)](../../docs-improvement/08-verification-and-validation.md#83-đánh-giá-hiệu-năng-performance-evaluation)
- [OWASP API Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x00-header/)
- [OWASP ASVS v4.0.3 (L1–L2)](https://owasp.org/www-project-application-security-verification-standard/)
- [NIST SP 800-63B](https://pages.nist.gov/800-63-3/sp800-63b.html)
- [RFC 7519](https://datatracker.ietf.org/doc/html/rfc7519)
- [RFC 8725](https://datatracker.ietf.org/doc/html/rfc8725)
- [RFC 6238](https://datatracker.ietf.org/doc/html/rfc6238)
- [RFC 9110](https://datatracker.ietf.org/doc/html/rfc9110)
- [OpenAPI 3](https://spec.openapis.org/oas/latest.html)

</details>

### ISO/IEC 25010:2023

<details>
<summary>Hiệu năng còn giới hạn ở S8 · Xem 9 tiêu chí</summary>

| Đặc tính | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Phù hợp chức năng | Đáp ứng | Kiểm thử tích hợp, kiểm thử HTTP và SMTP chạy thật, kiểm thử giao diện trên trình duyệt. Xem [kiểm thử tự động](#ci-trên-nhánh-dev) và [kiểm chứng nghiệp vụ](#nghiệp-vụ-và-tính-nhất-quán). |
| Hiệu quả hiệu năng | Đáp ứng một phần | [Tải cố định](../../load-tests/RESULTS.md#tải-cố-định-trên-phase-2) đạt 12/12 lượt, gồm [3/3 cặp tranh ghế](../../load-tests/RESULTS.md#giữ-ghế-trên-chuyến-thường-asr-02). [S8](../../load-tests/RESULTS.md#s8--khả-năng-mở-rộng) trên `370ee33` đạt 23/24, chạy riêng 20 giữ ghế/s đạt 3/3. [S6](../../load-tests/RESULTS.md#s5s7--tải-dài-ngưỡng-tải-và-phục-hồi) xác nhận 264–277 VU trên Kaggle. |
| Tương thích | Đáp ứng | API REST/JSON có đặc tả OpenAPI 3 đầy đủ. Hệ thống chạy được bằng Docker Compose và trên Render. |
| Khả năng tương tác | Đáp ứng | Giao diện phủ các luồng tìm chuyến, giữ và quản lý vé, tài khoản, 2FA và quản trị. Tuân theo các yêu cầu WCAG 2.1 AA về điều hướng, nhãn và độ tương phản. |
| Độ tin cậy | Đáp ứng | Khóa chống gửi trùng, ràng buộc chống trùng lịch xe, hàng đợi thư ghi cùng giao dịch nghiệp vụ, vòng đời giữ chỗ và hoàn tiền. Đối soát không phát hiện lệch ghế hay doanh thu. |
| Bảo mật | Đáp ứng | Phiên ngắn hạn có thu hồi, 2FA bắt buộc cho quản trị, giới hạn số lần thử, nhật ký kiểm toán chỉ thêm. Chi tiết ở [chương 09](../../docs-improvement/09-security-architecture.md). |
| Khả năng bảo trì | Đáp ứng | 9 module với ranh giới được kiểm tra tự động trong CI, migration theo module. |
| Tính linh hoạt | Đáp ứng | Cấu hình qua biến môi trường, bộ đếm giới hạn tần suất chạy trong bộ nhớ hoặc Redis, các cấu hình Compose mở rộng cho nhiều backend và HTTPS. |
| An toàn | Không áp dụng | Hệ thống bán vé không điều khiển thiết bị vật lý. |

</details>

### OWASP API Security Top 10 (2023)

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

### OWASP ASVS v4.0.3 (Levels 1–2)

<details>
<summary>V13 chưa xác minh giới hạn JSON trên API trực tiếp và Render · Xem 14 tiêu chí</summary>

| Nhóm yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| V1: Kiến trúc và mô hình mối đe dọa | Đáp ứng | Ranh giới module và quy tắc kiến trúc được kiểm tra trong CI. Mô hình mối đe dọa ở [chương 09](../../docs-improvement/09-security-architecture.md). |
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

### NIST SP 800-63B

<details>
<summary>Xác thực đa yếu tố cho ADMIN đáp ứng một phần · Xem 9 tiêu chí</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Độ dài tối thiểu, không ép thành phần | Đáp ứng | Mật khẩu mới 12–128 ký tự, không yêu cầu chữ hoa hay ký tự đặc biệt. |
| Hỗ trợ mật khẩu dài, không cắt bớt | Đáp ứng | Chấp nhận tới 128 ký tự Unicode. Băm SHA-256 trước BCrypt nên không bị cắt. |
| Chặn mật khẩu phổ biến | Đáp ứng | Từ chối khoảng 10.000 mật khẩu phổ biến khi đăng ký, đổi và đặt lại mật khẩu. |
| Hàm băm chậm có salt | Đáp ứng | BCrypt cost 10 có salt. |
| Giới hạn số lần thử | Đáp ứng | Giới hạn theo IP cho API xác thực và theo tài khoản cho đăng nhập, đổi mật khẩu và 2FA ([bảng giới hạn](../../docs-improvement/09-security-architecture.md#giới-hạn-tần-suất)). |
| Không ép đổi mật khẩu định kỳ | Đáp ứng | Mật khẩu không có hạn dùng. |
| Mã gửi qua kênh ngoài | Đáp ứng | Mã 8 số ngẫu nhiên, hạn 10 phút, tối đa 5 lần sai, lưu dạng HMAC và so sánh thời gian hằng. |
| MFA (AAL2) cho tài khoản đặc quyền | Đáp ứng một phần | ADMIN phải bật TOTP và đăng nhập lại mới dùng được quyền quản trị. Mỗi mã chỉ dùng một lần. Khóa 1 giờ sau 5 lần sai. Khôi phục 2FA [cần người vận hành](../../docs-improvement/07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration) và thao tác quản trị chưa yêu cầu xác thực lại. |
| Thời hạn phiên và TLS | Đáp ứng | Access token 15 phút. Phiên `ADMIN` tối đa 12 giờ và 30 phút không hoạt động. Thu hồi khi đăng xuất hoặc đặt lại mật khẩu; TLS 1.2/1.3 với HSTS. |

</details>

### RFC 7519, RFC 8725, RFC 6238 & RFC 9110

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

### ISTQB CT-PT & ISO/IEC 25023

<details>
<summary>Loại kiểm thử, SLO, phép đo và công cụ · Xem 4 tiêu chí</summary>

| Yêu cầu | Đánh giá | Cơ sở đánh giá |
|---|---|---|
| Loại kiểm thử | Đáp ứng | [Kế hoạch kiểm thử hiệu năng](../../load-tests/TEST-PLAN.md#72-các-loại-kiểm-thử) phân biệt tải dự kiến, tranh ghế, khả năng mở rộng, ngưỡng tải, tải đột biến và tải dài. Smoke kiểm tra môi trường. Phục hồi được đo sau quá tải. |
| Mục tiêu độ trễ và lỗi | Đáp ứng | [ASR-03](../../docs-improvement/02-architecture-drivers.md#asr-03--khả-năng-đáp-ứng-và-mở-rộng) đặt SLO nội bộ. [Cấu hình](../../load-tests/config/acceptance.yaml) dùng P95 đọc ≤ 300 ms, ghi ≤ 500 ms và lỗi ngoài dự kiến ≤ 0,1%. |
| Phép đo hiệu năng | Đáp ứng | [Quy tắc đo](../../load-tests/TEST-PLAN.md#78-chỉ-số-hiệu-năng) tách độ trễ, thông lượng, tài nguyên và năng lực phục vụ. [Kết quả so sánh theo cặp](../../load-tests/RESULTS.md#đối-chiếu-hiệu-năng-phase-1-và-phase-2) chỉ áp dụng cho phiên bản và môi trường đã đo. |
| Kiểm tra bộ công cụ | Đáp ứng | [CI](../../.github/workflows/ci.yml) chạy kiểm thử bộ phát tải. [Quy trình Kaggle](../../load-tests/README.md#2-chạy-trên-kaggle) cần chạy riêng để đánh giá ứng dụng. |

</details>
