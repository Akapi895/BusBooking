# 9. Kiến trúc bảo mật (Security Architecture)

[Phạm vi](#91-phạm-vi-và-giả-định-scope-and-assumptions) · [Nguyên tắc](#92-nguyên-tắc-và-yêu-cầu-bảo-mật-security-principles-and-requirements) · [Tài sản](#93-tài-sản-assets) · [Ranh giới tin cậy](#94-mô-hình-và-ranh-giới-tin-cậy-trust-model-and-trust-boundaries) · [Mối đe dọa](#95-mô-hình-mối-đe-dọa-threat-model) · [Kiểm soát](#96-các-biện-pháp-kiểm-soát-bảo-mật-security-controls) · [Rủi ro còn lại](#97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions)

Chương này mô tả tài sản bảo mật, mô hình tin cậy, mối đe dọa, cơ chế kiểm soát và giới hạn của kiến trúc bảo mật BusBooking. Phần tử kiến trúc được tham chiếu bằng mã trên [sơ đồ luồng dữ liệu bảo mật](diagrams/security-dfd/). Kết quả kiểm thử được ghi ở [chương 08](08-verification-and-validation.md).

## 9.1. Phạm vi và giả định (Scope and Assumptions)

Kiến trúc bảo mật bao phủ tầng ứng dụng của BusBooking: xác thực, phân quyền, xử lý đầu vào, toàn vẹn nghiệp vụ, bảo vệ dữ liệu, nhật ký và cấu hình triển khai của các thành phần do dự án quản lý.

| Hạng mục | Nội dung |
|---|---|
| Phiên bản đánh giá | Mã nguồn hiện hành, Flyway V1–V13 |
| Thành phần | Frontend tĩnh, Nginx hoặc Render Static Site, backend modular monolith 9 module, PostgreSQL 16 (schema `public` và `audit`), Redis cho bộ đếm giới hạn tần suất khi chạy nhiều bản sao, dịch vụ SMTP |
| Môi trường | Docker Compose ([`compose.yaml`](../compose.yaml) và các overlay trong [`deploy/`](../deploy/)) và Render ([`render.yaml`](../render.yaml)) |
| Phương pháp | STRIDE theo từng phần tử của [DFD mức 1](diagrams/security-dfd/) |
| Tiêu chuẩn tham chiếu | OWASP ASVS 4.0.3, Level 1–2, dùng để ánh xạ yêu cầu và tự đánh giá ([8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12)). Hệ thống không được tuyên bố đạt đầy đủ ASVS Level 2 |
| Ngoài phạm vi | Bảo mật mạng và hạ tầng, chống DDoS, khôi phục thảm họa, hạ tầng của Render, Neon và nhà cung cấp SMTP, thiết bị người dùng, thư đi từ nhà cung cấp SMTP tới hộp thư người nhận, và thanh toán trực tuyến theo [1.4.2](01-overview-and-requirements.md#142-phạm-vi-phase-2) |

**Giả định kiến trúc**

- Máy chủ triển khai và Docker host được tin cậy. Việc xâm phạm máy chủ triển khai có thể làm mất tính bí mật của thông tin xác thực và khóa mật mã.
- Người vận hành cơ sở dữ liệu (E3) được tin cậy và chỉ thay đổi quyền ADMIN qua [`deploy/admin-account.sql`](../deploy/admin-account.sql) ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)).
- Hộp thư email của người dùng là kênh khôi phục tài khoản được tin cậy.

**Điều kiện triển khai**

- Secret được cấp ngoài repository, mỗi môi trường dùng bộ khóa riêng ([7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật)).
- Máy chủ dùng chung chạy profile `prod`. Profile `dev` nạp tài khoản demo có mật khẩu đã biết và chỉ dùng trên máy cá nhân.
- Khi chạy nhiều bản sao backend, bộ đếm giới hạn tần suất dùng Redis (`AUTH_RATE_LIMIT_BACKEND=redis`).

**Chưa kiểm chứng trên môi trường thực tế:** cách backend xác định IP client sau proxy của Render, giá trị `sslmode` của kết nối cơ sở dữ liệu trên Render, cấu hình SPF, DKIM, DMARC của tên miền gửi thư, header HSTS trên Render, giới hạn kích thước request của nền tảng Render và thời gian lưu log trên Render.

## 9.2. Nguyên tắc và yêu cầu bảo mật (Security Principles and Requirements)

Yêu cầu bảo mật của dự án được xác định tại [ASR-06 · An ninh và kiểm soát truy cập](02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập), [ASR-10 · Vòng đời dữ liệu và quyền riêng tư](02-architecture-drivers.md#asr-10--vòng-đời-dữ-liệu-và-quyền-riêng-tư), đặc tính Security trong [01](01-overview-and-requirements.md#133-yêu-cầu-phi-chức-năng-non-functional-requirements) và các quy tắc BR-01 đến BR-05, BR-19. Theo [ma trận kiểm chứng ASR](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr), ASR-06 và ASR-10 hiện ở mức đáp ứng một phần.

Các nguyên tắc sau chi phối thiết kế. Cột cuối ghi giới hạn của mức áp dụng thực tế.

| Nguyên tắc | Cách áp dụng trong BusBooking | Giới hạn hiện tại |
|---|---|---|
| Complete Mediation | Mọi yêu cầu nghiệp vụ đi qua P3. P3 đọc trạng thái tài khoản và `token_version` từ D1 ở mỗi yêu cầu có JWT. Route không khai báo bị `denyAll`. P5 kiểm tra chủ vé trên từng bản ghi | — |
| Least Privilege | Backend dùng role cơ sở dữ liệu giới hạn: chỉ `SELECT`, `INSERT` trên `audit.audit_log`, không có `UPDATE (role_id)`. Migration và cấp quyền ADMIN dùng role chủ sở hữu riêng. Actuator chỉ mở `health`, `metrics`, `prometheus` | Trên Render, backend giữ credential chủ sở hữu |
| Separation of Duties | Quyền ADMIN chỉ được cấp, thu hồi ngoài ứng dụng bởi người vận hành cơ sở dữ liệu. Ứng dụng không có API đổi vai trò | Không có phê duyệt hai người |
| Defense in Depth | Quy tắc quan trọng được thực thi ở cả ứng dụng và cơ sở dữ liệu: trigger chặn tạo hoặc nâng ADMIN, `CHECK` tồn ghế và tổng tiền, trigger bảo vệ nhật ký kiểm toán | Actuator và Redis chỉ dựa vào cách ly mạng |
| Fail Secure | Bộ đếm Redis lỗi, hàng chờ đặt vé đầy hoặc cơ sở dữ liệu lỗi tạm thời khi giữ chỗ thì trả `503`. Backend từ chối khởi động khi secret thiếu hoặc yếu, hoặc khi SMTP từ xa không bắt buộc STARTTLS ngoài `dev`. Bước migration dừng khi role ứng dụng có quyền thừa | Kiểm tra quyền của role chạy cùng Flyway: trong Compose ở service `migrate`, backend đã tắt Flyway không tự kiểm lại |
| Secure by Default | Swagger tắt, Actuator và các cổng quản trị chỉ bind loopback, STARTTLS bắt buộc, cookie phiên `HttpOnly`, `SameSite=Strict`, và `Secure` ngoài profile `dev` | Compose mặc định profile `dev`, khi đó cookie phiên không có `Secure` |
| Security Accountability | Sự kiện bảo mật và thao tác nghiệp vụ quan trọng được ghi vào nhật ký kiểm toán chỉ thêm, trong cùng giao dịch với thay đổi | Lần đăng nhập và làm mới phiên bị từ chối ghi bằng giao dịch riêng. Lần bị từ chối thường xuyên chỉ ghi vào file log không chống sửa |
| Data Minimization | Nhật ký chỉ lưu tham chiếu băm của email. Nội dung thư bị xóa sau khi gửi. Không lưu mật khẩu, mã xác minh hay refresh token dạng rõ | Dữ liệu hành khách chưa có thời hạn lưu. Thư hủy chuyến gửi lỗi giữ bản mã chờ đối soát |
| Business Integrity | Giá và số ghế do server quyết định. Tồn ghế là một bộ đếm được cập nhật bằng `UPDATE` có điều kiện. Thứ tự khóa luôn là chuyến trước, vé sau | Xác nhận vé không cần thanh toán |

## 9.3. Tài sản (Assets)

Phạm vi của tài sản được gắn với kho dữ liệu (D) và luồng (A, B) trên DFD.

| Mã | Tài sản | Phạm vi | Thuộc tính ưu tiên |
|---|---|---|---|
| A-01 | Danh tính và thông tin xác thực | Hash mật khẩu, secret TOTP đã mã hóa, mã xác minh email và mã đặt lại mật khẩu dạng HMAC (D1) | Confidentiality, Integrity |
| A-02 | Phiên và token | Access JWT, refresh token, CSRF token (D0); hash refresh token và `token_version` (D1) | Confidentiality, Integrity |
| A-03 | Vai trò và quyền quản trị | Vai trò USER, ADMIN, trạng thái 2FA, ma trận quyền của P3, đường cấp quyền P11 | Integrity |
| A-04 | Secret và khóa mật mã | `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, mật khẩu của hai role cơ sở dữ liệu, mật khẩu SMTP | Confidentiality, Integrity |
| A-05 | Chuyến và tồn ghế | Lịch chuyến, giá, sức chứa, tồn ghế (D3) và danh mục được chuyến tham chiếu (D2) | Integrity, Availability |
| A-06 | Vé | Vé, trạng thái, chủ vé, giá đã chốt, hoàn tiền, khóa chống trùng (D3) | Confidentiality, Integrity, Non-repudiation |
| A-07 | Dữ liệu cá nhân | Họ tên, SĐT hành khách (D3); email, họ tên, SĐT chủ tài khoản (D1) | Confidentiality |
| A-08 | Nhật ký kiểm toán | `audit.audit_log` (D5), `security-audit.log` (D7) | Integrity, Non-repudiation, Availability |
| A-09 | Thư gửi ra ngoài | Mã xác minh, mã đặt lại, thư báo đăng ký, cảnh báo bảo mật, thư hủy chuyến (D4, B6) | Confidentiality, Integrity, Authenticity |
| A-10 | Khả năng phục vụ | Pool kết nối cơ sở dữ liệu, suất xử lý đặt vé, CPU cho BCrypt, bộ đếm giới hạn tần suất (D6), hạn mức SMTP | Availability |

## 9.4. Mô hình và ranh giới tin cậy (Trust Model and Trust Boundaries)

Hệ thống có năm thực thể ngoài: E1 GUEST hoặc USER, E2 ADMIN, E3 người vận hành cơ sở dữ liệu, E4 nhà cung cấp SMTP và E5 hệ thống giám sát. Chỉ E1 và E2 tương tác qua API. E3 và E5 tương tác qua đường vận hành, E4 nhận email từ hệ thống. Danh mục tiến trình, kho dữ liệu và 53 luồng dữ liệu được mô tả tại [sơ đồ luồng dữ liệu bảo mật](diagrams/security-dfd/).

**Vùng tin cậy** (trust zone) là tập phần tử có cùng mức tin cậy hoặc quyền hạn. **Ranh giới tin cậy** (trust boundary) là ranh giới giữa hai vùng, nơi dữ liệu hoặc lệnh đổi mức tin cậy và phải được kiểm soát. Ranh giới không phải một thành phần; cơ chế kiểm soát tại ranh giới được thực thi bởi các thành phần ở hai phía.

| Mã | Vùng tin cậy | Phần tử | Mức tin cậy |
|---|---|---|---|
| Z0 | Bên ngoài, không tin cậy | E1, E2, E4 | Người dùng, client tự viết, nhà cung cấp SMTP; hệ thống không kiểm soát |
| Z1 | Trình duyệt | P1, D0 | Mã giao diện do hệ thống phát hành nhưng chạy trên thiết bị người dùng; máy chủ coi mọi dữ liệu từ vùng này là chưa tin cậy |
| Z2 | Máy chủ ứng dụng | P2, P3, P8, P9, D6, D7 | Tiến trình do hệ thống kiểm soát nhưng nhận dữ liệu chưa xác thực |
| Z3 | Đã xác thực và phân quyền | P4, P5, P6, P7 | Mọi yêu cầu mang danh tính đã kiểm chứng: ẩn danh được phép, USER, hoặc ADMIN đã bật 2FA. ADMIN chưa bật 2FA chỉ tới P4 (hồ sơ, đổi mật khẩu, thiết lập 2FA) |
| Z4 | Dữ liệu nghiệp vụ | D1, D2, D3, D4 | Bảng trong schema `public`, truy cập bằng role ứng dụng có quyền tối thiểu |
| Z5 | Nhật ký kiểm toán | D5 | Schema `audit`; role ứng dụng chỉ thêm và đọc |
| Z6 | Mạng giám sát nội bộ | P10, E5 | Không xác thực; chỉ được bảo vệ bằng cách ly mạng |
| Z7 | Quản trị cơ sở dữ liệu | E3, P11 | Quyền chủ sở hữu cơ sở dữ liệu, cao hơn ứng dụng |

Ranh giới tin cậy được đặt tại nơi mức tin cậy hoặc quyền hạn thay đổi giữa hai vùng.

| Mã | Giữa hai vùng | Luồng đi qua | Cơ chế kiểm soát tại ranh giới | Khác biệt giữa môi trường |
|---|---|---|---|---|
| TB1 | Z0 Bên ngoài ↔ Z1 Trình duyệt | A1–A4 | Trình duyệt thực thi các chỉ thị do P2, P3 gửi: CSP chỉ cho script cùng nguồn, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy` ([`nginx-app.conf`](../deploy/nginx/nginx-app.conf)); cookie phiên `HttpOnly`, `SameSite=Strict`, thêm `Secure` và tiền tố `__Host-` ngoài profile `dev` ([ADR-011](adr/ADR-011-secure-browser-sessions.md)). P1 escape dữ liệu trước khi chèn vào `innerHTML` | Compose mặc định profile `dev`: cookie không có `Secure` và `__Host-` |
| TB2 | Z0, Z1 ↔ Z2 Máy chủ ứng dụng | A7–A9, B6 | P2: thân request tối đa 1 MB, ghi đè `X-Forwarded-For`. P3: CORS theo danh sách origin, giới hạn tần suất, chuẩn hóa lỗi. P9: STARTTLS bắt buộc với máy chủ SMTP từ xa ngoài `dev` | HTTPS khi bật [overlay TLS](../deploy/compose.tls.yaml) hoặc trên Render; Compose mặc định HTTP trên loopback. Compose chỉ tin `X-Forwarded-For` từ Nginx `172.31.241.2`; Render dùng chiến lược `native` của Tomcat |
| TB3 | Z2 ↔ Z3 Đã xác thực | A15–A22, B1–B5, B19 | P3: JWT, trạng thái tài khoản, `token_version`, ma trận route → vai trò, authority `ADMIN_WITH_2FA` cho `/api/admin/**` ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)). Chiều ngược chỉ chuyển sự kiện và yêu cầu gửi thư do Z3 tạo | Như nhau |
| TB4 | Z2, Z3 ↔ Z4 Dữ liệu nghiệp vụ | A14, A27–A32, B8, B9 | PostgreSQL: grant theo bảng và cột, trigger chặn tạo hoặc nâng ADMIN ([V11](../src/main/resources/db/migration/V11__identity_hardening.sql)); `MigrationPreflight` chạy cùng Flyway và dừng khi role ứng dụng có quyền thừa | Compose: kiểm tra chạy ở service `migrate`, lỗi thì `backend` không được khởi động. Render: kiểm tra chạy ở chính backend |
| TB5 | Z2, Z3 ↔ Z5 Nhật ký kiểm toán | A33, B10 | PostgreSQL: chỉ cấp `SELECT`, `INSERT`; trigger chặn `UPDATE`, `TRUNCATE` và xóa sự kiện chưa đủ 90 ngày; dọn dữ liệu chỉ qua `audit.prune_expired()` ([ADR-006](adr/ADR-006-isolate-audit-schema.md)) | Như nhau |
| TB6 | Z2, Z3, Z4 ↔ Z6 Mạng giám sát | B11, B12, B20 | Actuator trên cổng 8081 riêng, chỉ mở `health`, `metrics`, `prometheus`, không xác thực; P5, P9 tự lấy mẫu nên việc đọc số liệu không mở kết nối cơ sở dữ liệu. Riêng `/readyz` (chỉ trả trạng thái) mở trên cổng API. postgres-exporter đăng nhập bằng role ứng dụng | Compose: host chỉ publish loopback; exporter chỉ chạy với profile `metrics`, `dashboard`. Render: Actuator chỉ lắng nghe trên loopback |
| TB7 | Z7 Quản trị cơ sở dữ liệu ↔ Z4, Z5 | B14–B16 | P11 cấp, thu hồi quyền và khôi phục 2FA; ghi sự kiện, thu hồi phiên và xóa TOTP trong cùng giao dịch; đổi `role_id` ngoài script thì trigger ghi `admin.role_changed` | Compose: chỉ P11 và service `migrate` dùng role chủ sở hữu, role này là superuser của PostgreSQL. Render: backend giữ credential chủ sở hữu và tự chạy Flyway ([7.4](07-deployment-and-operations.md#74-cloud-deployment)) |

**Các ranh giới tin cậy trọng yếu**

- P3 là điểm duy nhất xác lập danh tính, tại TB3. Sau TB3, kiểm soát truy cập theo bản ghi được thực hiện tại P5 (chủ vé).
- Luồng A9 đi qua TB2 thẳng tới P3 mà không qua P2. Trên luồng này, P3 chịu trách nhiệm kiểm soát dữ liệu đầu vào và không có giới hạn kích thước request, CSP và HSTS của P2; bốn header còn lại (`nosniff`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`) do P3 tự gửi. Trong Compose, cổng API trực tiếp chỉ bind loopback.
- Luồng B6 đi qua TB2 theo chiều ra, chuyển mã xác minh và mã đặt lại dạng rõ tới E4. Tính bí mật của nội dung thư sau khi rời hệ thống phụ thuộc vào nhà cung cấp SMTP và hộp thư người nhận.
- Z7 bỏ qua mọi kiểm soát của ứng dụng khi đi qua TB7. Mức phân tách quyền giữa Z2 và Z7 phụ thuộc môi trường triển khai: trên Render, backend giữ quyền của Z7.
- Z6 và D6 khi dùng Redis không có xác thực và chỉ được bảo vệ bằng cách ly mạng.

## 9.5. Mô hình mối đe dọa (Threat Model)

Mỗi phần tử DFD được phân tích theo STRIDE: Spoofing (S), Tampering (T), Repudiation (R), Information disclosure (I), Denial of service (D), Elevation of privilege (E). Mỗi threat được gắn với phần tử DFD, tài sản và yêu cầu ASVS 4.0.3 liên quan.

Trạng thái kiểm soát phản ánh mức thực thi của cơ chế hiện có trong mã nguồn hiện hành, không phải mức độ rủi ro:

- **Chưa kiểm soát (Unmitigated):** không có cơ chế ngăn kịch bản.
- **Kiểm soát một phần (Partially Mitigated):** có cơ chế nhưng còn điều kiện để kịch bản xảy ra. Giới hạn được mô tả ở [9.7](#97-rủi-ro-còn-lại-và-ngoại-lệ-residual-risks-and-exceptions).
- **Đã kiểm soát (Mitigated):** cơ chế hiện có ngăn được kịch bản đã mô tả. Threat được giữ lại để truy vết kiểm soát và kiểm thử hồi quy. Rủi ro liên quan có thể vẫn còn.

| Nhóm | Phạm vi | Số threat | Chưa kiểm soát | Kiểm soát một phần | Đã kiểm soát |
|---|---|---:|---:|---:|---:|
| EXT | Tác nhân bên ngoài | 3 | 0 | 1 | 2 |
| REQ | Tiếp nhận và xử lý yêu cầu | 9 | 0 | 3 | 6 |
| IAM | Xác thực, phiên và phân quyền | 18 | 1 | 5 | 12 |
| BIZ | Nghiệp vụ đặt vé | 4 | 1 | 0 | 3 |
| INT | Luồng nội bộ và vận hành | 4 | 0 | 3 | 1 |
| SVC | Tích hợp email | 2 | 0 | 2 | 0 |
| DS | Kho dữ liệu | 7 | 0 | 6 | 1 |
| Tổng | | 47 | 2 | 20 | 25 |

| ID | STRIDE | Kịch bản | Phần tử DFD | Tài sản | ASVS | Trạng thái |
|---|---|---|---|---|---|---|
| EXT-01 | R | USER chối bỏ thao tác giữ, xác nhận, hủy vé | E1 → P5 (A17) | A-06, A-08 | 7.1.3 | Đã kiểm soát |
| EXT-02 | R | ADMIN chối bỏ thao tác quản trị | E2 → P5, P6 (A17, A19) | A-05, A-06, A-08 | 7.1.3 | Đã kiểm soát |
| EXT-03 | R | Thiếu sự kiện để phát hiện tấn công và truy nguồn | P3–P8 → D5, D7 | A-08 | 7.1.3, 7.1.4, 7.2.1, 7.2.2 | Kiểm soát một phần |
| REQ-01 | S | Xác định sai IP client sau proxy | A9, A10 | A-10, A-01 | 14.5.4 | Kiểm soát một phần |
| REQ-02 | T | SQL injection | P4–P8 → D1–D5 | A-01, A-05, A-06, A-07 | 5.3.4 | Đã kiểm soát |
| REQ-03 | T/E | Gán thuộc tính nhạy cảm qua request | A15, A17, A19 | A-03, A-05, A-06 | 5.1.2 | Đã kiểm soát |
| REQ-04 | I | Response lộ thuộc tính nội bộ | A16, A18, A20, A22 | A-01, A-02 | — | Đã kiểm soát |
| REQ-05 | I | Lộ stack trace, câu SQL, thông điệp lỗi | A11 | A-04, A-07 | 7.4.1 | Đã kiểm soát |
| REQ-06 | D | Thân request quá lớn trên luồng truy cập trực tiếp | A9 | A-10 | — | Kiểm soát một phần |
| REQ-07 | D | Dồn request vào API đọc công khai | A17, A19 | A-10 | 11.1.4 | Kiểm soát một phần |
| REQ-08 | D | Một USER chiếm hết năng lực xử lý đặt vé | A17 → P5 | A-10, A-05 | 11.1.4 | Đã kiểm soát |
| REQ-09 | D | Tham số ngày ngoài phạm vi gây lỗi máy chủ | A17 | A-10 | 5.1.4 | Đã kiểm soát |
| IAM-01 | S | Dò mật khẩu, credential stuffing | E1 → P4 (A15) | A-01, A-02 | 2.1.1, 2.1.7, 2.1.9, 2.2.1 | Đã kiểm soát |
| IAM-02 | S/T | Giả mạo hoặc sửa access token | A15, A16 | A-02, A-03 | 3.5.3 | Đã kiểm soát |
| IAM-03 | S | Đoán mã đặt lại mật khẩu | E1 → P4, B1 → B6 | A-01 | 2.2.1, 2.5.1 | Đã kiểm soát |
| IAM-04 | S/E | Dùng phiên sau khi bị thu hồi | A14 | A-02, A-03 | 3.3.1, 3.3.3 | Đã kiểm soát |
| IAM-05 | R | Không truy vết được thay đổi quyền ADMIN | E3 → P11 → D1 (B14–B17) | A-03, A-08 | 7.1.3 | Kiểm soát một phần |
| IAM-06 | I | Lộ access token phía trình duyệt | D0, A5, A6 | A-02 | 3.2.3, 8.2.2 | Kiểm soát một phần |
| IAM-07 | I | Dò tài khoản chưa xác minh qua gửi lại mã | A15 | A-07 | — | Đã kiểm soát |
| IAM-08 | D | Gửi hàng loạt thư báo đăng ký vào hộp thư người khác | A15 → B1 → B6 | A-09, A-10 | 11.1.4 | Kiểm soát một phần |
| IAM-09 | D | Cố ý khóa đăng nhập của người khác | A15 | A-10 | 2.2.1 | Chưa kiểm soát |
| IAM-10 | E | Gọi chức năng quản trị khi chưa đủ quyền | A15–A22 | A-03 | 4.1.3, 4.3.1 | Đã kiểm soát |
| IAM-11 | E/I | Truy cập vé của người khác | A17 | A-06, A-07 | 4.2.1 | Đã kiểm soát |
| IAM-12 | S/E | Phiên dài, không xác thực lại trước thao tác quản trị | A15, A16, D0 | A-02, A-03 | 3.3.2, 3.7.1, 4.3.3 | Kiểm soát một phần |
| IAM-13 | D | Làm đầy bộ đếm giới hạn tần suất | A12, A13, D6 | A-10 | 2.2.1 | Đã kiểm soát |
| IAM-14 | S | Dò mã TOTP khi đã biết mật khẩu ADMIN | E2 → P4 (A15) | A-01, A-03 | 2.2.1, 2.8.4 | Kiểm soát một phần |
| IAM-15 | S/E | Chiếm trước tài khoản bằng email chưa xác minh | E1 → P4 (A15, A27) | A-01, A-06, A-07 | 1.2.4, 2.2.1, 2.5.x | Đã kiểm soát |
| IAM-16 | S | Chủ tài khoản không được báo khi thông tin xác thực thay đổi | P4 (A15, A16) | A-01, A-03 | 2.2.3, 2.5.5 | Đã kiểm soát |
| IAM-17 | I | Dò ID vé qua khác biệt mã phản hồi | A17 | A-06 | 4.2.1 | Đã kiểm soát |
| IAM-18 | S/E | Gắn thiết bị 2FA đầu tiên cho ADMIN bằng mật khẩu hoặc hộp thư bị lộ | A15, A16 → P4 | A-01, A-03 | 2.8.1, 4.3.1 | Đã kiểm soát |
| BIZ-01 | T | Sửa giá, tổng tiền trong request giữ chỗ | A17 → A29 | A-05, A-06 | 11.1.1 | Đã kiểm soát |
| BIZ-02 | T | Chuyển trạng thái vé sai quy trình | A17, A29 | A-06 | 11.1.1 | Đã kiểm soát |
| BIZ-03 | T | Bán vượt số ghế khi đặt đồng thời | A29 | A-05 | 11.1.6 | Đã kiểm soát |
| BIZ-04 | D | Chiếm ghế không trả tiền | A17, A29 | A-05, A-10 | 11.1.2, 11.1.3, 11.1.5 | Chưa kiểm soát |
| INT-01 | E | Cấp quyền ADMIN ngoài ứng dụng | E3 → P11 → D1, D5 | A-03 | 1.2.1, 2.5.7 | Kiểm soát một phần |
| INT-02 | E | Backend nắm quyền cơ sở dữ liệu vượt mức cần | P3–P9 → D1–D5 | A-03, A-04, A-08 | 1.2.1 | Kiểm soát một phần |
| INT-03 | T | Phụ thuộc phần mềm có lỗ hổng | Build và triển khai | Tất cả | 1.14.3, 14.2.1, 14.2.5 | Kiểm soát một phần |
| INT-04 | I | Actuator không xác thực trong mạng nội bộ | P10 (Z6, TB6) | A-10 | 1.2.2, 14.1.3 | Đã kiểm soát |
| SVC-01 | I | Mã xác minh và dữ liệu vé bị lộ trên kênh email | B6 | A-09, A-01, A-07 | 2.5.1, 2.7.4, 9.2.1 | Kiểm soát một phần |
| SVC-02 | S | Giả mạo email của BusBooking | B6 → E4 | A-09 | — | Kiểm soát một phần |
| DS-01 | I | Lộ bí mật xác thực khi lộ bản sao cơ sở dữ liệu | D1, D4 | A-01, A-02 | 2.4.1, 6.2.x | Đã kiểm soát |
| DS-02 | T | Sửa hoặc xóa nhật ký kiểm toán | D5, D7 | A-08 | 7.3.3 | Kiểm soát một phần |
| DS-03 | I | Nhật ký làm lộ email người dùng | D5, D7, A22 | A-07, A-08 | 7.1.2 | Kiểm soát một phần |
| DS-04 | T/E | Cấu hình mặc định làm yếu kiểm soát | Cấu hình triển khai | A-03, A-01 | 2.5.4, 14.3.2 | Kiểm soát một phần |
| DS-05 | I | Lộ secret và khóa mật mã | Biến môi trường | A-04 | 6.2.4, 6.4.1, 6.4.2 | Kiểm soát một phần |
| DS-06 | I | Dữ liệu cá nhân không có vòng đời | D1, D3, D4 | A-07 | 8.3.2, 8.3.8 | Kiểm soát một phần |
| DS-07 | I/T | Kênh tới cơ sở dữ liệu không kiểm tra chứng chỉ | D1–D5 (TB4, TB5) | A-04, A-07 | 1.9.1, 9.2.1, 9.2.2 | Kiểm soát một phần |

## 9.6. Các biện pháp kiểm soát bảo mật (Security Controls)

Mỗi nhóm kiểm soát gồm mục tiêu, thành phần thực thi và bảng tham chiếu. Cột Verification Reference chỉ dẫn tới kết quả đã được ghi trong chương 08. Kiểm soát có kiểm thử nhưng chưa có kết quả trong 08 được ghi là "chưa ghi nhận trong 08".

### Xác thực và quản lý phiên (Authentication and Session Management)

P3 xác lập danh tính cho mọi yêu cầu, P4 quản lý thông tin xác thực và vòng đời phiên. Hệ thống dùng phiên stateless: access JWT ngắn hạn kết hợp refresh token lưu băm trong D1 ([ADR-011](adr/ADR-011-secure-browser-sessions.md)). ADMIN dùng xác thực hai pha bằng TOTP ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)).

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Access JWT HS256 hạn 15 phút, cố định thuật toán; claim `ver` được so với `users.token_version` ở mỗi yêu cầu, nên đăng xuất, đổi mật khẩu hoặc đổi vai trò thu hồi phiên ngay | [`JwtService`](../src/main/java/com/example/busbooking/identity/internal/security/JwtService.java), [`CurrentUserLoader`](../src/main/java/com/example/busbooking/identity/internal/security/CurrentUserLoader.java) | IAM-02, IAM-04 | [8.2](08-verification-and-validation.md#truy-vết-yêu-cầu-đến-dữ-liệu), [8.5.5](08-verification-and-validation.md#855-rfc-7519-rfc-8725-rfc-6238--rfc-9110) |
| Refresh token ngẫu nhiên trong cookie `HttpOnly`, `SameSite=Strict`, thêm `Secure` ngoài profile `dev`; xoay vòng mỗi lần dùng, dùng lại thì thu hồi mọi phiên; refresh và đăng xuất bằng cookie cần CSRF token | [`AuthSessionCookies`](../src/main/java/com/example/busbooking/identity/internal/security/AuthSessionCookies.java), [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) | IAM-04, IAM-06 | [8.2](08-verification-and-validation.md#hợp-đồng-openapi-của-luồng-xác-thực), [8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12) |
| Thời hạn phiên: USER 7 ngày; ADMIN tối đa 12 giờ và hết sau 30 phút không làm mới (`AUTH_ADMIN_SESSION_ABSOLUTE`, `AUTH_ADMIN_SESSION_IDLE`) | `AuthService` | IAM-12 | [8.3 gia cố bảo mật](08-verification-and-validation.md#gia-cố-bảo-mật-ngày-15122026) |
| TOTP bắt buộc cho thao tác quản trị, mỗi mã chỉ dùng một lần; sai 5 lần liên tiếp thì khóa đăng nhập bằng TOTP 1 giờ | [`TotpService`](../src/main/java/com/example/busbooking/identity/internal/application/TotpService.java), [V11](../src/main/resources/db/migration/V11__identity_hardening.sql) | IAM-10, IAM-14 | [8.3 gia cố bảo mật](08-verification-and-validation.md#gia-cố-bảo-mật-ngày-15122026) |
| Mật khẩu mới 12–128 ký tự, không ép thành phần, chặn 10.000 mật khẩu phổ biến; BCrypt sau SHA-256; dùng hash giả khi email không tồn tại để cân bằng thời gian phản hồi | [`AuthInputPolicy`](../src/main/java/com/example/busbooking/identity/internal/application/AuthInputPolicy.java), [`common-passwords.txt`](../src/main/resources/common-passwords.txt), [`BCryptPasswordHasher`](../src/main/java/com/example/busbooking/identity/internal/security/BCryptPasswordHasher.java) | IAM-01 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Mã xác minh và mã đặt lại 8 chữ số, lưu dạng HMAC-SHA256, hạn 10 phút, tối đa 5 lần sai mỗi mã, cách nhau ít nhất 60 giây giữa hai lần cấp | [`HmacVerificationCodeProvider`](../src/main/java/com/example/busbooking/identity/internal/security/HmacVerificationCodeProvider.java), [`EmailVerificationService`](../src/main/java/com/example/busbooking/identity/internal/application/EmailVerificationService.java), `PasswordResetService` | IAM-03 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Đăng ký, quên mật khẩu và gửi lại mã luôn trả `202`; đặt lại mật khẩu áp dụng cả cho tài khoản chưa xác minh và vô hiệu mật khẩu cũ; tài khoản chưa xác minh bị xóa sau 7 ngày; xác minh email yêu cầu cả mã và mật khẩu đã đăng ký | `AuthService`, `EmailVerificationService`, `PasswordResetService` | IAM-07, IAM-15 | [8.3 gia cố bảo mật](08-verification-and-validation.md#gia-cố-bảo-mật-ngày-15122026), [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026), [8.3 xác minh email](08-verification-and-validation.md#xác-minh-email-kèm-mật-khẩu-ngày-16122026) |
| Thiết lập 2FA lần đầu yêu cầu mã dùng một lần do người vận hành cấp, hạn 24 giờ; tài khoản ứng dụng không ghi được cột chứa mã | `TotpService`, `admin-account.sql`, `V14__admin_enrollment_code.sql` | IAM-18 | [8.3 mã thiết lập 2FA](08-verification-and-validation.md#mã-thiết-lập-2fa-cho-admin-ngày-16122026) |
| Thư cảnh báo khi đổi mật khẩu, đặt lại mật khẩu, bật TOTP (kể cả thay thiết bị) và khi TOTP bị khóa | `UserService`, `PasswordResetService`, `TotpService`, [V12](../src/main/resources/db/migration/V12__notification_security_alert.sql) | IAM-16 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |

### Phân quyền và kiểm soát truy cập (Authorization and Access Control)

Phân quyền được thực thi ở hai lớp. P3 áp dụng ma trận route → vai trò. P5 kiểm tra quyền trên từng vé. Quyền ADMIN được quản lý ngoài ứng dụng ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)), và cơ sở dữ liệu chặn việc nâng quyền từ role ứng dụng.

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Ma trận route → vai trò cho toàn bộ API, route không khai báo bị `denyAll`; `/api/admin/**` cần `ADMIN_WITH_2FA` | [`SecurityConfig`](../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java) | IAM-10 | [8.5.2](08-verification-and-validation.md#852-owasp-api-security-top-10-2023) |
| Kiểm tra chủ vé trong service; vé của tài khoản khác trả `404` như vé không tồn tại | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) | IAM-11, IAM-17 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Không có API đổi vai trò; cấp và thu hồi ADMIN qua script có audit, thu hồi phiên và xóa TOTP trong cùng giao dịch | [`admin-account.sql`](../deploy/admin-account.sql) | REQ-03, INT-01, IAM-05 | [8.3](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) |
| Role ứng dụng không có `UPDATE (role_id)`; trigger chặn tạo hoặc nâng ADMIN và ghi `admin.role_changed` khi vai trò đổi ngoài script | [V11](../src/main/resources/db/migration/V11__identity_hardening.sql) | INT-02, IAM-05 | [8.3](08-verification-and-validation.md#nâng-cấp-cơ-sở-dữ-liệu-và-quyền-quản-trị) |

### Kiểm tra đầu vào và toàn vẹn nghiệp vụ (Input Validation and Business Logic)

Đầu vào được kiểm tra tại lớp web bằng DTO có kiểu. Quy tắc nghiệp vụ quan trọng được giữ ở cả service và ràng buộc cơ sở dữ liệu ([ADR-004](adr/ADR-004-store-trip-seat-capacity.md), [ADR-012](adr/ADR-012-implement-booking-lifecycle.md)).

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Truy vấn tham số hóa qua `JdbcTemplate` và JPA | Các adapter `internal/persistence` | REQ-02 | [8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12) |
| DTO từ chối trường lạ và enum dạng số; response chỉ chứa trường công khai | [`BookingRequest`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingRequest.java) và các DTO khác | REQ-03, REQ-04, BIZ-01 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| `departureDate` chỉ nhận giá trị trong [hôm qua, một năm sau]; lỗi ngày trả `400` | [`TripController`](../src/main/java/com/example/busbooking/discovery/internal/web/TripController.java), [`GlobalExceptionHandler`](../src/main/java/com/example/busbooking/platform/internal/http/GlobalExceptionHandler.java) | REQ-09 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Giữ ghế bằng một `UPDATE` có điều kiện trên tồn ghế; khóa chuyến trước vé; giá chốt từ chuyến; `CHECK` tổng tiền, trạng thái và hạn giữ chỗ | [`TripRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/TripRepositoryAdapter.java), [V3](../src/main/resources/db/migration/V3__core.sql) | BIZ-01, BIZ-02, BIZ-03 | [8.2](08-verification-and-validation.md#đặt-vé-và-quản-lý-chuyến) |
| Lỗi được chuẩn hóa thành `ApiError` kèm mã yêu cầu, không chứa stack trace hay câu SQL | `GlobalExceptionHandler`, `JsonAuthenticationEntryPoint`, `JsonAccessDeniedHandler` | REQ-05 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) (`ErrorContractTest`) |

### Giới hạn tài nguyên và chống lạm dụng (Application Resource and Abuse Protection)

P3 giới hạn tần suất cho các API xác thực. P5 giới hạn số yêu cầu đặt vé đồng thời. P9 giới hạn thư báo đăng ký. Bộ đếm của P3 dùng bộ nhớ JVM với một bản sao và Redis với nhiều bản sao.

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Giới hạn tần suất theo IP cho 7 API xác thực và theo tài khoản cho đăng nhập, đổi mật khẩu và 2FA; Redis lỗi thì trả `503` | [`AuthRateLimitFilter`](../src/main/java/com/example/busbooking/identity/internal/security/ratelimit/AuthRateLimitFilter.java) (theo IP), [`AuthController`](../src/main/java/com/example/busbooking/identity/internal/web/AuthController.java) và [`UserController`](../src/main/java/com/example/busbooking/identity/internal/web/UserController.java) (theo tài khoản), [`RedisAuthRateLimiter`](../src/main/java/com/example/busbooking/identity/internal/security/ratelimit/RedisAuthRateLimiter.java) | IAM-01, IAM-03, IAM-14 | [8.2](08-verification-and-validation.md#email-xác-thực-và-giới-hạn-tần-suất) |
| Bảng đếm trong bộ nhớ tối đa 100.000 khóa, khi đầy thì loại cửa sổ cũ nhất; Redis dùng chính sách `volatile-ttl` | [`AuthRequestRateLimiter`](../src/main/java/com/example/busbooking/identity/internal/security/ratelimit/AuthRequestRateLimiter.java), [`compose.scale.yaml`](../deploy/compose.scale.yaml) | IAM-13 | `AuthRequestRateLimiterTest`, chưa ghi nhận trong 08 |
| Mỗi tài khoản tối đa 2 yêu cầu giữ, xác nhận, hủy vé đồng thời trên mỗi instance; vượt mức trả `503` ngay | [`BookingAdmission`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingAdmission.java) | REQ-08 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Mỗi địa chỉ nhận tối đa một thư báo đăng ký trong 24 giờ khi dùng hàng đợi email | [`OutboxNotifications`](../src/main/java/com/example/busbooking/notification/internal/OutboxNotifications.java), [V13](../src/main/resources/db/migration/V13__notification_notice_throttle.sql) | IAM-08 | `NotificationQueueIntegrationTest`, chưa ghi nhận trong 08 |
| Thân request tối đa 1 MB trên luồng qua P2 | [`nginx-app.conf`](../deploy/nginx/nginx-app.conf) | REQ-06 | Cấu hình |

### Bảo vệ dữ liệu và mật mã (Data Protection and Cryptography)

Bí mật xác thực không được lưu dạng rõ. Ba khóa ứng dụng độc lập được kiểm tra khi khởi động. Kênh SMTP được bảo vệ bằng STARTTLS. Nội dung email nằm ngoài phạm vi bảo vệ của hệ thống sau khi được gửi đi.

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| BCrypt cho mật khẩu, HMAC-SHA256 cho mã email, SHA-256 cho refresh token, AES-256-GCM có AAD cho secret TOTP và nội dung thư trong hàng đợi | `BCryptPasswordHasher`, `HmacVerificationCodeProvider`, [`PayloadCipher`](../src/main/java/com/example/busbooking/platform/api/PayloadCipher.java) | DS-01 | [8.5.3](08-verification-and-validation.md#853-owasp-asvs-v403-levels-12) |
| `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET` là ba khóa độc lập, thiếu hoặc yếu thì backend không khởi động | `JwtProperties`, `HmacVerificationCodeProvider`, `PayloadCipher`, [7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật) | DS-05 | Kiểm tra khi khởi động |
| Thư đã gửi bị xóa nội dung, job bị xóa sau một ngày, riêng thư hủy chuyến gửi lỗi giữ bản mã chờ đối soát; mã còn hiệu lực dưới 30 giây không được gửi ([ADR-005](adr/ADR-005-use-transactional-email-outbox.md)) | `NotificationJobs` | SVC-01, DS-06 | [8.3](08-verification-and-validation.md#xử-lý-bất-đồng-bộ-và-phục-hồi) cho mã sát hạn; việc xóa nội dung chưa ghi nhận trong 08 |
| SMTP tới máy chủ từ xa phải bắt buộc STARTTLS ngoài profile `dev` | [`SmtpTransportGuard`](../src/main/java/com/example/busbooking/notification/internal/SmtpTransportGuard.java) | SVC-01 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |

### Ghi nhật ký và giám sát bảo mật (Security Logging and Monitoring)

P8 ghi sự kiện kiểm toán vào D5 trong giao dịch nghiệp vụ và sao chép vào D7. Lần bị từ chối thường xuyên chỉ được ghi vào D7 để không tạo tải ghi lên cơ sở dữ liệu ([ADR-006](adr/ADR-006-isolate-audit-schema.md)).

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Nhật ký kiểm toán chỉ thêm, ghi cùng giao dịch với thay đổi, gồm thao tác quản trị, xác nhận và hủy vé, sự kiện xác thực; lần đăng nhập và làm mới phiên bị từ chối ghi bằng giao dịch riêng; email lưu dạng tham chiếu băm; sự kiện có `client_ip` | [`JdbcAuditRecorder`](../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java), [V5](../src/main/resources/db/migration/V5__audit.sql) | EXT-01, EXT-02, DS-02, DS-03 | [8.3](08-verification-and-validation.md#tính-toàn-vẹn-của-nhật-ký-kiểm-toán) |
| Lần bị từ chối ở chuỗi filter (`401` do thiếu hoặc sai JWT, `403` do phân quyền hoặc CSRF, `429` theo IP) và sai mã xác minh email được ghi vào `security-audit.log` kèm IP, đã lọc ký tự điều khiển | [`SecurityLog`](../src/main/java/com/example/busbooking/platform/api/SecurityLog.java), [`RequestCorrelationFilter`](../src/main/java/com/example/busbooking/platform/api/RequestCorrelationFilter.java), [`logback-spring.xml`](../src/main/resources/logback-spring.xml) | EXT-03 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Cảnh báo Prometheus khi `401`, `403`, `429` tăng đột biến | [`alerts.yml`](../deploy/observability/alerts.yml) | EXT-03 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |

### Cấu hình an toàn và chuỗi cung ứng phần mềm (Secure Configuration and Software Supply Chain)

Cấu hình mặc định của ứng dụng ưu tiên an toàn. Quyền cơ sở dữ liệu được tách giữa migration và runtime ([ADR-010](adr/ADR-010-use-module-owned-migrations.md)). Image và phụ thuộc được kiểm soát trong pipeline build.

| Security Control | Implementation Reference | Threat Reference | Verification Reference |
|---|---|---|---|
| Trong Compose, migration chạy ở service `migrate` một lần với role chủ sở hữu; backend dùng role ứng dụng và tắt Flyway; `MigrationPreflight` chạy cùng Flyway và dừng bước migration khi role ứng dụng có quyền thừa | [`compose.yaml`](../compose.yaml), [`MigrationPreflight`](../src/main/java/com/example/busbooking/audit/internal/MigrationPreflight.java) | INT-02, DS-02 | [8.3 gia cố bảo mật](08-verification-and-validation.md#gia-cố-bảo-mật-ngày-15122026) |
| Actuator trên cổng riêng chỉ mở `health`, `metrics`, `prometheus`, không hiện chi tiết health; PostgreSQL, Mailpit, API, Actuator và UI chỉ bind loopback của host | `application.properties`, `compose.yaml` | INT-04, DS-04 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Swagger tắt mặc định; cấu hình kiểm thử không nằm trong JAR; `prod` và Render không nạp dữ liệu demo | `application.properties`, `render.yaml` | DS-04 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026) |
| Header bảo mật và CSP ở Nginx và Render; HSTS ở overlay TLS của Compose | [`nginx-app.conf`](../deploy/nginx/nginx-app.conf), [`nginx-tls.conf`](../deploy/nginx/nginx-tls.conf), `render.yaml` | IAM-06 | Cấu hình; HSTS trên Render chưa kiểm chứng |
| Image chạy bằng user không phải root, base image ghim theo digest; Dependabot cho Maven, Docker, GitHub Actions; CI quét Trivy và dừng khi có lỗ hổng CRITICAL đã có bản vá | [`Dockerfile`](../Dockerfile), [`dependabot.yml`](../.github/dependabot.yml), [`ci.yml`](../.github/workflows/ci.yml) | INT-03 | [8.3 đợt 2](08-verification-and-validation.md#gia-cố-bảo-mật-đợt-2-ngày-15122026); bước Trivy trong CI chưa ghi nhận lần chạy |

## 9.7. Rủi ro còn lại và ngoại lệ (Residual Risks and Exceptions)

Bảng dưới gồm các threat chưa kiểm soát hoặc kiểm soát một phần, và các threat đã kiểm soát nhưng cơ chế còn giới hạn. Trạng thái xử lý:

- **Accepted:** rủi ro được chấp nhận theo yêu cầu đã phê duyệt của dự án, hoặc theo quyết định ghi tại kế hoạch khắc phục ([mục 2](security-implementation-plan.md#2-quyết-định-cho-từng-threat-còn-mở) và [mục 5](security-implementation-plan.md#5-trì-hoãn-p2-và-chấp-nhận-rủi-ro)).
- **Deferred:** nằm ngoài phạm vi Phase 2 theo [1.4.2](01-overview-and-requirements.md#142-phạm-vi-phase-2), hoặc ngoài phạm vi kỹ thuật theo [kế hoạch khắc phục](security-implementation-plan.md#5-trì-hoãn-p2-và-chấp-nhận-rủi-ro).
- **Pending Decision:** đã xác định giới hạn nhưng chưa có quyết định chấp nhận hoặc xử lý được ghi nhận.
- **Not Verified:** kiểm soát phụ thuộc môi trường thực tế và chưa được kiểm chứng.

| Threat ID | Giới hạn kiểm soát còn tồn tại | Bối cảnh kiến trúc | Trạng thái xử lý |
|---|---|---|---|
| IAM-09 | Giới hạn theo tài khoản đếm mọi lần đăng nhập, nên bên thứ ba có thể làm một tài khoản bị từ chối đăng nhập trong cửa sổ 1 phút | Đếm theo cặp tài khoản và IP sẽ làm yếu khả năng chống dò mật khẩu phân tán (IAM-01) | Accepted |
| IAM-01, IAM-13 | Khi bảng đếm trong bộ nhớ hoặc Redis đầy, cửa sổ theo tài khoản cũng có thể bị loại, làm giới hạn đăng nhập theo tài khoản bị vượt qua dưới tải lớn từ nhiều IP. Khóa TOTP lưu trong D1 nên không bị ảnh hưởng | Lựa chọn loại cửa sổ cũ thay vì từ chối mọi khóa mới để tránh từ chối dịch vụ cho người dùng hợp lệ | Accepted |
| IAM-08 | Kiểm tra 24 giờ không nguyên tử: các yêu cầu đăng ký đồng thời với cùng email đều được xếp thư. Chế độ gửi trực tiếp (khi tắt hàng đợi email) không áp dụng giới hạn | Cơ chế nằm trong `OutboxNotifications`; index V13 không có ràng buộc duy nhất. Compose và Render dùng hàng đợi email | Pending Decision |
| IAM-15 | Bên khác vẫn đăng ký trước được bằng email của người khác và giữ chỗ email đó tới khi chủ email đặt lại mật khẩu hoặc tài khoản bị xóa sau 7 ngày. Sau khi đặt lại mật khẩu, họ tên và số điện thoại vẫn là giá trị do người đăng ký trước nhập cho tới khi chủ email sửa hồ sơ | Xác minh email yêu cầu mật khẩu đã đăng ký nên mã một mình không kích hoạt được tài khoản; đặt lại mật khẩu không ghi đè hồ sơ | Accepted (quyết định ngày 16/12/2026: kẻ đăng ký trước không đăng nhập được, chủ email tự khắc phục bằng đặt lại mật khẩu và sửa hồ sơ) |
| IAM-12 | Phiên USER kéo dài 7 ngày. Thao tác quản trị không yêu cầu xác thực lại, trong khi ASR-06 yêu cầu xác thực lại cho thao tác nhạy cảm. Phiên ADMIN cấp trước khi áp dụng giới hạn 12 giờ giữ hạn tuyệt đối cũ (tối đa 7 ngày) vì xoay vòng refresh token giữ nguyên hạn, nhưng vẫn chịu giới hạn 30 phút không làm mới | Thời hạn phiên USER theo [ASR-06](02-architecture-drivers.md#asr-06--an-ninh-và-kiểm-soát-truy-cập) | Accepted (phiên USER); Pending Decision (xác thực lại) |
| IAM-18 | Mã thiết lập đi qua người vận hành, nên lộ mã trên kênh chuyển giao cùng với mật khẩu vẫn gắn được thiết bị. Tài khoản demo dùng mã cố định công khai | Việc chuyển mã nằm ngoài hệ thống; demo chỉ nạp ở profile `dev` (xem DS-04) | Accepted (quyết định ngày 16/12/2026: phải lộ cả mật khẩu hoặc hộp thư và mã thiết lập qua hai kênh khác nhau, trong hạn 24 giờ) |
| IAM-14 | Người biết mật khẩu ADMIN có thể làm khóa 2FA trong 1 giờ. Phản hồi `403 TOTP_REQUIRED` xác nhận mật khẩu đúng. Nhật ký không phân biệt mã dùng lại với mã sai | Phản hồi `TOTP_REQUIRED` là một phần của giao thức xác thực hai pha ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)) | Pending Decision |
| IAM-06 | Access token trong `sessionStorage` đọc được bằng JavaScript. Giảm thiểu bằng CSP chỉ cho script cùng nguồn, escape mọi chỗ dùng `innerHTML` và hạn token 15 phút | Lựa chọn lưu trữ token theo [ADR-011](adr/ADR-011-secure-browser-sessions.md) | Accepted |
| IAM-05, INT-01 | Phiên dùng role chủ sở hữu có thể tránh trigger `admin.role_changed` bằng cách đặt `busbooking.change_ref`. `INSERT` trực tiếp một ADMIN không được ghi. Không có phê duyệt hai người khi cấp quyền | Quản trị quyền ngoài ứng dụng theo [ADR-007](adr/ADR-007-manage-admin-privileges-externally.md) | Accepted (không phê duyệt hai người); Pending Decision (né trigger bằng `change_ref`, `INSERT` trực tiếp) |
| INT-02, DS-02 | Trên Render, backend giữ credential chủ sở hữu, nên chiếm quyền backend có thể sửa trigger và nhật ký. Ở mọi môi trường, role ứng dụng vẫn ghi được mật khẩu và khóa TOTP của tài khoản ADMIN sẵn có: V11 chặn nâng quyền, không chặn chiếm tài khoản ADMIN từ backend đã bị xâm nhập. Nhật ký không có chuỗi hash chống sửa. Sự kiện ghi bằng giao dịch riêng (`recordOutcome`) mà ghi lỗi thì mất, chỉ còn một dòng log. D7 là file thường, có thể chứa sự kiện của giao dịch đã rollback và có thể bị đẩy mất bản lưu cũ bằng lượng lớn request `401`, `403` | Gói Render đang dùng không có bước tiền triển khai ([7.4](07-deployment-and-operations.md#74-cloud-deployment)). D7 xoay theo ngày, bản lưu tối đa 1 GB và 90 ngày, file trong ngày không giới hạn | Accepted (Render, không có chuỗi hash); Pending Decision (D7 bị đẩy mất bản lưu) |
| EXT-03 | Truy cập vé của tài khoản khác trả `404` và không được ghi riêng. Nhập sai mật khẩu hiện tại khi đổi mật khẩu và `429` theo tài khoản của đổi mật khẩu, 2FA không được ghi ở D5 lẫn D7. Đăng ký, xác minh email, sửa hồ sơ và việc ADMIN đọc dữ liệu hành khách (ASVS 8.3.5) không có sự kiện. `client_ip` được lưu trong D5 nhưng API tra cứu nhật ký chỉ xuất `reason` và `changeRef`. Thời gian lưu D7 trên Render chưa xác định | Lần bị từ chối thường xuyên chỉ ghi vào D7 | Pending Decision; Not Verified (thời gian lưu D7 trên Render) |
| SVC-01 | STARTTLS bảo vệ đường truyền tới nhà cung cấp SMTP. Mã xác minh và mã đặt lại vẫn ở dạng rõ tại nhà cung cấp và hộp thư người nhận. Việc kiểm tra danh tính chứng chỉ máy chủ SMTP phụ thuộc cấu hình mặc định của thư viện mail và chưa được kiểm chứng | Email là kênh khôi phục tài khoản theo BR-03 và FR-06 | Not Verified |
| REQ-01, DS-07, SVC-02 | Cách xác định IP client sau proxy Render, `sslmode` của kết nối cơ sở dữ liệu và cấu hình SPF, DKIM, DMARC của tên miền gửi thư | Phụ thuộc cấu hình nền tảng | Not Verified |
| REQ-06 | Ứng dụng không giới hạn kích thước thân request JSON. Trên Render, luồng A9 nhận request trực tiếp mà không qua giới hạn 1 MB của P2 | Giới hạn chỉ nằm ở P2; giới hạn của nền tảng Render chưa xác định | Accepted (môi trường demo); Not Verified (giới hạn của nền tảng Render) |
| REQ-07 | API đọc công khai không có giới hạn tần suất. Tìm kiếm có bộ lọc khác nhau không dùng chung kết quả | Phân trang tối đa 100 dòng và cache danh mục giảm chi phí mỗi request | Accepted |
| REQ-08 | Giới hạn 2 yêu cầu đồng thời tính theo tài khoản và theo instance: với N bản sao, một tài khoản có tối đa 2N yêu cầu. Khoảng 84 tài khoản đã xác minh phối hợp (8 suất xử lý và 160 chỗ chờ mỗi instance) vẫn làm đầy hàng chờ đặt vé | Giới hạn trong bộ nhớ theo instance, cùng cách với `BookingAdmission`; API đặt vé không có giới hạn tần suất theo người dùng | Accepted (giới hạn theo instance); Pending Decision (nhiều tài khoản phối hợp) |
| BIZ-04 | Vé được xác nhận mà không cần thanh toán, nên có thể chiếm ghế trong giới hạn 10 ghế mỗi tài khoản mỗi chuyến | Thu tiền trực tuyến nằm ngoài phạm vi Phase 2 | Deferred |
| INT-03 | Pipeline chỉ chặn lỗ hổng CRITICAL đã có bản vá. Image trong Compose và các action ngoài Trivy chỉ ghim theo tag. Không có SBOM. Bước Trivy trong CI chưa có lần chạy được ghi nhận | Kiểm soát nằm trong `ci.yml` và `dependabot.yml` | Not Verified |
| DS-03 | Tham chiếu email 48 bit trong nhật ký có thể bị đối chiếu với danh sách email đã biết. `supersede_key` của thư báo đăng ký trong D4 là SHA-256 không salt của email | Chỉ ADMIN đã bật 2FA đọc được nhật ký; job thư bị xóa sau một ngày | Accepted |
| DS-04 | Compose và `.env.docker.example` mặc định profile `dev`. `MigrationPreflight` bỏ qua kiểm tra tách role ở `dev` và `test` | Profile `dev` phục vụ chạy cục bộ ([7.3](07-deployment-and-operations.md#73-local-deployment)) | Pending Decision |
| DS-05 | Không có cơ chế xoay khóa tự động. Đổi `OTP_OUTBOX_SECRET` làm mất hiệu lực mọi TOTP đã thiết lập. Khi tắt hàng đợi email, khóa mã hóa TOTP được suy ra từ `JWT_SECRET` | Một khóa phục vụ hai mục đích với AAD khác nhau ([7.2](07-deployment-and-operations.md#quản-lý-khóa-bí-mật)). Kế hoạch khắc phục chấp nhận kèm quy trình xoay khóa thủ công, quy trình này chưa được viết ở chương 07 | Accepted |
| DS-06 | Dữ liệu hành khách không có thời hạn lưu. Không có chức năng xóa hay xuất dữ liệu cá nhân. Thư hủy chuyến gửi lỗi giữ nội dung đã mã hóa cho tới khi được đối soát | Thời hạn lưu booking trong ASR-10 là đề xuất chưa xác nhận | Deferred |

**Ngoại lệ so với nguyên tắc bảo mật**

| Ngoại lệ | Nguyên tắc liên quan | Phạm vi |
|---|---|---|
| Backend giữ credential chủ sở hữu cơ sở dữ liệu | Least Privilege | Render |
| Actuator (Z6) và Redis (D6) không xác thực, chỉ cách ly mạng | Defense in Depth | Compose |
| Compose mặc định profile `dev`: có tài khoản demo với mật khẩu đã biết, Swagger bật, cookie phiên không có `Secure` | Secure by Default | Compose |
| Mailpit hiển thị mọi email, kể cả mã xác minh | Data Minimization | Compose (mọi profile khi không đặt `SMTP_*`), bind loopback |
| postgres-exporter đăng nhập PostgreSQL bằng role ứng dụng (B20) | Least Privilege | Profile `metrics` và `dashboard` |
| Role chủ sở hữu cơ sở dữ liệu là superuser của PostgreSQL | Least Privilege | Compose |
| Grafana cho phép xem ẩn danh | Least Privilege | Profile `dashboard`, bind loopback |
