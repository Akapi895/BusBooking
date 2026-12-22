# 9. Kiến trúc bảo mật (Security Architecture)

- [9.1. Phạm vi và giả định](#91-phạm-vi-và-giả-định-scope-and-assumptions)
- [9.2. Nguyên tắc và yêu cầu bảo mật](#92-nguyên-tắc-và-yêu-cầu-bảo-mật-security-principles-and-requirements)
- [9.3. Tài sản](#93-tài-sản-assets)
- [9.4. Mô hình và ranh giới tin cậy](#94-mô-hình-và-ranh-giới-tin-cậy-trust-model-and-trust-boundaries)
- [9.5. Mô hình mối đe dọa](#95-mô-hình-mối-đe-dọa-threat-model)
- [9.6. Các biện pháp kiểm soát bảo mật](#96-các-biện-pháp-kiểm-soát-bảo-mật-security-controls)
- [9.7. Rủi ro còn lại và ngoại lệ](#97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions)

Các mã E, P, D, A, B, Z và TB được định nghĩa trong [sơ đồ luồng dữ liệu bảo mật](diagrams/security-dfd/) (DFD).

## 9.1. Phạm vi và giả định (Scope and Assumptions)

Tài liệu đánh giá bảo mật ở tầng ứng dụng của BusBooking, gồm xác thực, phân quyền, kiểm tra đầu vào, toàn vẹn nghiệp vụ, bảo vệ dữ liệu, audit log và cấu hình triển khai do dự án quản lý.

| Hạng mục | Nội dung |
|---|---|
| Thành phần | Frontend tĩnh, Nginx hoặc Render Static Site, backend modular monolith gồm 9 module, PostgreSQL 16 (schema `public` và `audit`), Redis khi chạy nhiều instance, dịch vụ SMTP |
| Môi trường | Docker Compose ([`compose.yaml`](../compose.yaml) và các overlay trong [`deploy/`](../deploy/)) và Render ([`render.yaml`](../render.yaml)) |
| Phương pháp | STRIDE trên từng phần tử của DFD mức 1 |
| Tiêu chuẩn tham chiếu | OWASP ASVS 4.0.3 Level 1–2, dùng để ánh xạ và tự đánh giá ([8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12)). Dự án không tuyên bố đạt Level 2. Ví dụ, các yêu cầu 2.2.1, 3.3.2 và 9.2.2 chưa đạt (IAM-01, IAM-12, DS-07) |
| Ngoài phạm vi | Bảo mật mạng và hạ tầng, chống DDoS, khôi phục thảm họa, hạ tầng của Render, Neon và nhà cung cấp SMTP, thiết bị người dùng, việc chuyển thư từ nhà cung cấp SMTP tới người nhận, thanh toán trực tuyến ([1.4.2](01-overview-and-requirements.md#142-phạm-vi-hệ-thống-system-scope)) |

**Giả định tin cậy**

- Máy chủ triển khai và Docker host được tin cậy. Khi máy này bị xâm phạm, secret và khóa mật mã cũng bị lộ.
- Người vận hành cơ sở dữ liệu (E3) được tin cậy và chỉ thay đổi quyền ADMIN qua [`deploy/admin-account.sql`](../deploy/admin-account.sql) ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)).
- Hộp thư email của người dùng là kênh khôi phục tài khoản được tin cậy.

**Điều kiện triển khai**

- Secret được cấp từ bên ngoài repository. Mỗi môi trường dùng một bộ khóa riêng ([7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật)).
- Máy chủ dùng chung chạy profile `prod`. Profile `dev` nạp tài khoản demo có mật khẩu công khai nên chỉ dùng trên máy cá nhân.
- Khi chạy nhiều instance, rate limiting dùng bộ đếm chung trên Redis (`AUTH_RATE_LIMIT_BACKEND=redis`).

**Điều kiện nền tảng chưa được kiểm chứng.** Cấu hình trong repository không bảo đảm các điều sau:

- Backend trên Render nhận đúng IP client sau proxy.
- Tên miền gửi thư có SPF, DKIM và DMARC.
- Render Static Site gửi header HSTS.
- Nền tảng Render giới hạn kích thước request và lưu log đủ lâu.
- Thư viện mail kiểm tra chứng chỉ của máy chủ SMTP.

## 9.2. Nguyên tắc và yêu cầu bảo mật (Security Principles and Requirements)

Yêu cầu bảo mật của dự án được xác định tại [ASR-04 · Xác thực và kiểm soát truy cập](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập), [ASR-08 · Khả năng kiểm toán và bảo vệ dữ liệu](02-architecture-drivers.md#asr-08--khả-năng-kiểm-toán-và-bảo-vệ-dữ-liệu), yêu cầu phi chức năng [Security trong mục 1.3.3](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) và các quy tắc BR-01 đến BR-05, BR-19. Theo [ma trận kiểm chứng ASR](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr), ASR-04 đạt trong phạm vi đo, bao gồm thu hồi phiên giữa hai JVM. ASR-08 đạt trong phạm vi [kiểm thử bản sao lưu local](08-verification-and-validation.md#chuyển-phiên-bản-và-phục-hồi-local). Quyền truy cập bản sao trên Neon chưa được kiểm chứng.

| Nguyên tắc | Cách áp dụng | Giới hạn chính |
|---|---|---|
| Complete Mediation | Mọi request tới cổng API đi qua security filter chain. Trạng thái tài khoản được đọc lại ở mỗi request đã xác thực. Quyền trên từng vé được kiểm tra tại module quản lý vé | Cổng quản trị nằm ngoài filter chain này (INT-04) |
| Least Privilege | Ứng dụng chạy bằng application role có quyền giới hạn. Migration và quản trị quyền ADMIN dùng database owner role ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md), [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md)) | INT-02 |
| Separation of Duties | Ứng dụng không có API đổi vai trò. Chỉ người vận hành cơ sở dữ liệu cấp và thu hồi quyền ADMIN | IAM-05, INT-01 |
| Defense in Depth | Các quy tắc về vai trò, tồn ghế, tổng tiền và audit log được thực thi ở cả ứng dụng và database | Actuator và Redis chỉ được bảo vệ bằng cách ly mạng (INT-04) |
| Fail Secure | API trả `503` khi Redis lỗi, hàng chờ đặt vé đầy hoặc database lỗi tạm thời. Backend không khởi động khi cấu hình bảo mật bắt buộc không đạt. Migration dừng khi application role được cấp quyền vượt mức cho phép | Quyền chỉ được kiểm tra khi Flyway chạy |
| Secure by Default | Khi không đặt profile, ứng dụng dùng cấu hình chặt. Riêng Compose mặc định dùng profile `dev` ([so sánh](#cấu-hình-an-toàn-và-chuỗi-cung-ứng-phần-mềm-secure-configuration-and-software-supply-chain)) | DS-04 |
| Accountability | Thao tác nghiệp vụ, thay đổi phiên, thông tin xác thực và lần đăng nhập, refresh bị từ chối được ghi vào append-only audit log. Audit log không có chữ ký số hay hash chain nên không bảo đảm non-repudiation | EXT-01, EXT-03, DS-02 |
| Data Minimization | Mật khẩu, mã xác minh và refresh token không được lưu dạng rõ. Audit log chỉ giữ hash reference của email. Payload trong email outbox được mã hóa và bị xóa khi job kết thúc. Thư hủy chuyến gửi lỗi giữ payload tới khi được đối soát | DS-03, DS-06 |
| Business Integrity | Server quyết định giá vé và số ghế còn lại. Việc trừ và hoàn ghế diễn ra trong giao dịch ([ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md)) | BIZ-04 |

## 9.3. Tài sản (Assets)

| Mã | Tài sản | Phạm vi | Thuộc tính ưu tiên |
|---|---|---|---|
| A-01 | Danh tính và thông tin xác thực | Hash mật khẩu, secret TOTP đã mã hóa, HMAC của mã xác minh và mã đặt lại (D1) | Confidentiality, Integrity |
| A-02 | Phiên và token | Access JWT, refresh token, CSRF token (D0); hash của refresh token và `token_version` (D1) | Confidentiality, Integrity |
| A-03 | Vai trò và quyền quản trị | Vai trò USER và ADMIN, trạng thái 2FA, ma trận quyền (P3), quy trình cấp quyền (P11) | Integrity |
| A-04 | Secret và khóa mật mã | `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, mật khẩu của hai database role, mật khẩu SMTP | Confidentiality, Integrity |
| A-05 | Chuyến và tồn ghế | Lịch, giá, sức chứa, tồn ghế (D3); catalogue được chuyến tham chiếu (D2) | Integrity, Availability |
| A-06 | Vé | Vé, trạng thái, chủ vé, giá đã chốt, hoàn tiền, idempotency key (D3) | Confidentiality, Integrity, Accountability |
| A-07 | Dữ liệu cá nhân | Họ tên và số điện thoại hành khách (D3); email, họ tên và số điện thoại chủ tài khoản (D1) | Confidentiality |
| A-08 | Audit log và security log | `audit.audit_log` (D5), `security-audit.log` (D7) | Integrity, Accountability, Availability |
| A-09 | Email gửi đi | Mã xác minh, mã đặt lại, thư báo đăng ký, cảnh báo bảo mật, thư hủy chuyến (D4, B6) | Confidentiality, Integrity, Authenticity |
| A-10 | Khả năng phục vụ | Connection pool, giới hạn đồng thời khi đặt vé, CPU cho BCrypt, bộ đếm rate limit (D6), hạn mức SMTP | Availability |

## 9.4. Mô hình và ranh giới tin cậy (Trust Model and Trust Boundaries)

Người dùng (E1: GUEST, USER) và quản trị viên (E2: ADMIN) tương tác với hệ thống qua API. Người vận hành cơ sở dữ liệu (E3) và công cụ đọc metrics (E5) dùng kênh vận hành riêng. Nhà cung cấp SMTP (E4) nhận thư từ hệ thống. Người vận hành chuyển mã thiết lập 2FA cho quản trị viên qua một kênh ngoài hệ thống.

| Vùng | Thành phần | Mức tin cậy |
|---|---|---|
| Z0 Bên ngoài | Người dùng (E1), quản trị viên (E2), nhà cung cấp SMTP (E4) | Hệ thống không kiểm soát |
| Z1 Trình duyệt | Giao diện web (P1) và dữ liệu lưu trên trình duyệt (D0) | Mã giao diện do hệ thống phát hành nhưng chạy trên thiết bị người dùng. Server không tin dữ liệu từ vùng này |
| Z2 Máy chủ ứng dụng | Web server phân phát và chuyển tiếp (P2), security filter chain (P3), ghi audit (P8), gửi email (P9), bộ đếm rate limit (D6), security log (D7) | Hệ thống kiểm soát, nhưng có tiếp nhận dữ liệu chưa xác thực |
| Z3 Sau kiểm soát truy cập | Các chức năng tài khoản (P4), chuyến và vé (P5), danh mục (P6), tra cứu audit log (P7) | Request đã qua security filter chain: route công khai, USER hoặc ADMIN đã bật 2FA. ADMIN chưa bật 2FA chỉ dùng được chức năng tài khoản |
| Z4 Dữ liệu nghiệp vụ | Tài khoản (D1), danh mục (D2), chuyến và vé (D3), email outbox (D4) | Schema `public`, truy cập bằng application role |
| Z5 Audit log | Bảng audit log (D5) | Schema `audit`, application role chỉ được thêm và đọc |
| Z6 Mạng quản trị | Actuator (P10) và công cụ đọc metrics (E5) | Không xác thực, chỉ cách ly bằng mạng |
| Z7 Quản trị cơ sở dữ liệu | Người vận hành (E3) và script quản trị (P11) | Quyền chủ sở hữu, cao hơn quyền của ứng dụng |

| Mã | Giữa hai vùng | Luồng | Kiểm soát tại ranh giới | Khác biệt giữa môi trường |
|---|---|---|---|---|
| TB1 | Z0 ↔ Z1 | A1–A4 | CSP, các header bảo mật và thuộc tính cookie phiên ([ADR-011](adr/ADR-011-secure-browser-sessions.md)). Giao diện escape dữ liệu trước khi chèn vào `innerHTML` | Compose chạy `dev`: cookie không có `Secure` và tiền tố `__Host-` |
| TB2 | Z0, Z1 ↔ Z2 | A7–A9, B6 | Nginx giới hạn request body ở 1 MiB và ghi đè `X-Forwarded-For`. Security filter chain áp dụng CORS, rate limiting và chuẩn hóa lỗi. Dịch vụ gửi email yêu cầu STARTTLS với SMTP từ xa ngoài `dev` | HTTPS chỉ có ở [overlay TLS](../deploy/compose.tls.yaml) và Render. Compose chỉ tin `X-Forwarded-For` từ Nginx `172.31.241.2`. Render dùng chiến lược `native` của Tomcat |
| TB3 | Z2 ↔ Z3 | A15–A22, B1–B5, B19 | Security filter chain kiểm tra JWT, trạng thái tài khoản, `token_version` và quyền theo route. `/api/admin/**` yêu cầu `ADMIN_WITH_2FA` ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)) | Không khác |
| TB4 | Z2, Z3 ↔ Z4 | A14, A27–A32, B8, B9 | Quyền được cấp theo bảng và cột. Trigger ngăn application role tạo tài khoản ADMIN hoặc đổi vai trò ([V1](../src/main/resources/db/migration/V1__identity.sql)). `MigrationPreflight` kiểm tra quyền của application role | Compose kiểm tra trong service `migrate`, Render kiểm tra trong backend |
| TB5 | Z2, Z3 ↔ Z5 | A33, B10 | Application role chỉ có `SELECT`, `INSERT`. Trigger chặn `UPDATE`, `TRUNCATE` và việc xóa sự kiện chưa đủ 90 ngày. Sự kiện hết hạn được xóa qua `audit.prune_expired()` ([ADR-006](adr/ADR-006-isolate-audit-schema.md)) | Không khác |
| TB6 | Z2, Z3 ↔ Z6 | B11, B12 | Actuator chạy trên cổng 8081 và chỉ mở `health`, `metrics`, `prometheus`. Trên cổng API chỉ có thêm `/readyz`, trả về trạng thái | Compose publish cổng quản trị ra loopback của host. Trên Render, cổng này chỉ nhận kết nối từ loopback |
| TB7 | Z7 ↔ Z4, Z5 | B14–B16 | Script quản trị đổi vai trò, thu hồi phiên, xóa TOTP và ghi audit trong một giao dịch. Mã thiết lập 2FA có hạn 24 giờ, database chỉ lưu hash. Thay đổi `role_id` không qua script được trigger ghi là `admin.role_changed` | Compose: database owner role là superuser, chỉ script và service `migrate` sử dụng. Render: backend giữ role này để chạy Flyway ([7.4](07-deployment-and-operations.md#74-cloud-deployment)) |

Hai luồng ở TB2 có mức bảo vệ thấp hơn các luồng khác:

- Request gửi thẳng tới API (A9) không đi qua Nginx, nên CSP và giới hạn 1 MiB không áp dụng. Backend vẫn tự gửi `nosniff`, `X-Frame-Options`, `Referrer-Policy` và `Permissions-Policy`. Compose chỉ mở cổng API trên loopback, còn API trên Render là công khai.
- Email gửi tới nhà cung cấp SMTP (B6) chứa mã xác minh và mã đặt lại ở dạng rõ. Sau khi thư rời hệ thống, tính bí mật phụ thuộc vào nhà cung cấp và hộp thư người nhận.

## 9.5. Mô hình mối đe dọa (Threat Model)

Trạng thái phản ánh hiệu lực của control đối với kịch bản ở từng dòng, không phản ánh mức độ rủi ro:

- **Chưa kiểm soát (Unmitigated):** dự án không có cơ chế ngăn kịch bản. Giới hạn sẵn có, nếu có, chỉ thu hẹp phạm vi ảnh hưởng.
- **Kiểm soát một phần (Partially Mitigated):** đã có cơ chế, nhưng kịch bản vẫn xảy ra được trong một số điều kiện.
- **Đã kiểm soát (Mitigated):** cơ chế hiện có ngăn được kịch bản. Các giới hạn liên quan được ghi ở [9.7](#97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions).

Cột ASVS ghi yêu cầu liên quan, không khẳng định yêu cầu đó đã đạt.

| Nhóm | Phạm vi | Số threat | Chưa kiểm soát | Kiểm soát một phần | Đã kiểm soát |
|---|---|---:|---:|---:|---:|
| EXT | Tác nhân bên ngoài | 3 | 0 | 2 | 1 |
| REQ | Tiếp nhận và xử lý request | 9 | 0 | 3 | 6 |
| IAM | Xác thực, phiên và phân quyền | 18 | 1 | 8 | 9 |
| BIZ | Nghiệp vụ đặt vé | 4 | 1 | 0 | 3 |
| INT | Thành phần nội bộ và vận hành | 4 | 0 | 4 | 0 |
| SVC | Tích hợp email | 2 | 1 | 1 | 0 |
| DS | Kho dữ liệu | 7 | 1 | 5 | 1 |
| Tổng | | 47 | 4 | 23 | 20 |

| ID | STRIDE | Kịch bản | Phần tử DFD | Tài sản | ASVS | Trạng thái |
|---|---|---|---|---|---|---|
| EXT-01 | R | USER chối bỏ thao tác giữ, xác nhận hoặc hủy vé | E1 → P5 (A17) | A-06, A-08 | 7.1.3 | Kiểm soát một phần |
| EXT-02 | R | ADMIN chối bỏ thao tác quản trị | E2 → P5, P6 (A17, A19) | A-05, A-06, A-08 | 7.1.3 | Đã kiểm soát |
| EXT-03 | R | Tấn công không bị phát hiện hoặc không truy được nguồn do thiếu sự kiện | P3–P8 → D5, D7 | A-08 | 7.1.3, 7.1.4, 7.2.1, 7.2.2 | Kiểm soát một phần |
| REQ-01 | S | Giả mạo hoặc xác định sai IP client sau proxy | A9, A10 | A-10, A-01 | 14.5.4 | Kiểm soát một phần |
| REQ-02 | T | SQL injection | P4–P8 → D1–D5 | A-01, A-05, A-06, A-07 | 5.3.4 | Đã kiểm soát |
| REQ-03 | T/E | Mass assignment vào thuộc tính nhạy cảm | A15, A17, A19 | A-03, A-05, A-06 | 5.1.2 | Đã kiểm soát |
| REQ-04 | I | Lộ thuộc tính nội bộ qua response | A16, A18, A20, A22 | A-01, A-02 | - | Đã kiểm soát |
| REQ-05 | I | Lộ stack trace, câu SQL hoặc thông điệp lỗi nội bộ | A11 | A-04, A-07 | 7.4.1 | Đã kiểm soát |
| REQ-06 | D | Làm cạn tài nguyên bằng request body quá lớn gửi thẳng tới API | A9 | A-10 | - | Kiểm soát một phần |
| REQ-07 | D | Làm quá tải API đọc công khai | A17, A19 | A-10 | 11.1.4 | Kiểm soát một phần |
| REQ-08 | D | Một USER chiếm hết năng lực xử lý đặt vé | A17 → P5 | A-10, A-05 | 11.1.4 | Đã kiểm soát |
| REQ-09 | D | Gây lỗi server bằng tham số ngày ngoài phạm vi | A17 | A-10 | 5.1.4 | Đã kiểm soát |
| IAM-01 | S | Dò mật khẩu hoặc credential stuffing | E1 → P4 (A15) | A-01, A-02 | 2.1.1, 2.1.7, 2.1.9, 2.2.1 | Kiểm soát một phần |
| IAM-02 | S/T | Giả mạo hoặc sửa access token | A15, A16 | A-02, A-03 | 3.5.3 | Đã kiểm soát |
| IAM-03 | S | Đoán mã đặt lại mật khẩu | E1 → P4, B1 → B6 | A-01 | 2.2.1, 2.5.1 | Đã kiểm soát |
| IAM-04 | S/E | Dùng lại phiên đã bị thu hồi | A14 | A-02, A-03 | 3.3.1, 3.3.3 | Đã kiểm soát |
| IAM-05 | R | Chối bỏ việc thay đổi quyền ADMIN do không truy vết được | E3 → P11 → D1 (B14–B17) | A-03, A-08 | 7.1.3 | Kiểm soát một phần |
| IAM-06 | I | Đánh cắp access token trên trình duyệt | D0, A5, A6 | A-02 | 3.2.3, 8.2.2 | Kiểm soát một phần |
| IAM-07 | I | Account enumeration qua chức năng gửi lại mã | A15 | A-07 | - | Đã kiểm soát |
| IAM-08 | D | Spam thư báo đăng ký vào hộp thư người khác | A15 → B1 → B6 | A-09, A-10 | 11.1.4 | Kiểm soát một phần |
| IAM-09 | D | Cố ý ngăn người khác đăng nhập | A15 | A-10 | 2.2.1 | Chưa kiểm soát |
| IAM-10 | E | Gọi chức năng quản trị khi chưa đủ quyền | A15–A22 | A-03 | 4.1.3, 4.3.1 | Đã kiểm soát |
| IAM-11 | E/I | Truy cập vé của người khác | A17 | A-06, A-07 | 4.2.1 | Đã kiểm soát |
| IAM-12 | S/E | Lạm dụng phiên bị chiếm do phiên kéo dài và không xác thực lại | A15, A16, D0 | A-02, A-03 | 3.3.2, 3.7.1, 4.3.3 | Kiểm soát một phần |
| IAM-13 | D | Làm đầy bộ đếm rate limit | A12, A13, D6 | A-10 | 2.2.1 | Kiểm soát một phần |
| IAM-14 | S | Dò mã TOTP khi đã biết mật khẩu ADMIN | E2 → P4 (A15) | A-01, A-03 | 2.2.1, 2.8.4 | Kiểm soát một phần |
| IAM-15 | S/E | Account pre-hijacking bằng email chưa xác minh | E1 → P4 (A15, A27) | A-01, A-06, A-07 | 1.2.4, 2.2.1, 2.5.x | Đã kiểm soát |
| IAM-16 | S | Thông tin xác thực bị thay đổi mà chủ tài khoản không được báo | P4 (A15, A16), P11 | A-01, A-03 | 2.2.3, 2.5.5 | Kiểm soát một phần |
| IAM-17 | I | Dò ID vé qua khác biệt giữa các mã phản hồi | A17 | A-06 | 4.2.1 | Đã kiểm soát |
| IAM-18 | S/E | Gắn thiết bị 2FA đầu tiên cho ADMIN bằng mật khẩu hoặc hộp thư bị lộ | A15, A16 → P4 | A-01, A-03 | 2.8.1, 4.3.1 | Đã kiểm soát |
| BIZ-01 | T | Sửa giá hoặc tổng tiền trong request giữ chỗ | A17 → A29 | A-05, A-06 | 11.1.1 | Đã kiểm soát |
| BIZ-02 | T | Chuyển trạng thái vé sai quy trình | A17, A29 | A-06 | 11.1.1 | Đã kiểm soát |
| BIZ-03 | T | Bán vượt số ghế khi đặt đồng thời | A29 | A-05 | 11.1.6 | Đã kiểm soát |
| BIZ-04 | D | Chiếm ghế mà không trả tiền | A17, A29 | A-05, A-10 | 11.1.2, 11.1.3, 11.1.5 | Chưa kiểm soát |
| INT-01 | E | Lạm dụng quyền database để cấp ADMIN trái phép | E3 → P11 → D1, D5 | A-03 | 1.2.1, 2.5.7 | Kiểm soát một phần |
| INT-02 | E | Backend bị xâm nhập lợi dụng quyền database vượt mức cần thiết | P3–P9 → D1–D5 | A-03, A-04, A-08 | 1.2.1 | Kiểm soát một phần |
| INT-03 | T | Khai thác lỗ hổng trong dependency hoặc image | Build và triển khai | Tất cả | 1.14.3, 14.2.1, 14.2.5 | Kiểm soát một phần |
| INT-04 | I | Đọc health và metrics từ mạng nội bộ mà không cần xác thực | P10 (Z6, TB6) | A-10 | 1.2.2, 14.1.3 | Kiểm soát một phần |
| SVC-01 | I | Lộ mã xác minh và thông tin vé qua email | B6 | A-09, A-01, A-07 | 2.5.1, 2.7.4, 9.2.1 | Kiểm soát một phần |
| SVC-02 | S | Giả mạo email của BusBooking | B6 → E4 | A-09 | - | Chưa kiểm soát |
| DS-01 | I | Khôi phục bí mật xác thực từ bản sao database bị lộ | D1, D4 | A-01, A-02 | 2.4.1, 6.2.x | Đã kiểm soát |
| DS-02 | T | Sửa, xóa hoặc làm giả audit log | D5, D7 | A-08 | 7.3.3 | Kiểm soát một phần |
| DS-03 | I | Suy ra email người dùng từ log | D5, D7, A22 | A-07, A-08 | 7.1.2 | Kiểm soát một phần |
| DS-04 | T/E | Khai thác cấu hình triển khai mặc định kém an toàn | Cấu hình triển khai | A-03, A-01 | 2.5.4, 14.3.2 | Kiểm soát một phần |
| DS-05 | I | Lộ secret và khóa mật mã | Biến môi trường | A-04 | 6.2.4, 6.4.1, 6.4.2 | Kiểm soát một phần |
| DS-06 | I | Dữ liệu cá nhân bị lộ do được lưu vô thời hạn | D1, D3, D4 | A-07 | 8.3.2, 8.3.8 | Chưa kiểm soát |
| DS-07 | I/T | Nghe lén hoặc can thiệp kết nối tới database | D1–D5 (TB4, TB5) | A-04, A-07 | 1.9.1, 9.2.1, 9.2.2 | Kiểm soát một phần |

## 9.6. Các biện pháp kiểm soát bảo mật (Security Controls)

Cột Kiểm thử ghi test tự động hoặc bằng chứng trong [chương 08](08-verification-and-validation.md). Việc có test liên quan chưa chứng minh control đã được kiểm chứng đầy đủ.

### Xác thực và quản lý phiên (Authentication and Session Management)

Backend không dùng HTTP session. Với mỗi request có access JWT, security filter chain vẫn đọc database để kiểm tra trạng thái tài khoản và `token_version`. Nhờ đó việc thu hồi có hiệu lực ngay, đổi lại xác thực phụ thuộc vào database. Vòng đời phiên được quyết định tại [ADR-011](adr/ADR-011-secure-browser-sessions.md), xác thực hai pha tại [ADR-009](adr/ADR-009-use-two-phase-authentication.md).

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| Access JWT chỉ chấp nhận thuật toán HS256 và có hạn 15 phút | `JwtService` | IAM-02 | `JwtServiceTest`; [8.5.5](08-verification-and-validation.md#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) |
| Claim `ver` trong access JWT phải khớp `users.token_version`. Giá trị này tăng khi đăng xuất, đổi hoặc đặt lại mật khẩu, thay đổi 2FA hoặc đổi quyền qua script | `CurrentUserLoader`, V1 | IAM-04 | `AuthHttpIntegrationTest` |
| Refresh token được sinh ngẫu nhiên và đặt trong cookie `HttpOnly`, `SameSite=Strict`, thêm `Secure` ngoài `dev`. Refresh và đăng xuất bằng cookie yêu cầu CSRF token | `AuthSessionCookies`, `SecurityConfig` | IAM-04, IAM-06 | `AuthHttpIntegrationTest`; [8.2](08-verification-and-validation.md#hợp-đồng-openapi-của-luồng-xác-thực) |
| Refresh token rotation: mỗi lần refresh cấp một token mới. Khi một token đã được thay thế bị dùng lại, hệ thống thu hồi mọi phiên của tài khoản | `AuthService` | IAM-04 | `AuthServiceTest` |
| Phiên USER tối đa 7 ngày. Phiên ADMIN tối đa 12 giờ và kết thúc nếu không refresh trong 30 phút (`AUTH_ADMIN_SESSION_ABSOLUTE`, `AUTH_ADMIN_SESSION_IDLE`) | `AuthService` | IAM-12 | `AdminSessionHardeningIntegrationTest` |
| Chức năng quản trị chỉ dành cho ADMIN đã bật TOTP | `TotpService`, `SecurityConfig` | IAM-10 | `TotpServiceTest` |
| Mỗi mã TOTP chỉ dùng được một lần. Sau 5 lần nhập sai liên tiếp khi đăng nhập, đăng nhập bằng TOTP bị khóa 1 giờ | `TotpService`, `TotpRepositoryAdapter` | IAM-14 | `TotpServiceTest`, `AdminSessionHardeningIntegrationTest` |
| Mật khẩu mới dài 12–128 ký tự, không bắt buộc thành phần, không nằm trong danh sách 10.000 mật khẩu phổ biến. BCrypt được áp dụng trên SHA-256. Email không tồn tại vẫn được so khớp với hash giả để cân bằng thời gian phản hồi | `AuthInputPolicy`, `BCryptPasswordHasher` | IAM-01 | `AuthInputPolicyTest`, `PasswordPolicyHttpTest`; [8.5.4](08-verification-and-validation.md#854-nist-sp-800-63b) |
| Mã xác minh và mã đặt lại gồm 8 chữ số, lưu dạng HMAC-SHA256, hạn 10 phút, cho phép tối đa 5 lần sai. Hai lần cấp mã cách nhau ít nhất 60 giây | `HmacVerificationCodeProvider`, `EmailVerificationService`, `PasswordResetService` | IAM-03 | `AuthHttpIntegrationTest`, `PasswordResetIntegrationTest` |
| Đăng ký, quên mật khẩu và gửi lại mã trả `202` dù email đã có tài khoản hay chưa | `AuthService`, `EmailVerificationService`, `PasswordResetService` | IAM-07 | `AuthHttpIntegrationTest`; [8.2](08-verification-and-validation.md#email-xác-thực-và-giới-hạn-tần-suất) |
| Xác minh email yêu cầu cả mã và mật khẩu đã đăng ký. Tài khoản chưa xác minh vẫn đặt lại được mật khẩu và bị xóa sau 7 ngày | `AuthService`, `EmailVerificationService`, `PasswordResetService` | IAM-15 | `AuthHttpIntegrationTest`, `AuthServiceIntegrationTest` |
| Thiết lập 2FA lần đầu cần mã dùng một lần do người vận hành cấp, hạn 24 giờ. Application role không ghi được cột lưu mã này. Thay thiết bị cần mã TOTP hiện tại | `TotpService`, `admin-account.sql`, V1 | IAM-18 | `AdminEnrollmentIntegrationTest` |
| Gửi email cảnh báo khi mật khẩu được đổi hoặc đặt lại, TOTP được bật hoặc thay, hoặc TOTP bị khóa | `UserService`, `PasswordResetService`, `TotpService` | IAM-16 | `TotpServiceTest`, `NotificationQueueIntegrationTest` |

### Phân quyền và kiểm soát truy cập (Authorization and Access Control)

Phân quyền gồm hai lớp: ma trận route → vai trò tại security filter chain và kiểm tra quyền trên từng vé tại module vé.

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| Mỗi route được khai báo quyền, các route còn lại bị `denyAll`. `/api/admin/**` yêu cầu `ADMIN_WITH_2FA` | `SecurityConfig` | IAM-10 | `AuthHttpIntegrationTest`, `ApiSurfaceTest`; [8.5.2](08-verification-and-validation.md#852-owasp-api-security-top-10-2023) |
| Service và câu truy vấn đều kiểm tra chủ vé. Vé của tài khoản khác trả `404` giống vé không tồn tại | `BookingService`, `BookingRepositoryAdapter` | IAM-11, IAM-17 | `TripBookingIntegrationTest` |
| Không có API đổi vai trò. Script cấp và thu hồi ADMIN ghi audit, thu hồi phiên và xóa TOTP trong cùng giao dịch | `admin-account.sql` | REQ-03, INT-01, IAM-05 | `AdminEnrollmentIntegrationTest`; [8.3](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) |
| Application role không có `UPDATE (role_id)`. Trigger ngăn role này tạo tài khoản ADMIN hoặc đổi vai trò, đồng thời ghi `admin.role_changed` khi vai trò bị đổi ngoài script | V1, V5 | INT-02, IAM-05 | `MigrationPreflightIntegrationTest`, `FlywaySchemaIntegrationTest` |

### Kiểm tra đầu vào và toàn vẹn nghiệp vụ (Input Validation and Business Logic)

Vòng đời vé và kiểm soát đồng thời được quyết định tại [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md) và [ADR-012](adr/ADR-012-control-booking-concurrency-and-admission.md).

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| Truy vấn tham số hóa qua `JdbcTemplate` và JPA | Các adapter truy cập dữ liệu | REQ-02 | Rà soát mã; [8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12) |
| DTO có kiểu, từ chối trường lạ và enum dạng số. Response chỉ chứa trường công khai | DTO của từng module | REQ-03, REQ-04, BIZ-01 | `AuthHttpIntegrationTest`, `ErrorContractTest` |
| `departureDate` chỉ nhận giá trị từ hôm qua đến một năm sau, ngoài khoảng này trả `400` | `TripController` | REQ-09 | `TripControllerTest` |
| Giữ ghế bằng một `UPDATE` có điều kiện và khóa dòng chuyến trước dòng vé. Giá lấy từ chuyến. Ràng buộc `CHECK` bảo vệ tổng tiền, trạng thái và hạn giữ chỗ | `TripRepositoryAdapter`, `BookingService`, V3 | BIZ-01, BIZ-02, BIZ-03 | `TripBookingIntegrationTest`; [8.2](08-verification-and-validation.md#đặt-vé-và-quản-lý-chuyến) |
| Lỗi trả về dạng `ApiError`, không chứa stack trace hay câu SQL. Request ID nằm trong header `X-Request-Id` | `GlobalExceptionHandler`, `JsonAuthenticationEntryPoint`, `JsonAccessDeniedHandler` | REQ-05 | `ErrorContractTest` |

### Giới hạn tài nguyên và chống lạm dụng (Application Resource and Abuse Protection)

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| IP client lấy từ `X-Forwarded-For` chỉ khi request đến từ proxy tin cậy. Nginx ghi đè header này bằng địa chỉ kết nối trực tiếp. Compose chỉ tin Nginx `172.31.241.2`, Render dùng chiến lược `native` của Tomcat. Không cấu hình thì backend bỏ qua header (`server.forward-headers-strategy=none`) | `nginx-app.conf`, `compose.yaml`, `render.yaml` | REQ-01 | Chưa có test tự động |
| Rate limit theo IP mỗi phút: 5 cho đăng ký, gửi lại mã và quên mật khẩu; 10 cho đăng nhập; 20 cho refresh, xác minh email và đặt lại mật khẩu. API trả `503` khi Redis lỗi | `AuthRateLimitFilter`, `RedisAuthRateLimiter` | IAM-01, IAM-03 | `AuthRateLimitHttpTest`, `RedisRateLimitIntegrationTest`; [8.2](08-verification-and-validation.md#email-xác-thực-và-giới-hạn-tần-suất) |
| Đăng nhập, đổi mật khẩu và thiết lập 2FA còn giới hạn 5 lượt mỗi phút cho từng tài khoản | `AuthController`, `UserController` | IAM-01, IAM-14 | `AuthRateLimitHttpTest` |
| Bộ đếm trong bộ nhớ giữ tối đa 100.000 khóa. Khi đầy, bộ đếm loại rate limit window cũ nhất. Redis dùng `volatile-ttl`. Vì vậy client mới không bị từ chối khi bộ đếm đầy | `AuthRequestRateLimiter`, `compose.scale.yaml` | IAM-13 | `AuthRequestRateLimiterTest` |
| Số thao tác BCrypt chạy đồng thời và số request chờ đều có giới hạn. Request vượt giới hạn nhận `503` ([ADR-009](adr/ADR-009-use-two-phase-authentication.md#giới-hạn-bcrypt)) | `BCryptPasswordHasher` | IAM-09 | `PasswordCapacityIntegrationTest` |
| Admission control cho mỗi tài khoản tối đa 2 request giữ, xác nhận hoặc hủy vé đồng thời trên mỗi instance | `BookingAdmission` | REQ-08 | `BookingAdmissionTest` |
| Truy vấn chuyến công khai dùng tối đa 60% connection pool, chờ quá 1 giây trả `503`. Mỗi trang tối đa 100 dòng | `TripReadGate`, `PageQuery` | REQ-07 | `TripReadGateTest` |
| Khi dùng email outbox, mỗi địa chỉ nhận tối đa một thư báo đăng ký trong 24 giờ | `OutboxNotifications` | IAM-08 | `NotificationQueueIntegrationTest` |
| Request body qua Nginx của dự án tối đa 1 MiB | `nginx-app.conf` | REQ-06 | [Kiểm tra thủ công tại ngưỡng](08-verification-and-validation.md#giới-hạn-thân-yêu-cầu-http) |

### Bảo vệ dữ liệu và mật mã (Data Protection and Cryptography)

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| BCrypt cho mật khẩu, HMAC-SHA256 cho mã email, SHA-256 cho refresh token và mã thiết lập 2FA. AES-256-GCM có AAD cho secret TOTP và payload trong email outbox | `BCryptPasswordHasher`, `HmacVerificationCodeProvider`, `PayloadCipher` | DS-01 | `TotpServiceTest`, `NotificationQueueIntegrationTest` |
| Khi khởi động, `JWT_SECRET`, `EMAIL_OTP_SECRET` và `OTP_OUTBOX_SECRET` được kiểm tra định dạng Base64 và độ dài ([7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật)) | `JwtProperties`, `HmacVerificationCodeProvider`, `PayloadCipher` | DS-05 | `JwtPropertiesTest`, `HmacVerificationCodeProviderTest` |
| Payload bị xóa khi job kết thúc. Job đã kết thúc bị xóa sau một ngày. Thư hủy chuyến gửi lỗi giữ payload đã mã hóa để đối soát. Mã xác minh còn hiệu lực dưới 30 giây không được gửi ([ADR-005](adr/ADR-005-use-transactional-email-outbox.md)) | `NotificationJobs`, `SmtpDelivery` | SVC-01 | `NotificationQueueIntegrationTest`, `SmtpDeliveryTest` |
| Ngoài `dev`, kết nối tới SMTP từ xa bắt buộc STARTTLS | `SmtpTransportGuard` | SVC-01 | `SmtpTransportGuardTest` |
| Trên Render, kết nối tới Neon dùng `sslmode=require` theo hướng dẫn trong `render.yaml`. Trong Compose, PostgreSQL chỉ nằm trong mạng Docker và chỉ publish ra loopback của host | `render.yaml`, `compose.yaml` | DS-07 | Chưa có test tự động |

### Ghi nhật ký và giám sát bảo mật (Security Logging and Monitoring)

Audit log trong database (D5) là bản ghi chính. Security log dạng tệp (D7) chứa bản tóm tắt của các sự kiện audit và của những request bị security filter chain từ chối. Các lần từ chối này không ghi vào database để tránh bị lợi dụng tạo tải ghi ([ADR-006](adr/ADR-006-isolate-audit-schema.md)).

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| Append-only audit log: application role chỉ được thêm và đọc, trigger chặn sửa và xóa sớm | `JdbcAuditRecorder`, V5 | DS-02 | `AuditTrailIntegrationTest`; [8.3](08-verification-and-validation.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) |
| Thao tác quản trị; xác nhận, hủy và hoàn tiền vé; thay đổi phiên và thông tin xác thực được ghi audit trong cùng giao dịch. Lần đăng nhập và refresh bị từ chối được ghi bằng giao dịch riêng. Sự kiện phát sinh từ HTTP request có `client_ip` | `JdbcAuditRecorder` | EXT-01, EXT-02 | `AuditTrailIntegrationTest`, `AuditFailureRollsBackChangeIntegrationTest` |
| Audit log lưu hash reference thay cho email | `JdbcAuditRecorder`, `AccountRef` | DS-03 | `AuditTrailIntegrationTest` |
| Response `401`, `403`, `429` theo IP và lần nhập sai mã xác minh email được ghi vào `security-audit.log` kèm IP. Ký tự điều khiển được lọc | `SecurityLog`, `logback-spring.xml` | EXT-03 | Chưa có test tự động cho nội dung log |

### Cấu hình an toàn và chuỗi cung ứng phần mềm (Secure Configuration and Software Supply Chain)

| Cấu hình | Ứng dụng không đặt profile | `compose.yaml` không dùng overlay |
|---|---|---|
| Profile | Không nạp dữ liệu demo | `dev`, nạp tài khoản demo có mật khẩu công khai |
| Swagger | Tắt | Bật |
| Cookie phiên | `Secure`, tiền tố `__Host-` | Không có `Secure`, truy cập qua HTTP |
| Actuator | Bind `127.0.0.1` | Bind `0.0.0.0` trong container, publish ra loopback của host |
| Role migration riêng | Bắt buộc | Có tách role, nhưng profile `dev` không bắt buộc |
| STARTTLS | Bắt buộc | Tắt, thư được gửi vào Mailpit |

Overlay TLS và `render.yaml` chạy profile `prod`.

| Biện pháp kiểm soát | Thành phần thực thi | Threat | Kiểm thử |
|---|---|---|---|
| Trong Compose, service `migrate` chạy migration bằng database owner role. Backend dùng application role và tắt Flyway ([ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md)). `MigrationPreflight` dừng migration khi application role được cấp quyền vượt mức cho phép | `compose.yaml`, `MigrationPreflight` | INT-02, DS-02 | `MigrationPreflightIntegrationTest` |
| Actuator dùng cổng riêng, chỉ mở `health`, `metrics`, `prometheus` và ẩn chi tiết health. PostgreSQL, Mailpit, API và Actuator chỉ publish ra loopback của host. UI cũng vậy, trừ khi đổi `FRONTEND_BIND` | `application.properties`, `compose.yaml` | INT-04, DS-04 | `ActuatorIntegrationTest` |
| Swagger mặc định tắt. Cấu hình test không nằm trong JAR. Profile `prod` không nạp dữ liệu demo. Overlay TLS luôn dùng `prod` | `application.properties`, `render.yaml`, `compose.tls.yaml` | DS-04 | `AuthRateLimitHttpTest`, [CI](08-verification-and-validation.md#ci-trên-nhánh-dev) |
| Nginx và Render gửi CSP cùng các header bảo mật. Overlay TLS gửi HSTS | `nginx-app.conf`, `nginx-tls.conf`, `render.yaml` | IAM-06 | Chưa có test tự động |
| Container chạy bằng user không phải root. Base image trong `Dockerfile` được ghim theo digest. Dependabot theo dõi Maven, Docker và GitHub Actions. CI quét bằng Trivy và dừng khi có lỗ hổng CRITICAL đã có bản vá | `Dockerfile`, `dependabot.yml`, `ci.yml` | INT-03 | [CI](08-verification-and-validation.md#ci-trên-nhánh-dev) |

## 9.7. Rủi ro còn lại và ngoại lệ (Residual Risks and Exceptions)

Các bảng dưới ghi hiện trạng khi kết thúc Phase 2, không phải phê duyệt chấp nhận rủi ro. Tài liệu dự án chỉ ghi nhận việc chấp nhận hai rủi ro: phiên USER 7 ngày ([ADR-011](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences)) và backend trên Render giữ quyền migration cho môi trường demo ([7.4](07-deployment-and-operations.md#74-cloud-deployment)). Dấu - ở cột Giảm thiểu nghĩa là chưa có biện pháp. Ở cột Lý do, dấu này nghĩa là tài liệu dự án chưa ghi lý do. Các điều kiện nền tảng chưa kiểm chứng được liệt kê ở [9.1](#91-phạm-vi-và-giả-định-scope-and-assumptions).

### Threat chưa kiểm soát hoặc kiểm soát một phần

**Xác thực, phiên và chống lạm dụng**

| Threat | Rủi ro còn lại | Giảm thiểu hiện có | Lý do chưa xử lý |
|---|---|---|---|
| IAM-01 | Giới hạn 5 lượt mỗi phút cho phép tới 300 lần sai mỗi giờ trên một tài khoản, vượt mức 100 của ASVS 2.2.1 | Rate limit theo IP, chính sách mật khẩu; ADMIN còn cần TOTP | - |
| IAM-01 | Credential stuffing trên nhiều tài khoản chỉ bị giới hạn theo IP | Chính sách mật khẩu; ADMIN còn cần TOTP | - |
| IAM-01, IAM-13 | Khi bộ đếm trong bộ nhớ hoặc Redis đầy, một rate limit window còn hiệu lực có thể bị loại và giới hạn bị vượt | - | Loại window cũ để người dùng mới không bị từ chối khi bộ đếm đầy |
| IAM-01, IAM-08, REQ-01 | Client IPv6 có thể đổi địa chỉ trong dải của mình để nhận hạn mức mới, vì rate limit tính theo từng địa chỉ IP | Một số API còn giới hạn theo tài khoản | Gộp IPv6 theo dải `/64` khiến những người dùng cùng dải phải chia một hạn mức |
| REQ-01 | IP client trên Render chưa được kiểm chứng | - | - |
| REQ-01 | Nếu có thêm proxy trước Nginx, mọi client dùng chung một hạn mức | Compose chỉ tin `X-Forwarded-For` từ Nginx | - |
| IAM-08 | Việc kiểm tra chu kỳ 24 giờ không nguyên tử, nên các request đăng ký đồng thời đều được đưa vào outbox | 5 request mỗi IP mỗi phút | - |
| IAM-08 | Người khác có thể khiến hộp thư nhận một thư mỗi 60 giây qua chức năng quên mật khẩu, hoặc gửi lại mã với tài khoản chưa xác minh | 5 request mỗi IP mỗi phút | - |
| IAM-08 | Chế độ gửi trực tiếp không áp dụng chu kỳ 24 giờ | Compose và Render dùng email outbox | - |
| IAM-09 | Người biết email có thể khiến tài khoản bị từ chối đăng nhập bằng cách dùng hết 5 lượt mỗi phút | Rate limit window dài 1 phút | Đếm theo cặp tài khoản và IP sẽ làm yếu khả năng chống dò phân tán |
| IAM-09 | Người biết email có thể vô hiệu mã đang chờ bằng 5 lần nhập sai, hoặc liên tục yêu cầu mã mới | Chủ tài khoản yêu cầu được mã mới sau 60 giây | - |
| IAM-09 | Đăng ký và đặt lại mật khẩu chạy BCrypt trước khi kiểm tra điều kiện. Nhiều request từ nhiều IP có thể chạm giới hạn BCrypt và khiến đăng nhập trả `503` | Request vượt giới hạn bị từ chối sớm nên các API khác vẫn phục vụ | - |
| IAM-06 | JavaScript đọc được access token trong `sessionStorage` | CSP chỉ cho phép script same-origin, dữ liệu được escape khi chèn HTML, token hạn 15 phút, refresh token `HttpOnly` | Cách lưu token theo quyết định tại [ADR-011](adr/ADR-011-secure-browser-sessions.md) |
| IAM-12 | Phiên USER kéo dài 7 ngày, dài hơn ngưỡng Level 2 của ASVS 3.3.2 | Thu hồi qua `token_version` | Phục vụ trải nghiệm đặt vé ([ADR-011](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences)) |
| IAM-12 | Thao tác quản trị không yêu cầu xác thực lại, dù [ASR-04](02-architecture-drivers.md#asr-04--xác-thực-và-kiểm-soát-truy-cập) có nêu yêu cầu này | Giới hạn thời gian phiên ADMIN | - |
| IAM-12 | Access token cấp ở lần refresh cuối còn dùng được tối đa 15 phút sau hạn phiên | Thu hồi qua `token_version` | - |
| IAM-14 | Sau mỗi giờ khóa, kẻ tấn công có thể dò tiếp, khoảng 120 mã mỗi ngày | Email cảnh báo khi TOTP bị khóa | - |
| IAM-14 | Người biết mật khẩu có thể cố ý khóa 2FA của chủ tài khoản | Email cảnh báo. Người vận hành mở khóa bằng `recover` | - |
| IAM-14 | Response `403 TOTP_REQUIRED` xác nhận mật khẩu đúng | - | `TOTP_REQUIRED` thuộc giao thức xác thực hai pha ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)) |
| IAM-14 | Mã sai khi thiết lập thiết bị mới không được tính vào khóa | Giới hạn 5 lượt mỗi phút; thiết lập thiết bị yêu cầu mật khẩu | - |
| IAM-14 | Audit log không phân biệt mã dùng lại với mã sai | - | - |
| IAM-16 | Các thao tác `grant`, `revoke` và `recover` không gửi email, kể cả khi gỡ TOTP | Audit log ghi sự kiện. Người vận hành thông báo qua kênh đã xác minh ([7.6](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration)) | - |
| IAM-16 | Sau 8 lần gửi lỗi, tương ứng SMTP gián đoạn vài phút, worker ngừng gửi email cảnh báo và xóa payload | Audit log vẫn ghi sự kiện | - |

**Nghiệp vụ và tài nguyên**

| Threat | Rủi ro còn lại | Giảm thiểu hiện có | Lý do chưa xử lý |
|---|---|---|---|
| REQ-06 | Backend không giới hạn kích thước JSON request body của request gửi thẳng tới API. Ngưỡng trên Render chưa được xác minh | Giới hạn 1 MiB cho request qua Nginx ([kiểm tra](08-verification-and-validation.md#giới-hạn-thân-yêu-cầu-http)) | - |
| REQ-07 | API đọc công khai không có rate limit | Phân trang, giới hạn connection pool cho truy vấn đọc, catalogue cache | - |
| REQ-07 | Request coalescing không áp dụng cho tìm kiếm có bộ lọc | Request coalescing cho tìm kiếm không lọc | - |
| BIZ-04 | Vé được xác nhận mà không cần thanh toán, nên một người có thể dùng nhiều tài khoản để chiếm ghế | Lượt giữ chỗ hết hạn sau 10 phút. Mỗi tài khoản tối đa 10 ghế trên một chuyến | Thanh toán trực tuyến ngoài phạm vi ([1.4.2](01-overview-and-requirements.md#142-phạm-vi-hệ-thống-system-scope)) |

**Audit log và security log**

| Threat | Rủi ro còn lại | Giảm thiểu hiện có | Lý do chưa xử lý |
|---|---|---|---|
| EXT-01 | Thao tác giữ chỗ không tạo sự kiện audit. Bằng chứng duy nhất là bản ghi `bookings`, mà application role sửa được | Xác nhận và hủy vé có sự kiện audit | - |
| EXT-03 | Không ghi lại việc truy cập vé của người khác (`404`), sai mật khẩu hiện tại, và `429` theo tài khoản khi đổi mật khẩu hoặc thiết lập 2FA | Request bị security filter chain từ chối vẫn có trong security log kèm IP | - |
| EXT-03 | Không ghi audit cho đăng ký, xác minh email thành công và sửa hồ sơ | - | - |
| EXT-03 | Không ghi audit khi ADMIN đọc dữ liệu hành khách hoặc audit log | - | - |
| EXT-03 | Sự kiện dùng lại refresh token không xác định tài khoản | Sự kiện vẫn được ghi kèm `client_ip` | - |
| EXT-03 | Bản tóm tắt trong security log không có `client_ip` và `reason`. API tra cứu audit log chỉ trả `reason` và `changeRef` | Audit log trong database giữ đủ metadata | - |
| EXT-03 | `request_id` lấy từ client khi đúng định dạng nên không dùng làm bằng chứng được | - | - |
| DS-02 | Application role thêm được sự kiện giả | Grant và trigger ngăn role này sửa, xóa sự kiện | - |
| DS-02 | Database owner role sửa được bảng và trigger. Audit log không có hash chain | - | - |
| DS-02 | Sự kiện ghi bằng giao dịch riêng bị mất khi thao tác ghi lỗi | Lỗi được ghi ra log | - |
| DS-02 | Security log là tệp thường và có thể chứa sự kiện của giao dịch đã rollback | Audit log trong database là bản ghi chính | - |
| DS-02 | Lượng lớn request `401`, `403` có thể khiến log rotation xóa sớm các tệp cũ | Log rotation theo ngày, giữ tối đa 90 ngày và 1 GB | - |
| DS-03 | Hash reference 48 bit của email có thể đối chiếu với danh sách email đã biết | Chỉ ADMIN đã bật 2FA đọc được audit log qua API | - |
| DS-03 | `supersede_key` của thư báo đăng ký là SHA-256 không salt của email | Job đã kết thúc bị xóa sau một ngày | - |

**Database, cấu hình, email và dữ liệu**

| Threat | Rủi ro còn lại | Giảm thiểu hiện có | Lý do chưa xử lý |
|---|---|---|---|
| INT-02 | Application role đổi được mật khẩu, TOTP và `token_version` của mọi tài khoản, kể cả ADMIN, và xóa được tài khoản. Backend bị xâm nhập vì vậy vẫn chiếm được tài khoản ADMIN sẵn có | Application role không tự nâng được quyền | - |
| INT-02 | Trên Render, backend giữ database owner role | Compose tách quyền migration | Gói Render miễn phí không có bước pre-deploy ([7.4](07-deployment-and-operations.md#74-cloud-deployment)) |
| IAM-05, INT-01 | Phiên dùng database owner role có thể đặt `busbooking.change_ref` để trigger không ghi sự kiện. `INSERT` trực tiếp một tài khoản ADMIN không được ghi. Không có phê duyệt hai người | Script quản trị luôn ghi audit | Người vận hành được tin cậy ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)) |
| INT-04 | Actuator không yêu cầu xác thực. Trong Compose, mọi container cùng mạng và mọi tiến trình trên host (cổng `8087`) đọc được | Chỉ mở ba endpoint trên cổng riêng, không trả chi tiết health | - |
| INT-04 | Redis không yêu cầu xác thực | Redis nằm trong mạng nội bộ | - |
| DS-07 | Compose kết nối PostgreSQL không dùng TLS | Kết nối nằm trong mạng Docker | - |
| DS-07 | Trên Render, `sslmode=require` theo hướng dẫn chỉ mã hóa mà không xác minh chứng chỉ | - | - |
| SVC-01 | STARTTLS chỉ bảo vệ kết nối tới nhà cung cấp SMTP. Mã xác minh vẫn ở dạng rõ tại nhà cung cấp và trong hộp thư | Mã hạn 10 phút, tối đa 5 lần sai | Email là kênh khôi phục tài khoản (BR-03, FR-06) |
| SVC-02 | Dự án không cấu hình hay kiểm tra SPF, DKIM và DMARC | Phụ thuộc vào nhà cung cấp SMTP và tên miền gửi thư | - |
| DS-04 | Compose và `.env.docker.example` mặc định dùng `dev`. Đặt `FRONTEND_BIND=0.0.0.0` mà không đổi profile sẽ mở tài khoản demo qua HTTP | Cổng mặc định chỉ mở trên loopback. Overlay TLS luôn chạy `prod` | `dev` phục vụ chạy cục bộ ([7.3](07-deployment-and-operations.md#73-local-deployment)) |
| DS-04 | `dev` bỏ kiểm tra STARTTLS, kể cả khi trỏ tới SMTP thật | - | - |
| DS-04 | Nếu `dev` hoặc `test` dùng chung một database role, preflight bỏ qua kiểm tra quyền | Compose tách hai role | - |
| DS-05 | Chưa có key rotation. Đổi `OTP_OUTBOX_SECRET` làm mọi secret TOTP và thư đang chờ không giải mã được | - | - |
| DS-05 | Khi tắt email outbox, khóa mã hóa TOTP được suy ra từ `JWT_SECRET` | Compose và Render dùng email outbox | - |
| DS-05 | Ứng dụng không kiểm tra ba khóa có khác nhau hay không | Quy trình vận hành yêu cầu các khóa độc lập cho từng môi trường | - |
| DS-06 | Tài khoản đã xác minh và vé được lưu vô thời hạn. Không có chức năng xóa hoặc xuất dữ liệu cá nhân | Tài khoản chưa xác minh, job email đã kết thúc và token hết hạn được dọn | Chưa có yêu cầu nghiệp vụ về thời hạn lưu (ASR-08) |
| DS-06 | Thư hủy chuyến gửi lỗi giữ payload đã mã hóa cho tới khi được đối soát, không có thời hạn | Payload được mã hóa | Cần giữ để đối soát và gửi bù ([ADR-005](adr/ADR-005-use-transactional-email-outbox.md)) |
| INT-03 | CI chỉ chặn lỗ hổng CRITICAL đã có bản vá | Dependabot cho Maven, Docker, GitHub Actions; quét Trivy | Ngưỡng này tránh chặn build vì lỗ hổng chưa có bản vá |
| INT-03 | Image trong Compose và các GitHub Action ngoài Trivy chỉ ghim theo tag. Không có SBOM | - | - |

### Giới hạn của threat đã kiểm soát

| Threat | Giới hạn còn lại |
|---|---|
| EXT-02 | Chỉ bảo đảm accountability cho thay đổi thực hiện qua API, trong thời hạn lưu 90 ngày. Độ tin cậy của audit log phụ thuộc DS-02 |
| IAM-03 | Kẻ tấn công liên tục yêu cầu mã mới có thể thử sai 5 lần mỗi phút trên một tài khoản. Xác suất đoán đúng mã 8 chữ số thấp, nhưng tần suất này vượt ngưỡng ASVS 2.2.1 |
| IAM-15 | Người đăng ký trước giữ email cho tới khi chủ email đặt lại mật khẩu hoặc tài khoản bị xóa sau 7 ngày. Họ tên và số điện thoại do người đó nhập vẫn còn cho tới khi chủ email sửa |
| IAM-18 | Nếu cả mật khẩu và mã thiết lập trên kênh chuyển giao bị lộ, kẻ tấn công vẫn gắn được thiết bị. Tài khoản demo ở `dev` dùng mã cố định công khai |
| REQ-08 | Giới hạn tính theo instance, nên với N instance một tài khoản có tối đa 2N request đồng thời. Khoảng 84 tài khoản phối hợp làm đầy hàng chờ mặc định của một instance |

### Ngoại lệ so với nguyên tắc bảo mật

| Ngoại lệ | Nguyên tắc | Phạm vi | Threat |
|---|---|---|---|
| Backend giữ credential của database owner role | Least Privilege | Render | INT-02 |
| Database owner role là PostgreSQL superuser | Least Privilege | Compose | INT-02 |
| Actuator và Redis không yêu cầu xác thực | Defense in Depth | Compose | INT-04 |
| Profile mặc định là `dev` | Secure by Default | Compose không dùng overlay TLS | DS-04 |
| Mailpit hiển thị mọi email, kể cả mã xác minh | Data Minimization | Compose khi không đặt `SMTP_*`, chỉ publish ra loopback | SVC-01 |
| Thư hủy chuyến gửi lỗi giữ payload đã mã hóa tới khi được đối soát | Data Minimization | Mọi môi trường dùng email outbox | DS-06 |

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 08 · Kiểm chứng và đánh giá](08-verification-and-validation.md)
- [Danh mục ADR](adr/README.md)
