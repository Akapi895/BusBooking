# Security Data Flow Diagram

Sơ đồ luồng dữ liệu (DFD) mức 1 của BusBooking theo ký hiệu Gane–Sarson, dùng làm đầu vào cho phân tích STRIDE ở [chương 09](../../09-security-architecture.md). Sơ đồ mô tả hệ thống tại `c1331a7`. Mã phần tử kế thừa từ bản phân tích As-Is tại `3829ea5`; các thay đổi được liệt kê ở [cuối trang](#thay-đổi-so-với-as-is-3829ea5).

```mermaid
flowchart TB
    subgraph Z0["Z0 · Bên ngoài, không tin cậy"]
        E1["E1 · GUEST / USER<br/>Trình duyệt / API client"]
        E2["E2 · ADMIN"]
        E4["E4 · Nhà cung cấp SMTP"]
    end

    subgraph Z1["Z1 · Trình duyệt"]
        P1("P1 · Hiển thị giao diện<br/>và lưu phiên")
        D0[("D0 · Bộ nhớ trình duyệt")]
    end

    subgraph Z2["Z2 · Máy chủ ứng dụng"]
        P2("P2 · Phân phát giao diện<br/>và chuyển tiếp yêu cầu")
        P3("P3 · Xác thực và phân quyền<br/>yêu cầu")
        D6[("D6 · Bộ đếm giới hạn tần suất")]
        P8("P8 · Ghi nhật ký kiểm toán")
        P9("P9 · Gửi thông báo email")
        D7[("D7 · security-audit.log")]

        subgraph Z3["Z3 · Đã xác thực và phân quyền"]
            P4("P4 · Quản lý tài khoản<br/>và phiên")
            P5("P5 · Quản lý chuyến và vé")
            P6("P6 · Quản lý danh mục")
            P7("P7 · Tra cứu nhật ký<br/>kiểm toán")
        end
    end

    subgraph Z4["Z4 · Dữ liệu nghiệp vụ, role ứng dụng"]
        D1[("D1 · Tài khoản và phiên")]
        D2[("D2 · Danh mục")]
        D3[("D3 · Chuyến và vé")]
        D4[("D4 · Hàng đợi email")]

        subgraph Z5["Z5 · Nhật ký kiểm toán, schema audit"]
            D5[("D5 · audit.audit_log")]
        end
    end

    subgraph Z6["Z6 · Mạng giám sát nội bộ"]
        P10("P10 · Cung cấp số liệu<br/>vận hành")
        E5["E5 · Giám sát<br/>Prometheus / Grafana"]
    end

    subgraph Z7["Z7 · Quản trị cơ sở dữ liệu"]
        E3["E3 · Người vận hành CSDL"]
        P11("P11 · Cấp, thu hồi quyền quản trị<br/>và khôi phục 2FA")
    end

    %% Góc nhìn A: xử lý yêu cầu của người dùng. (TBn): ranh giới tin cậy mà luồng cắt qua
    E1 <-->|"A1 · A2 đăng nhập, tìm, đặt vé / kết quả (TB1)"| P1
    E2 <-->|"A3 · A4 lệnh quản trị, TOTP / dữ liệu quản trị (TB1)"| P1
    P1 <-->|"A5 · A6 access token, cookie"| D0
    P1 <-->|"A7 · A8 yêu cầu kèm token / giao diện, phản hồi (TB2)"| P2
    E1 -->|"A9 yêu cầu API gửi thẳng (TB2)"| P3
    P2 <-->|"A10 · A11 yêu cầu kèm IP client / phản hồi"| P3
    P3 <-->|"A12 · A13 lượt yêu cầu / số lượt còn lại"| D6
    D1 -->|"A14 trạng thái tài khoản, token_version (TB4)"| P3
    P3 <-->|"A15 · A16 yêu cầu tài khoản / token, hồ sơ (TB3)"| P4
    P3 <-->|"A17 · A18 tìm chuyến, đặt vé / chuyến, vé (TB3)"| P5
    P3 <-->|"A19 · A20 yêu cầu danh mục / bản ghi (TB3)"| P6
    P3 <-->|"A21 · A22 bộ lọc / sự kiện đã lọc (TB3)"| P7
    P5 <-->|"A23 · A24 mã chủ vé / email chủ vé"| P4
    P6 <-->|"A25 · A26 tuyến, xe / khóa, kiểm tra sử dụng"| P5
    P4 <-->|"A27 · A28 tài khoản, hash, OTP băm, TOTP mã hóa (TB4)"| D1
    P5 <-->|"A29 · A30 ghế giữ, vé / tồn ghế (TB4)"| D3
    P6 <-->|"A31 · A32 danh mục (TB4)"| D2
    D5 -->|"A33 sự kiện kiểm toán (TB5)"| P7

    %% Góc nhìn B: luồng nội bộ và vận hành
    P4 -->|"B1 OTP, thư báo, cảnh báo bảo mật (TB3)"| P9
    P5 -->|"B2 thông báo hủy chuyến (TB3)"| P9
    P4 -->|"B3 sự kiện xác thực (TB3)"| P8
    P5 -->|"B4 sự kiện vé, chuyến, hoàn tiền (TB3)"| P8
    P6 -->|"B5 sự kiện danh mục (TB3)"| P8
    P9 -->|"B6 email kèm OTP dạng rõ (TB2)"| E4
    P8 -->|"B7 bản sao sự kiện"| D7
    P9 <-->|"B8 · B9 thư đã mã hóa / thư đến hạn (TB4)"| D4
    P8 -->|"B10 sự kiện kiểm toán (TB5)"| D5
    P9 -->|"B11 độ dài hàng đợi (TB6)"| P10
    P5 -->|"B12 độ trễ thu hồi ghế (TB6)"| P10
    P10 -->|"B13 số liệu vận hành"| E5
    D1 <-->|"B14 · B15 tài khoản / vai trò mới, phiên bị thu hồi (TB7)"| P11
    P11 -->|"B16 sự kiện cấp quyền (TB7)"| D5
    E3 -->|"B17 lệnh cấp quyền, change_ref"| P11
    P11 -->|"B21 mã thiết lập 2FA (hiển thị một lần)"| E3
    E3 -.->|"B22 mã thiết lập 2FA, ngoài hệ thống"| E2
    P3 -->|"B18 401, 403, 429 kèm IP"| D7
    P4 -->|"B19 sai mã xác minh email kèm IP (TB3)"| D7
    Z4 -->|"B20 thống kê PostgreSQL (TB6)"| E5

    classDef external fill:#f3e8ff,stroke:#7c3aed,color:#111827
    classDef process fill:#e8f1ff,stroke:#2563eb,color:#111827
    classDef data fill:#fff7ed,stroke:#ea580c,color:#111827
    class E1,E2,E3,E4,E5 external
    class P1,P2,P3,P4,P5,P6,P7,P8,P9,P10,P11 process
    class D0,D1,D2,D3,D4,D5,D6,D7 data
```

## Source

- [`security-dfd.mmd`](security-dfd.mmd) (Mermaid)
- [`security-dfd.puml`](security-dfd.puml) (PlantUML)

## Quy ước

- Thực thể ngoài (E) là hình chữ nhật, tiến trình (P) bo góc, kho dữ liệu (D) hình trụ.
- Khung bao là **vùng tin cậy** (Z): tập phần tử có cùng mức tin cậy hoặc quyền hạn. Vùng được chia theo mức tin cậy, không theo máy hay container. Một vùng chỉ có một mức đặc quyền.
- **Ranh giới tin cậy** (TB) là ranh giới giữa hai vùng, không phải một vùng hay một thành phần. Trên sơ đồ, ranh giới là cạnh khung nơi luồng đi từ vùng này sang vùng khác; mỗi luồng cắt qua ranh giới ghi mã ranh giới trong ngoặc, ví dụ `(TB2)`.
- Vùng lồng nhau (Z3 trong Z2, Z5 trong Z4) chạy trên cùng hạ tầng với vùng bao ngoài nhưng có mức tin cậy riêng. Một luồng chỉ đi qua một ranh giới: ranh giới giữa vùng chứa nguồn và vùng chứa đích. Luồng trong cùng một vùng không đi qua ranh giới nào.
- Luồng mã **A** thuộc góc nhìn xử lý yêu cầu của người dùng, mã **B** thuộc góc nhìn nội bộ và vận hành. Hai luồng ngược chiều giữa cùng hai phần tử được vẽ chung một cạnh, ví dụ `A1 · A2`.
- Mỗi tiến trình chỉ đọc, ghi kho của chính nó, đúng quy tắc sở hữu bảng mà `ArchitectureRulesTest` kiểm tra. Dữ liệu của module khác đi qua luồng giữa hai tiến trình. Ba ngoại lệ: P3 đọc D1 ở mỗi yêu cầu có JWT (A14), P11 ghi D1 và D5 bằng role chủ sở hữu (B15, B16), và D7 là tệp log dùng chung cho P3, P4, P8.
- Tác vụ định kỳ (thu hồi giữ chỗ, vòng đời chuyến, dọn token, dọn job email, xóa audit quá hạn) thuộc tiến trình sở hữu dữ liệu. Chúng chạy trên mọi bản sao và không mang danh tính người dùng.
- Không vẽ thư đi từ E4 tới hộp thư của E1, vì đó là luồng giữa hai thực thể ngoài. Không vẽ yêu cầu tải CSS và font từ Google Fonts của trang khách; CSP không cho script ngoài. Không vẽ chi tiết không làm đổi mức tin cậy: phiên bản phần mềm, số bản sao, cổng, bộ nhớ đệm.

## Tiến trình

| Mã | Tiến trình | Phần mã tương ứng | Vùng tin cậy |
|---|---|---|---|
| P1 | Hiển thị giao diện và lưu phiên | `frontend/` (`app.js`, `admin/`, `shared/api.js`), chạy trên trình duyệt | Z1 |
| P2 | Phân phát giao diện và chuyển tiếp yêu cầu | Nginx ([`nginx-app.conf`](../../../deploy/nginx/nginx-app.conf)) hoặc Render Static Site | Z2 |
| P3 | Xác thực và phân quyền yêu cầu | `identity.internal.security`: chuỗi lọc, `JwtService`, `CurrentUserLoader`, giới hạn tần suất, CSRF | Z2 |
| P4 | Quản lý tài khoản và phiên | `identity`: `AuthService`, `EmailVerificationService`, `PasswordResetService`, `TotpService`, `UserService`; dọn refresh token và tài khoản chưa xác minh | Z3 |
| P5 | Quản lý chuyến và vé | `reservation`, `discovery`, `workflows`, `reporting`; thu hồi giữ chỗ, vòng đời chuyến, dọn khóa chống trùng | Z3 |
| P6 | Quản lý danh mục | `catalogue` | Z3 |
| P7 | Tra cứu nhật ký kiểm toán | `audit`: `AdminAuditController`, `AuditLogQuery` | Z3 |
| P8 | Ghi nhật ký kiểm toán | `audit`: `JdbcAuditRecorder`; xóa sự kiện quá 90 ngày | Z2 |
| P9 | Gửi thông báo email | `notification`: `OutboxNotifications`, `NotificationDeliveryWorker`, các sender SMTP; dọn job | Z2 |
| P10 | Cung cấp số liệu vận hành | Spring Boot Actuator trên cổng quản trị riêng | Z6 |
| P11 | Cấp, thu hồi quyền quản trị và khôi phục 2FA | [`deploy/admin-account.sql`](../../../deploy/admin-account.sql) chạy bằng psql (`grant`, `revoke`, `recover`) | Z7 |

## Luồng dữ liệu

Cột kiểm soát ghi đúng những gì code đang làm, kể cả chỗ còn hở.

| Mã | Từ → Đến | Dữ liệu | Kiểm soát hiện có | Ranh giới đi qua |
|---|---|---|---|---|
| A1 | E1 → P1 | Thông tin đăng nhập, yêu cầu tìm và đặt vé, tên và SĐT hành khách | HTTPS khi bật overlay TLS hoặc trên Render; Compose mặc định HTTP, cổng `5173` chỉ bind loopback | TB1 |
| A2 | P1 → E1 | Kết quả tìm chuyến, thông tin vé | Như A1 | TB1 |
| A3 | E2 → P1 | Thông tin đăng nhập, mã TOTP, lệnh quản trị | Như A1 | TB1 |
| A4 | P1 → E2 | Dữ liệu quản trị, khóa TOTP mới khi thiết lập | Khóa TOTP chỉ trả một lần; phản hồi `Cache-Control: no-store` | TB1 |
| A5 | P1 → D0 | Access token, cookie phiên | Access token trong `sessionStorage` nên JavaScript đọc được; refresh và CSRF trong cookie `HttpOnly`, `SameSite=Strict`, tiền tố `__Host-` khi `Secure` | — |
| A6 | D0 → P1 | Token đã lưu | Như A5 | — |
| A7 | P1 → P2 | Yêu cầu kèm token, cookie | Qua Nginx: thân yêu cầu tối đa 1 MiB; giới hạn của Render Static Site chưa kiểm chứng | TB2 |
| A8 | P2 → P1 | Mã giao diện, phản hồi | CSP chỉ cho script cùng nguồn, `X-Frame-Options: DENY`, `nosniff`; HSTS chỉ có ở overlay TLS của Compose ([`nginx-tls.conf`](../../../deploy/nginx/nginx-tls.conf)), trên Render chưa kiểm chứng | TB2 |
| A9 | E1 → P3 | Yêu cầu API gửi thẳng | API trực tiếp bỏ qua CSP, HSTS và giới hạn 1 MiB của Nginx tại P2. Chưa xác minh ngưỡng tại Render. P3 tự gửi `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`. Trong Compose cổng API chỉ mở trên loopback | TB2 |
| A10 | P2 → P3 | Yêu cầu kèm IP client | Qua Nginx: P2 ghi đè `X-Forwarded-For` và P3 chỉ tin IP của P2. Trên Render: P3 tin theo mặc định Tomcat, cách Render Static Site chuyển tiếp header chưa kiểm chứng | — |
| A11 | P3 → P2 | Phản hồi, cookie phiên | Lỗi được chuẩn hóa thành `ApiError`, không lộ chi tiết nội bộ | — |
| A12 | P3 → D6 | Lượt yêu cầu | Đếm theo IP cho 7 endpoint xác thực, theo tài khoản cho đăng nhập, đổi mật khẩu, 2FA | — |
| A13 | D6 → P3 | Số lượt còn lại | Bản trong bộ nhớ tối đa 100.000 khóa, khi đầy thì bỏ cửa sổ cũ nhất; Redis không xác thực, `volatile-ttl`, lỗi thì trả `503` | — |
| A14 | D1 → P3 | Trạng thái tài khoản, vai trò, cờ 2FA, phiên bản token | Đọc ở mỗi yêu cầu có JWT; so claim `ver` với `token_version` để thu hồi phiên ngay | TB4 |
| A15 | P3 → P4 | Yêu cầu tài khoản kèm danh tính | JWT HS256 cố định thuật toán, lệch giờ 0; CSRF cho refresh và đăng xuất bằng cookie; DTO từ chối trường lạ; mật khẩu mới 12–128 ký tự, chặn 10.000 mật khẩu phổ biến; mã email 8 số | TB3 |
| A16 | P4 → P3 | Token, hồ sơ | Access token 15 phút; refresh token ngẫu nhiên, xoay vòng, dùng lại thì thu hồi mọi phiên; USER 7 ngày, ADMIN tối đa 12 giờ và hết sau 30 phút không làm mới | TB3 |
| A17 | P3 → P5 | Yêu cầu tìm chuyến, đặt vé, quản trị chuyến | Tìm chuyến công khai, `departureDate` trong [hôm qua, một năm sau]; đặt vé cần USER; giữ chỗ, xác nhận, hủy tổng cộng tối đa 2 yêu cầu đồng thời mỗi tài khoản trên mỗi bản sao; quản trị cần ADMIN đã bật 2FA; vé của người khác trả `404` | TB3 |
| A18 | P5 → P3 | Chuyến, vé, số liệu tổng hợp | — | TB3 |
| A19 | P3 → P6 | Yêu cầu danh mục | Đọc địa điểm công khai; ghi cần ADMIN đã bật 2FA; DTO từ chối trường lạ | TB3 |
| A20 | P6 → P3 | Địa điểm, bản ghi danh mục | — | TB3 |
| A21 | P3 → P7 | Bộ lọc nhật ký | ADMIN đã bật 2FA | TB3 |
| A22 | P7 → P3 | Sự kiện đã lọc | Chỉ xuất `reason` và `changeRef` từ metadata | TB3 |
| A23 | P5 → P4 | Mã chủ vé | Trong giao dịch hủy chuyến | — |
| A24 | P4 → P5 | Email chủ vé | — | — |
| A25 | P6 → P5 | Tuyến, xe, địa điểm; câu hỏi sử dụng | — | — |
| A26 | P5 → P6 | Yêu cầu khóa tuyến, xe; kết quả kiểm tra sử dụng | Sửa chuyến: khóa chuyến, rồi tuyến, rồi xe. Tạo chuyến: khóa tuyến, rồi xe, rồi mới chèn chuyến | — |
| A27 | P4 → D1 | Tài khoản, mật khẩu băm, token băm, OTP băm, khóa TOTP mã hóa, bộ đếm sai TOTP | BCrypt sau SHA-256; HMAC-SHA256 cho OTP; SHA-256 cho refresh token; AES-256-GCM cho khóa TOTP; sai TOTP 5 lần thì khóa 1 giờ | TB4 |
| A28 | D1 → P4 | Thông tin xác thực | Khóa dòng tài khoản khi đăng nhập và đổi mật khẩu | TB4 |
| A29 | P5 → D3 | Ghế giữ, vé, trạng thái chuyến | `UPDATE` có điều kiện; khóa chuyến trước vé; `lock_timeout` 3 giây | TB4 |
| A30 | D3 → P5 | Tồn ghế, vé, chuyến | — | TB4 |
| A31 | P6 → D2 | Danh mục đã sửa | Ràng buộc `UNIQUE`, `CHECK` | TB4 |
| A32 | D2 → P6 | Danh mục | Bản sao trong bộ nhớ, đồng bộ theo phiên bản danh mục | TB4 |
| A33 | D5 → P7 | Sự kiện kiểm toán | Role ứng dụng chỉ `SELECT`, `INSERT` | TB5 |
| B1 | P4 → P9 | OTP, mã đặt lại, thư báo đăng ký, cảnh báo bảo mật | Ghi trong giao dịch của P4; email và mã được mã hóa trước khi lưu; mỗi địa chỉ nhận tối đa một thư báo đăng ký mỗi ngày | TB3 |
| B2 | P5 → P9 | Yêu cầu thông báo hủy chuyến | Ghi trong giao dịch hủy chuyến | TB3 |
| B3 | P4 → P8 | Sự kiện xác thực | Thành công và từ chối có đổi trạng thái (khóa TOTP, dùng lại refresh token, sai mã đặt lại) ghi cùng giao dịch; từ chối đăng nhập và làm mới ghi bằng giao dịch riêng; đăng ký, xác minh email và sửa hồ sơ không có sự kiện; email chỉ lưu dạng tham chiếu băm | TB3 |
| B4 | P5 → P8 | Sự kiện xác nhận, hủy vé, quản trị chuyến, hoàn tiền | Cùng giao dịch nghiệp vụ | TB3 |
| B5 | P6 → P8 | Sự kiện tạo và sửa danh mục | Cùng giao dịch nghiệp vụ | TB3 |
| B6 | P9 → E4 | Email kèm OTP dạng rõ | Ngoài `dev`, backend không khởi động nếu SMTP từ xa không bắt buộc STARTTLS; không gửi OTP sắp hết hạn | TB2 |
| B7 | P8 → D7 | Bản sao sự kiện | Ghi trước commit nên có thể chứa giao dịch đã rollback; không chống sửa; xoay theo ngày, bản lưu tối đa 1 GB và 90 ngày, file trong ngày không giới hạn; mọi dòng cũng ra stdout của container | — |
| B8 | P9 → D4 | Thư đã mã hóa | AES-256-GCM; xóa nội dung khi job kết thúc, riêng thư hủy chuyến gửi lỗi giữ bản mã chờ đối soát; `supersede_key` của thư báo đăng ký là SHA-256 của email | TB4 |
| B9 | D4 → P9 | Thư đến hạn | `SKIP LOCKED` và lease, chạy được trên nhiều bản sao | TB4 |
| B10 | P8 → D5 | Sự kiện kiểm toán kèm `client_ip` | Trigger chặn `UPDATE`, `TRUNCATE` và xóa sự kiện chưa đủ 90 ngày | TB5 |
| B11 | P9 → P10 | Độ dài hàng đợi | P9 tự lấy mẫu D4 mỗi 15 giây; P10 không mở kết nối tới cơ sở dữ liệu khi được đọc | TB6 |
| B12 | P5 → P10 | Độ trễ thu hồi ghế | P5 tự lấy mẫu D3 mỗi 15 giây | TB6 |
| B13 | P10 → E5 | Số liệu vận hành | Cổng quản trị riêng, không xác thực; host chỉ publish loopback; kiểm thử chặn mở thêm endpoint nhạy cảm; Grafana cho xem ẩn danh | — |
| B14 | D1 → P11 | Tài khoản hiện tại | — | TB7 |
| B15 | P11 → D1 | Vai trò mới, phiên bị thu hồi, hash mã thiết lập 2FA | Chạy bằng role chủ sở hữu, không qua P3; thu hồi phiên, xóa TOTP và lưu SHA-256 của mã thiết lập cùng giao dịch | TB7 |
| B16 | P11 → D5 | Sự kiện cấp quyền | Cùng giao dịch; `actor` để trống, đối chiếu bằng `change_ref`; đổi `role_id` không qua script thì trigger ghi `admin.role_changed` khi `busbooking.change_ref` trống, phiên chủ sở hữu tự đặt biến này thì không có sự kiện | TB7 |
| B17 | E3 → P11 | Hành động (`grant`, `revoke`, `recover`), email tài khoản, mã yêu cầu `change_ref` | psql trực tiếp vào cơ sở dữ liệu | — |
| B18 | P3 → D7 | Yêu cầu bị từ chối kèm IP, phương thức, đường dẫn: `401` do thiếu hoặc sai JWT, `403` do phân quyền hoặc CSRF, `429` theo IP | Lọc ký tự điều khiển, cắt 200 ký tự; không giới hạn tần suất cho `401`, `403`. Từ chối đăng nhập ghi vào D5 (B3); `429` theo tài khoản của đổi mật khẩu và 2FA không được ghi | — |
| B19 | P4 → D7 | Lần nhập sai mã xác minh email kèm IP | Như B18 | TB3 |
| B20 | Z4 → E5 | Thống kê PostgreSQL: số khóa đang chờ và các số liệu mặc định của exporter | Chỉ khi bật profile `metrics` hoặc `dashboard`; postgres-exporter đăng nhập bằng role ứng dụng nên đọc được D1–D4 | TB6 |
| B21 | P11 → E3 | Mã thiết lập 2FA 24 ký tự khi `grant` hoặc `recover` | In một lần sau khi commit; cơ sở dữ liệu chỉ lưu hash; hạn 24 giờ, hết hiệu lực khi bật 2FA | TB7 |
| B22 | E3 → E2 | Mã thiết lập 2FA | Ngoài hệ thống, qua kênh khác email đăng nhập; ADMIN nhập mã ở A3 khi thiết lập 2FA lần đầu | — |

## Vùng tin cậy

| Mã | Vùng | Phần tử | Mức tin cậy |
|---|---|---|---|
| Z0 | Bên ngoài, không tin cậy | E1, E2, E4 | Người dùng, client tự viết và nhà cung cấp SMTP. Hệ thống không kiểm soát vùng này. |
| Z1 | Trình duyệt | P1, D0 | Mã giao diện do hệ thống phát hành nhưng chạy trên thiết bị người dùng. Máy chủ coi mọi dữ liệu từ vùng này là chưa tin cậy. |
| Z2 | Máy chủ ứng dụng | P2, P3, P8, P9, D6, D7 | Tiến trình do hệ thống kiểm soát nhưng còn nhận dữ liệu chưa xác thực. |
| Z3 | Đã xác thực và phân quyền | P4, P5, P6, P7 | Mọi yêu cầu mang danh tính đã kiểm chứng: ẩn danh được phép, USER, hoặc ADMIN đã bật 2FA. ADMIN chưa bật 2FA chỉ tới P4 (hồ sơ, đổi mật khẩu, thiết lập 2FA). |
| Z4 | Dữ liệu nghiệp vụ, role ứng dụng | D1, D2, D3, D4 | Bảng trong schema `public`, truy cập bằng role ứng dụng có quyền tối thiểu. |
| Z5 | Nhật ký kiểm toán, schema `audit` | D5 | Role ứng dụng chỉ được thêm và đọc; chủ sở hữu vẫn sửa được bảng và trigger. |
| Z6 | Mạng giám sát nội bộ | P10, E5 | Không xác thực; chỉ được bảo vệ bằng cách ly mạng. |
| Z7 | Quản trị cơ sở dữ liệu | E3, P11 | Quyền chủ sở hữu cơ sở dữ liệu, cao hơn ứng dụng. Trong Compose role này là superuser của PostgreSQL. |

D6 khi dùng Redis không có xác thực và nằm trong mạng nội bộ, nên được xếp vào Z2 cùng các bản sao backend.

## Ranh giới tin cậy

| Mã | Giữa hai vùng | Mức tin cậy hoặc quyền thay đổi thế nào | Luồng đi qua |
|---|---|---|---|
| TB1 | Z0 ↔ Z1 | Dữ liệu người dùng nhập vào giao diện là chưa tin cậy. Trình duyệt tách mã của BusBooking khỏi nguồn khác bằng CSP và thuộc tính cookie. | A1–A4 |
| TB2 | Z0, Z1 ↔ Z2 | Yêu cầu từ trình duyệt hoặc client bất kỳ vào máy chủ. P3 là nơi duy nhất xác lập danh tính. Theo chiều ra, P9 gửi thư tới nhà cung cấp SMTP. | A7–A9, B6 |
| TB3 | Z2 ↔ Z3 | Yêu cầu chỉ vào Z3 sau khi P3 kiểm tra JWT, trạng thái tài khoản và ma trận route → vai trò. Theo chiều ngược, Z3 chuyển sự kiện và yêu cầu gửi thư cho P8, P9. | A15–A22, B1–B5, B19 |
| TB4 | Z2, Z3 ↔ Z4 | Ứng dụng dùng role bị giới hạn, không có quyền `UPDATE (role_id)`; trigger chặn tạo hoặc nâng ADMIN. Bước migration (service `migrate` trong Compose, backend trên Render) dừng nếu role ứng dụng còn quyền sửa audit hoặc `UPDATE (role_id)`; backend đã tắt Flyway không tự kiểm lại. | A14, A27–A32, B8, B9 |
| TB5 | Z2, Z3 ↔ Z5 | Role ứng dụng chỉ `SELECT`, `INSERT`; trigger chặn `UPDATE`, `TRUNCATE` và xóa sự kiện chưa đủ 90 ngày. | A33, B10 |
| TB6 | Z2, Z3, Z4 ↔ Z6 | Số liệu đi từ vùng có xác thực sang vùng ai trong mạng nội bộ cũng đọc được. Riêng `/readyz` (chỉ trả trạng thái) mở trên cổng API. Khi bật profile `metrics`, postgres-exporter đăng nhập bằng role ứng dụng (B20). | B11, B12, B20 |
| TB7 | Z7 ↔ Z4, Z5 | Quyền chủ sở hữu bỏ qua mọi kiểm soát của P3, P4 và của role ứng dụng. Ngoài P11, service `migrate` của Compose cũng dùng quyền này rồi thoát; trên Render, backend vẫn chạy Flyway bằng role này. | B14–B16 |

## Kho dữ liệu

| Mã | Kho | Dữ liệu | Mức nhạy | Bảo vệ hiện có |
|---|---|---|---|---|
| D0 | Bộ nhớ trình duyệt | Access token, refresh cookie, CSRF cookie | Cao | Refresh cookie `HttpOnly`, `SameSite=Strict`; access token chỉ được che bởi CSP |
| D1 | Tài khoản và phiên | Email, SĐT, hash mật khẩu, phiên bản token, khóa TOTP mã hóa, hash refresh token, HMAC OTP | Rất cao | BCrypt, HMAC, AES-GCM; khóa dòng khi đổi trạng thái bảo mật; trigger bảo vệ `role_id` |
| D2 | Danh mục | Địa điểm, tuyến, xe, nhà xe (gồm email, SĐT nhà xe) | Thấp, cần toàn vẹn | Ràng buộc `UNIQUE`, `CHECK`; chỉ ADMIN đã bật 2FA được ghi |
| D3 | Chuyến và vé | Tồn ghế, giá, tên và SĐT hành khách, khóa chống trùng | Cao, toàn vẹn tối quan trọng | `CHECK` tồn ghế, ràng buộc chống trùng lịch xe, khóa dòng |
| D4 | Hàng đợi email | Người nhận và nội dung thư, kể cả OTP | Cao | AES-256-GCM; xóa nội dung khi xong, xóa job sau một ngày; thư hủy chuyến gửi lỗi được giữ lại chờ đối soát; `supersede_key` của thư báo đăng ký là SHA-256 của email |
| D5 | Nhật ký kiểm toán | Ai làm gì, lúc nào, kết quả, IP; email dưới dạng tham chiếu băm 48 bit | Trung bình, toàn vẹn quan trọng | Chỉ thêm qua trigger và quyền; lưu tối thiểu 90 ngày |
| D6 | Bộ đếm giới hạn tần suất | Số lượt theo IP và tài khoản | Thấp, ảnh hưởng tính sẵn sàng | Trong bộ nhớ JVM, hoặc Redis không xác thực trong mạng nội bộ |
| D7 | Tệp nhật ký bảo mật | Bản sao sự kiện audit, lần bị từ chối kèm IP, mã yêu cầu | Trung bình | Xoay file hằng ngày, bản lưu tối đa 1 GB và 90 ngày, file trong ngày không giới hạn; không kiểm soát toàn vẹn; nội dung cũng ra stdout của container |
| — | Biến môi trường (không vẽ) | `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET`, mật khẩu CSDL và SMTP | Rất cao | `OTP_OUTBOX_SECRET` dùng chung cho hàng đợi email và khóa TOTP |

## Thay đổi so với As-Is `3829ea5`

- **A1:** cổng `5173` mặc định chỉ bind loopback (`FRONTEND_BIND`).
- **A13, D6:** bảng đếm trong bộ nhớ tăng từ 10.000 lên 100.000 khóa; khi đầy thì bỏ cửa sổ cũ nhất thay vì từ chối mọi khóa mới. Redis đổi từ `noeviction` sang `volatile-ttl`.
- **A15:** mật khẩu mới 12–128 ký tự, không ép thành phần; mã email từ 6 lên 8 số; gửi lại mã luôn trả `202`. P4 có thêm tác vụ xóa tài khoản chưa xác minh quá 7 ngày.
- **A16, A27:** phiên ADMIN có hạn tuyệt đối 12 giờ và hết sau 30 phút không làm mới; sai TOTP 5 lần thì khóa 1 giờ.
- **A17:** giới hạn 2 yêu cầu đặt vé đồng thời mỗi tài khoản; giới hạn khoảng `departureDate`; vé của người khác trả `404` thay vì `403`; `BookingRequest` từ chối trường lạ.
- **B1:** thêm thư `SECURITY_ALERT` (V4); mỗi địa chỉ nhận tối đa một thư báo đăng ký mỗi ngày (V4). Đặt lại mật khẩu được cho cả tài khoản chưa xác minh và đánh dấu email đã xác minh.
- **B4, B5:** thêm sự kiện audit cho xác nhận, hủy vé của USER, tạo danh mục và sửa địa điểm.
- **B6:** thêm kiểm tra STARTTLS khi khởi động (`SmtpTransportGuard`).
- **B10, D5:** sự kiện có `client_ip`.
- **B16, Z4:** V1 không cấp `UPDATE (role_id)` của role ứng dụng, chặn tạo hoặc nâng ADMIN. V5 ghi `admin.role_changed` khi đổi vai trò ngoài script.
- **B18, B19 (mới):** lần bị từ chối được ghi vào D7 kèm IP qua `SecurityLog`.
- **Z7:** migration tách thành service `migrate` một lần; backend trong Compose không còn giữ credential chủ sở hữu.

**Chỉnh sơ đồ, không phải thay đổi hệ thống:**

- B11 và B12 xuất phát từ P9 và P5 thay vì D4 và D3, vì Actuator không tự đọc cơ sở dữ liệu. B20 là luồng đã có từ trước nhưng chưa được vẽ.
- Bản As-Is dùng khung TB1–TB7 như bảy vùng. Nay khung là vùng tin cậy Z0–Z7, còn TB1–TB7 là ranh giới giữa hai vùng. E1, E2, E4 nằm trong Z0; E5 nằm trong Z6 cùng P10; E3 nằm trong Z7 cùng P11, nên B13 và B17 không còn đi qua ranh giới.
