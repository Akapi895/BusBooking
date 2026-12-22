# 9. Kiến trúc bảo mật (Security Architecture)

- [9.1. Phạm vi và yêu cầu](#91-phạm-vi-và-yêu-cầu-scope-and-requirements)
- [9.2. Ranh giới tin cậy và mối đe dọa chính](#92-ranh-giới-tin-cậy-và-mối-đe-dọa-chính-trust-boundaries-and-key-threats)
- [9.3. Biện pháp đã áp dụng](#93-biện-pháp-đã-áp-dụng-security-controls)
- [9.4. Tiêu chuẩn áp dụng](#94-tiêu-chuẩn-áp-dụng-standards)

## 9.1. Phạm vi và yêu cầu (Scope and Requirements)

Chương này mô tả bảo mật ở tầng ứng dụng và cấu hình triển khai do dự án quản lý, trên Docker Compose và Render. Bảo mật hạ tầng của Render, Neon và nhà cung cấp SMTP, chống DDoS và thanh toán trực tuyến nằm ngoài phạm vi. Thiết kế giả định máy chủ triển khai, người vận hành cơ sở dữ liệu và hộp thư của người dùng được tin cậy.

Yêu cầu bảo mật xuất phát từ [ASR-04](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập), [ASR-08](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu) và các [quy tắc nghiệp vụ](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules).

| Yêu cầu                                                                     | Nguồn          | Đáp ứng tại                       |
| --------------------------------------------------------------------------- | -------------- | --------------------------------- |
| Chỉ tài khoản đã xác minh email được đăng nhập, mật khẩu chỉ lưu dạng băm   | BR-01, BR-02   | [Xác thực](#xác-thực-và-phiên)    |
| Mã gửi qua email dùng một lần, có hạn và giới hạn số lần nhập sai           | BR-03          | [Xác thực](#xác-thực-và-phiên)    |
| Phiên có thời hạn và thu hồi được trên mọi thiết bị                         | BR-04, BR-19   | [Phiên](#xác-thực-và-phiên)       |
| ADMIN phải bật 2FA, người dùng không tự nâng được quyền                     | BR-04, BR-05   | [Phân quyền](#phân-quyền)         |
| USER chỉ thao tác được với vé của mình                                      | BR-05          | [Phân quyền](#phân-quyền)         |
| Giới hạn tần suất nhất quán khi chạy nhiều instance                         | ASR-04         | [Chống lạm dụng](#chống-lạm-dụng) |
| Bảo vệ mật khẩu, OTP và token khi lưu trữ, loại thông tin nhạy cảm khỏi log | ASR-04, ASR-08 | [Bảo vệ dữ liệu](#bảo-vệ-dữ-liệu) |
| Ghi nhật ký thao tác nhạy cảm và giữ ít nhất 90 ngày                        | BR-15, ASR-08  | [Nhật ký](#nhật-ký-bảo-mật)       |

Kết quả kiểm chứng và phạm vi đo nằm trong [ma trận ASR](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr).

## 9.2. Ranh giới tin cậy và mối đe dọa chính (Trust Boundaries and Key Threats)

Server không tin dữ liệu từ trình duyệt. Mọi request tới API đi qua security filter chain trước khi vào chức năng nghiệp vụ. Backend truy cập PostgreSQL bằng tài khoản có quyền giới hạn, tách khỏi tài khoản chủ sở hữu dùng cho migration và cấp quyền ADMIN. Cổng Actuator chỉ dành cho mạng quản trị nội bộ. [Sơ đồ luồng dữ liệu bảo mật](diagrams/security-dfd/README.md) thể hiện đầy đủ các vùng, ranh giới và luồng.

Các mối đe dọa được phân tích theo STRIDE trên sơ đồ này. Bảng dưới tóm tắt những nhóm chính.

| Mối đe dọa                                         | STRIDE                                         | Cách xử lý                                                                      |
| -------------------------------------------------- | ---------------------------------------------- | ------------------------------------------------------------------------------- |
| Dò mật khẩu, mã email hoặc mã TOTP                 | Spoofing                                       | Giới hạn tần suất, giới hạn số lần nhập sai, khóa TOTP                          |
| Chiếm hoặc dùng lại phiên                          | Spoofing, Elevation of Privilege               | Access token ngắn hạn, refresh token xoay vòng, thu hồi phiên phía server       |
| Truy cập vé của người khác hoặc chức năng quản trị | Elevation of Privilege, Information Disclosure | Từ chối mặc định, kiểm tra vai trò, 2FA và chủ vé                               |
| SQL injection, sửa giá vé, bán vượt số ghế         | Tampering                                      | Truy vấn tham số hóa, server quyết định giá, trừ ghế bằng cập nhật có điều kiện |
| Làm quá tải API xác thực hoặc đặt vé               | Denial of Service                              | Giới hạn tần suất, số phép BCrypt và số yêu cầu đồng thời                       |
| Lộ bí mật từ database, email outbox hoặc log       | Information Disclosure                         | Băm hoặc mã hóa bí mật, thay email trong audit log bằng mã tham chiếu           |
| Backend bị xâm nhập rồi tự cấp quyền ADMIN         | Elevation of Privilege                         | Tài khoản ứng dụng có quyền tối thiểu, trigger chặn đổi vai trò                 |
| Chối bỏ thao tác hoặc sửa nhật ký                  | Repudiation, Tampering                         | Audit log chỉ cho phép ghi thêm, ghi cùng giao dịch nghiệp vụ                   |

## 9.3. Biện pháp đã áp dụng (Security Controls)

### Xác thực và phiên

- **Mật khẩu** - Dài 12-128 ký tự, không thuộc danh sách khoảng 10.000 mật khẩu phổ biến. Hệ thống băm SHA-256 rồi BCrypt (cost 10). Đăng nhập với email không tồn tại vẫn so khớp hash giả để cân bằng thời gian phản hồi.
- **Mã qua email** - Mã xác minh và mã đặt lại mật khẩu gồm 8 chữ số, hạn 10 phút, tối đa 5 lần sai, gửi lại sau ít nhất 60 giây. Đăng ký, gửi lại mã và quên mật khẩu trả cùng phản hồi dù email đã có tài khoản hay chưa.
- **2FA cho ADMIN** - Dùng TOTP, mỗi mã chỉ dùng một lần. Sai 5 lần liên tiếp thì khóa 1 giờ. Thiết lập lần đầu cần mã do người vận hành cấp, hạn 24 giờ ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)).
- **Token** - Access JWT ký HS256, hạn 15 phút. Refresh token xoay vòng, đặt trong cookie `HttpOnly`, `SameSite=Strict`, thêm `Secure` ngoài `dev`. Làm mới phiên và đăng xuất bằng cookie yêu cầu CSRF token. Dùng lại refresh token đã xoay sẽ thu hồi mọi phiên ([ADR-011](adr/ADR-011-secure-browser-sessions.md)).
- **Thời hạn và thu hồi** - Phiên USER tối đa 7 ngày, phiên ADMIN tối đa 12 giờ và kết thúc sau 30 phút không làm mới. Mỗi request đối chiếu `token_version` trong database, nên đăng xuất, đổi mật khẩu hoặc thay đổi quyền có hiệu lực ngay trên mọi instance.
- **Cảnh báo** - Gửi email khi mật khẩu thay đổi, khi 2FA được bật hoặc thay thiết bị, và khi TOTP bị khóa.

Bằng chứng: [hợp đồng xác thực](08-verification-and-validation.md#hợp-đồng-openapi-của-luồng-xác-thực), [email và giới hạn tần suất](08-verification-and-validation.md#email-xác-thực-và-giới-hạn-tần-suất).

### Phân quyền

- **Theo route** - Mỗi route khai báo quyền, route không khai báo bị từ chối. `/api/admin/**` chỉ dành cho ADMIN đã bật 2FA. Xem [ma trận quyền](05-api-design.md#ma-trận-quyền-tổng-quát).
- **Theo vé** - Service và câu truy vấn đều kiểm tra chủ vé. Vé của tài khoản khác trả `404` như vé không tồn tại.
- **Cấp quyền ADMIN** - Không có API đổi vai trò. Người vận hành dùng [script SQL](../deploy/admin-account.sql), thu hồi phiên và ghi audit trong cùng giao dịch ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)).
- **Tại database** - Tài khoản ứng dụng không có quyền sửa `role_id`. Trigger chặn việc tạo ADMIN hoặc đổi vai trò bằng tài khoản này.

Bằng chứng: [nâng cấp cơ sở dữ liệu và quyền quản trị](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị).

### Đầu vào và nghiệp vụ

- **Kiểm tra đầu vào** - DTO có kiểu, từ chối trường lạ và enum dạng số. SQL dùng truy vấn tham số hóa.
- **Giá và tồn ghế** - Giá lấy từ chuyến, không nhận từ client. Trừ ghế bằng một câu `UPDATE` có điều kiện, kèm ràng buộc `CHECK` trong database ([ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md)).
- **Phản hồi lỗi** - Trả `ApiError` kèm mã yêu cầu, không chứa stack trace hay câu SQL.

Bằng chứng: [đặt vé và quản lý chuyến](08-verification-and-validation.md#đặt-vé-và-quản-lý-chuyến).

### Chống lạm dụng

- **Giới hạn tần suất** - Các API xác thực giới hạn theo IP từ 5 đến 20 lượt mỗi phút. Đăng nhập, đổi mật khẩu và thiết lập 2FA còn giới hạn 5 lượt mỗi phút cho từng tài khoản. Khi chạy nhiều instance, bộ đếm dùng chung trên Redis. Xem [bảng giới hạn](05-api-design.md#531-authentication).
- **BCrypt** - Giới hạn số phép chạy đồng thời và số request chờ, vượt mức trả `503` ([ADR-009](adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt)).
- **Đặt vé** - Mỗi tài khoản giữ tối đa 10 ghế trên một chuyến và có tối đa 2 yêu cầu đồng thời trên mỗi instance ([ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md)).
- **API đọc công khai** - Mỗi trang tối đa 100 dòng. Truy vấn chuyến dùng tối đa 60% connection pool.
- <a id="97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions"></a>**Kích thước request** - Nginx của dự án giới hạn 1 MiB. Request gửi thẳng tới API không qua giới hạn này, và ngưỡng trên Render chưa được xác minh ([kiểm tra](08-verification-and-validation.md#giới-hạn-thân-yêu-cầu-http)).

### Bảo vệ dữ liệu

- **Lưu trữ** - Mã email lưu dạng HMAC-SHA256. Refresh token và mã thiết lập 2FA lưu dạng SHA-256. Secret TOTP và nội dung email chờ gửi được mã hóa AES-256-GCM.
- **Khóa bí mật** - `JWT_SECRET`, `EMAIL_OTP_SECRET` và `OTP_OUTBOX_SECRET` cấp từ bên ngoài repository, kiểm tra định dạng và độ dài khi khởi động ([7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật)).
- **Đường truyền** - HTTPS dùng TLS 1.2/1.3 với HSTS ở [overlay TLS](../deploy/compose.tls.yaml). Render phục vụ qua HTTPS và kết nối Neon với `sslmode=require`. Ngoài `dev`, SMTP từ xa bắt buộc STARTTLS.
- **Nội dung email** - Bị xóa khi gửi xong hoặc hết lượt thử. Riêng thư hủy chuyến gửi lỗi giữ bản mã hóa để đối soát ([ADR-005](adr/ADR-005-use-transactional-email-outbox.md)).

### Nhật ký bảo mật

<a id="ghi-nhật-ký-và-giám-sát-bảo-mật-security-logging-and-monitoring"></a>

- **Audit log** - `audit.audit_log` ghi các thao tác quản trị, xác nhận, hủy và hoàn tiền vé, thay đổi phiên và thông tin xác thực, cùng giao dịch với thao tác đó. Lần đăng nhập và làm mới phiên bị từ chối cũng được ghi.
- **Chống sửa đổi** - Tài khoản ứng dụng chỉ được đọc và thêm. Trigger chặn sửa và chặn xóa sự kiện chưa đủ 90 ngày ([ADR-006](adr/ADR-006-isolate-audit-schema.md)).
- **Security log** - `security-audit.log` ghi request bị từ chối (`401`, `403`, `429` theo IP) kèm địa chỉ IP.
- **Riêng tư** - Audit log lưu mã tham chiếu băm thay cho email.

Bằng chứng: [tính toàn vẹn của nhật ký kiểm toán](08-verification-and-validation.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán).

### Triển khai và chuỗi cung ứng

- **Tách quyền database** - Trong Compose, chỉ service `migrate` và người vận hành dùng tài khoản chủ sở hữu. Bước preflight dừng migration nếu tài khoản ứng dụng có quyền vượt mức. Trên Render gói miễn phí, backend vẫn tự chạy migration nên giữ quyền này ([7.4](07-deployment-and-operations.md#74-cloud-deployment)).
- **Cấu hình mặc định** - Khi không đặt profile, Swagger tắt và không nạp dữ liệu demo. Riêng `compose.yaml` mặc định chạy `dev` để dùng cục bộ, còn overlay TLS và Render chạy `prod`.
- **Mạng** - Trong Compose, PostgreSQL, Mailpit, cổng API và Actuator chỉ mở trên loopback của host. Trên Render, API là công khai còn Actuator chỉ nhận kết nối nội bộ. Actuator chỉ có `health`, `metrics` và `prometheus`. CORS chỉ nhận nguồn được khai báo.
- **Header** - Nginx và Render gửi CSP chỉ cho phép script cùng nguồn, kèm các header bảo mật khác.
- **Chuỗi cung ứng** - Container chạy bằng user không phải root, base image trong `Dockerfile` ghim theo digest. Dependabot theo dõi phụ thuộc. CI quét bằng Trivy và dừng khi có lỗ hổng CRITICAL đã có bản vá.

## 9.4. Tiêu chuẩn áp dụng (Standards)

| Tiêu chuẩn                                                                                               | Ý nghĩa                                           | Áp dụng vào                                                         |
| -------------------------------------------------------------------------------------------------------- | ------------------------------------------------- | ------------------------------------------------------------------- |
| [OWASP API Security Top 10 (2023)](08-verification-and-validation.md#852-owasp-api-security-top-10-2023) | Danh sách 10 rủi ro bảo mật phổ biến nhất của API | Phân quyền theo vé và theo route, giới hạn tài nguyên, cấu hình API |
| [OWASP ASVS 4.0.3, Level 1-2](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12)           | Bộ yêu cầu để kiểm tra bảo mật ứng dụng web       | Rà soát 14 nhóm yêu cầu, từ kiến trúc đến cấu hình                  |
| [NIST SP 800-63B](08-verification-and-validation.md#854-nist-sp-800-63b)                                 | Hướng dẫn về xác thực và quản lý phiên            | Chính sách mật khẩu, mã qua email, 2FA, thời hạn phiên              |
| [RFC 7519, RFC 8725](08-verification-and-validation.md#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110)         | Định dạng JWT và cách dùng JWT an toàn            | Access token: thuật toán ký, claim, thời hạn                        |
| [RFC 6238](08-verification-and-validation.md#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110)                   | Thuật toán mã dùng một lần theo thời gian (TOTP)  | 2FA cho ADMIN                                                       |
| [RFC 9110](08-verification-and-validation.md#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110)                   | Ngữ nghĩa của giao thức HTTP                      | Mã trạng thái, `Retry-After`                                        |

Kết quả tự đánh giá nằm trong [mục 8.5](08-verification-and-validation.md#85-đối-chiếu-tiêu-chuẩn). Dự án không tuyên bố đạt ASVS Level 2 vì còn ba yêu cầu chưa đạt: 2.2.1 (số lần thử sai mỗi giờ trên một tài khoản), 3.3.2 (thời hạn phiên USER, [đã chấp nhận](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences)) và 9.2.2 (mã hóa kết nối tới database).

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 08 · Kiểm chứng và đánh giá](08-verification-and-validation.md)
- [Danh mục ADR](adr/README.md)
