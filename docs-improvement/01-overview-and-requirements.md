# 1. Tổng quan và yêu cầu hệ thống


## 1.1. Mục tiêu hệ thống

**BusBooking** cung cấp giao diện web và REST API để tra cứu chuyến xe, đặt vé và quản trị vận hành. Hệ thống hướng tới các mục tiêu:

- Cho phép `GUEST` đăng ký, xác minh email bằng OTP, đăng nhập và đặt lại mật khẩu. `USER` và `ADMIN` có thể đổi mật khẩu và đăng xuất.
- Cung cấp dữ liệu địa điểm, tìm kiếm chuyến xe theo điểm đi, điểm đến và ngày khởi hành; xem thông tin chuyến, giá vé và số ghế còn trống.
- Cho phép `USER` giữ chỗ, xác nhận booking trước khi hết hạn giữ chỗ, xem lịch sử/chi tiết đặt vé và hủy vé theo quy tắc nghiệp vụ.
- Cho phép `ADMIN` quản lý nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe, tra cứu booking và ghi nhận hoàn tiền cho booking của chuyến bị hủy.
- Kiểm soát quyền truy cập theo vai trò, kiểm tra quyền sở hữu booking và duy trì tính nhất quán số ghế khi giữ chỗ/xác nhận/hủy vé.
- Cung cấp [hợp đồng HTTP/JSON và đặc tả OpenAPI](04-api-design.md#45-openapi-swagger) để kiểm thử và tích hợp.

## 1.2. Phạm vi hệ thống

### 1.2.1. Trong phạm vi

- **Tài khoản và bảo mật:** đăng ký, xác minh/gửi lại OTP email, đăng nhập, đăng xuất (thu hồi mọi JWT đã cấp), quên/đặt lại mật khẩu bằng mã email, đổi mật khẩu, lấy thông tin tài khoản, cập nhật hồ sơ, phiên đăng nhập có refresh token, xác thực hai lớp (TOTP) bắt buộc khi `ADMIN` sử dụng quyền quản trị, phân quyền `USER` / `ADMIN`.
- **Tra cứu công khai:** lấy danh sách địa điểm, tìm kiếm chuyến xe và xem chi tiết chuyến xe.
- **Đặt vé:** tạo booking ở trạng thái giữ chỗ (`HELD`), xác nhận booking, xem booking của mình, xem chi tiết booking, hủy booking và hoàn ghế khi hủy hợp lệ; giữ chỗ quá hạn tự hết hạn và trả ghế.
- **Quản trị danh mục:** xem danh sách, tạo và cập nhật nhà xe, địa điểm, phương tiện, tuyến đường; kiểm soát trạng thái và ràng buộc liên quan.
- **Quản trị vận hành:** xem danh sách, tạo, cập nhật, hủy chuyến xe (đổi trạng thái, không xóa bản ghi), tra cứu booking toàn hệ thống và đánh dấu booking `REFUND_PENDING` là `REFUNDED` sau khi hoàn tiền ngoài hệ thống.
- **Nhật ký kiểm toán:** ghi lại các thao tác nhạy cảm về tài khoản và quản trị vào [`audit.audit_log`](phase-2/adr/ADR-006-audit-schema.md). `ADMIN` đã xác thực 2FA có thể tra cứu nhật ký qua `GET /api/admin/audit-logs`. Ứng dụng chỉ được đọc và thêm sự kiện; các sự kiện quá 90 ngày được dọn theo lô.
- **Tài liệu và kiểm thử:** Swagger/OpenAPI, [kiểm thử chức năng và kiến trúc](phase-2/verification-report.md) cùng [bộ công cụ kiểm tải độc lập](../load-tests/README.md).

### 1.2.2. Ngoài phạm vi

- Thanh toán trực tuyến, hoàn tiền tự động và đối soát thanh toán (hệ thống chỉ ghi nhận trạng thái hoàn tiền do `ADMIN` thực hiện ngoài hệ thống).
- Chọn số ghế/vị trí ghế cụ thể trên sơ đồ xe; hệ thống hiện quản lý **số lượng ghế**.
- Hệ thống nhân viên (`STAFF`) hoặc tài khoản riêng cho nhân viên nhà xe.
- Ứng dụng mobile riêng; giao diện web hiện tại phục vụ `GUEST`, `USER` và `ADMIN`.
- Đánh giá nhà xe, khuyến mãi, trò chuyện và thông báo thời gian thực.
- Xóa vật lý dữ liệu nền tảng như nhà xe, phương tiện, địa điểm, tuyến đường đã có quan hệ nghiệp vụ.
- API liệt kê toàn bộ tài khoản, đổi trạng thái `ACTIVE/INACTIVE` hoặc thay đổi vai trò tài khoản.
- Tự động tăng giảm số instance và triển khai message broker riêng. Hệ thống hiện có thể [chạy nhiều backend sau Nginx](06-running-guide.md) và dùng [hàng đợi email trong PostgreSQL](phase-2/adr/ADR-005-notification-jobs.md).

## 1.3. Tác nhân (Actors)

Sơ đồ ca sử dụng nằm trong [`phase-2/diagrams/use-case/`](phase-2/diagrams/use-case/) ([`README.md`](phase-2/diagrams/use-case/README.md), [`use-case.mmd`](phase-2/diagrams/use-case/use-case.mmd), [`use-case.puml`](phase-2/diagrams/use-case/use-case.puml)).

| Actor | Phạm vi sử dụng |
|---|---|
| **GUEST** | Xem địa điểm, tìm và xem chuyến xe, đăng ký, đăng nhập, xác minh hoặc gửi lại OTP, yêu cầu mã và đặt lại mật khẩu. |
| **USER** | Các chức năng công khai; xem/cập nhật hồ sơ, đổi mật khẩu, đăng xuất, tạo và xác nhận booking, xem lịch sử/chi tiết và hủy booking của chính mình. |
| **ADMIN** | Thiết lập 2FA và đăng nhập lại để quản lý nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe, tra cứu và xử lý booking, ghi nhận hoàn tiền và tra cứu nhật ký kiểm toán. |

`GUEST` là trạng thái truy cập trước khi đăng nhập. Cơ sở dữ liệu chỉ lưu hai vai trò `USER` và `ADMIN`. Đăng ký công khai tạo tài khoản `USER`. Người vận hành cấp quyền `ADMIN` qua [quy trình quản trị tài khoản](06-running-guide.md#69-quản-trị-tài-khoản-admin).

## 1.4. Yêu cầu chức năng

Các mã **FR** mô tả khả năng nghiệp vụ, **không tương ứng một-một với số endpoint API**.

### 1.4.1. Tài khoản, xác thực và phân quyền

**FR-01 - Đăng ký tài khoản.** `GUEST` cung cấp họ tên, email, số điện thoại và mật khẩu. Hệ thống kiểm tra dữ liệu hợp lệ và email không trùng; tài khoản mới có role `USER` và chưa xác minh email. Mật khẩu mới (đăng ký, đổi, đặt lại) phải dài 8–128 ký tự, có ít nhất một chữ hoa A–Z và một ký tự đặc biệt.

**FR-02 - Xác minh email bằng OTP.** Sau đăng ký, hệ thống gửi mã OTP qua email. `GUEST` xác minh bằng email và mã OTP hợp lệ trước khi được đăng nhập. OTP không được trả về trong phản hồi API.

**FR-03 - Gửi lại OTP.** `GUEST` có thể yêu cầu gửi mã mới nếu tài khoản chưa xác minh email. Yêu cầu vào hàng đợi và chịu giới hạn tần suất. Mã mới có hiệu lực ngay và làm mã cũ hết hiệu lực; email được gửi bất đồng bộ qua hàng đợi.

**FR-04 - Đăng nhập và cấp JWT.** `GUEST` đăng nhập bằng email và mật khẩu. Chỉ tài khoản `ACTIVE`, đã xác minh email mới được cấp JWT (access token ngắn hạn) và refresh token (cookie HttpOnly, xoay vòng mỗi lần làm mới) để duy trì phiên. `ADMIN` đã bật 2FA phải nhập thêm mã TOTP. Số lần đăng nhập bị giới hạn theo địa chỉ IP và theo từng tài khoản; vượt giới hạn trả `429`.

**FR-05 - Đăng xuất.** `USER` và `ADMIN` có thể đăng xuất; hệ thống tăng phiên bản token của tài khoản và thu hồi mọi refresh token, nên **mọi** JWT và phiên đã cấp trước đó cho tài khoản đều bị từ chối.

**FR-06 - Quên và đặt lại mật khẩu.** `GUEST` yêu cầu mã đặt lại mật khẩu bằng email; phản hồi giống nhau dù email có tồn tại/đủ điều kiện hay không. `GUEST` đặt mật khẩu mới bằng email, mã 6 chữ số và mật khẩu mới; khi thành công, mọi JWT cũ bị thu hồi.

**FR-07 - Xem/cập nhật hồ sơ.** `USER` và `ADMIN` có thể xem thông tin tài khoản và cập nhật họ tên, số điện thoại của mình. Không được tự sửa role, trạng thái hoặc cờ xác minh email qua API hồ sơ.

**FR-08 - Đổi mật khẩu.** `USER` và `ADMIN` đổi mật khẩu bằng mật khẩu hiện tại và mật khẩu mới (phải khác mật khẩu cũ). Thao tác chịu cùng hạn mức theo tài khoản như đăng nhập; khi thành công, mọi JWT đã cấp, kể cả token đang dùng, bị thu hồi.

**FR-09 - Kiểm soát truy cập.** Các endpoint yêu cầu đăng nhập phải kiểm tra JWT (gồm phiên bản token) và vai trò tương ứng. Các tài nguyên gắn với tài khoản, đặc biệt booking, phải được kiểm tra quyền sở hữu ở tầng nghiệp vụ.

**FR-10 - Xác thực hai lớp cho ADMIN.** `ADMIN` phải bật TOTP (RFC 6238) và đăng nhập lại trước khi sử dụng quyền quản trị. Trang `/admin.html` hiển thị trạng thái 2FA. Thiết lập cần mật khẩu hiện tại. Khi thay thiết bị, `ADMIN` phải cung cấp thêm mã TOTP đang có hiệu lực. Mỗi mã chỉ dùng được một lần. Khi mất thiết bị, người vận hành xác minh chủ tài khoản và thực hiện khôi phục.

### 1.4.2. Địa điểm và tra cứu chuyến xe

**FR-11 - Tra cứu địa điểm công khai.** `GUEST` có thể lấy danh sách địa điểm và sử dụng điều kiện tìm kiếm được hỗ trợ để xác định điểm đi/điểm đến.

**FR-12 - Tìm kiếm chuyến xe.** `GUEST` có thể lọc chuyến theo điểm đi, điểm đến và ngày khởi hành. Kết quả là danh sách phân trang gồm các chuyến `SCHEDULED`, còn ghế và chưa khởi hành, kèm tổng số kết quả và số trang.

**FR-13 - Xem chi tiết chuyến.** Hệ thống cung cấp thông tin chuyến, tuyến đường, nhà xe/phương tiện (theo dữ liệu phản hồi API), giờ khởi hành/đến, giá vé, số ghế còn trống và trạng thái.

### 1.4.3. Đặt vé và lịch sử booking

**FR-14 - Tạo booking (giữ chỗ).** `USER` đã xác thực có thể đặt số lượng vé hợp lệ cho một chuyến, cung cấp thông tin hành khách. Booking mới ở trạng thái `HELD`: ghế bị trừ ngay và được giữ đến `holdExpiresAt` (mặc định 10 phút). Hệ thống lưu giá tại thời điểm đặt, tổng tiền và mã booking. Header `Idempotency-Key` (tùy chọn) cho phép gửi lại yêu cầu an toàn.

**FR-15 - Kiểm tra khả năng đặt vé.** Hệ thống phải kiểm tra chuyến có đủ điều kiện phục vụ và đủ số ghế; từ chối khi số lượng yêu cầu vượt số ghế có thể bán. Thao tác đồng thời không được làm phát sinh tình trạng bán vượt sức chứa. Số yêu cầu đặt vé xử lý đồng thời trên mỗi instance (theo chuyến và tổng) bị giới hạn; vượt giới hạn trả `503` kèm `Retry-After`.

**FR-16 - Xác nhận booking.** `USER` sở hữu booking hoặc `ADMIN` đã xác thực 2FA xác nhận booking `HELD` trước `holdExpiresAt` để chuyển sang `CONFIRMED`; chuyến phải còn `SCHEDULED` và chưa khởi hành. Xác nhận lại booking đã `CONFIRMED` trả nguyên booking; giữ chỗ đã hết hạn trả `409 HOLD_EXPIRED`. Job nền định kỳ chuyển giữ chỗ quá hạn sang `EXPIRED` và trả ghế cho chuyến.

**FR-17 - Xem booking.** `USER` xem danh sách booking của mình và thông tin chi tiết booking được phép truy cập. `ADMIN` được xem booking theo phạm vi quản trị.

**FR-18 - Hủy booking.** Booking `HELD` hoặc `CONFIRMED` có thể hủy. `USER` sở hữu booking được hủy khi còn hơn 30 phút trước giờ đi. `ADMIN` có thể hủy sau mốc này nhưng vẫn phải trước giờ đi và khi chuyến còn `SCHEDULED`. Hệ thống cập nhật trạng thái `CANCELLED` và hoàn ghế trong cùng transaction, với điều kiện số ghế hoàn nằm trong sức chứa.

### 1.4.4. Quản trị danh mục và vận hành

**FR-19 - Quản lý nhà xe.** `ADMIN` xem danh sách, tạo, cập nhật nhà xe; có thể chuyển trạng thái khi đáp ứng điều kiện liên quan. Không hỗ trợ xóa vật lý.

**FR-20 - Quản lý địa điểm.** `ADMIN` xem danh sách, tạo và cập nhật địa điểm. Không có API xóa vật lý hoặc chuyển trạng thái địa điểm.

**FR-21 - Quản lý phương tiện.** `ADMIN` xem danh sách, tạo và cập nhật phương tiện, gồm nhà xe, biển số, loại xe, sức chứa và trạng thái; các thay đổi phải tôn trọng chuyến xe đang sử dụng phương tiện.

**FR-22 - Quản lý tuyến đường.** `ADMIN` xem danh sách, tạo, cập nhật tuyến đường với điểm đi, điểm đến và thời gian dự kiến; không cho phép thay đổi trái quy tắc khi tuyến đã được chuyến xe tham chiếu.

**FR-23 - Quản lý chuyến xe.** `ADMIN` xem danh sách, tạo và cập nhật chuyến xe; chỉ chuyến `SCHEDULED` chưa khởi hành mới được sửa hoặc hủy. Hủy chuyến thực hiện bằng chuyển trạng thái sang `CANCELLED`, **không xóa vật lý**: booking `HELD` của chuyến chuyển sang `CANCELLED`, booking `CONFIRMED` chuyển sang `REFUND_PENDING` và hệ thống gửi email cho `USER` đã đặt vé. Job nền chuyển chuyến `SCHEDULED` sang `IN_PROGRESS` khi đến giờ đi và sang `COMPLETED` khi đến giờ đến.

**FR-24 - Tra cứu booking quản trị và ghi nhận hoàn tiền.** `ADMIN` được xem danh sách booking toàn hệ thống và các bộ lọc được hỗ trợ (tài khoản, chuyến, trạng thái). Thao tác xem/xác nhận/hủy booking cụ thể dùng các API Booking hiện có theo quyền truy cập. Endpoint duy nhất trong `/api/admin/**` thay đổi trạng thái booking là đánh dấu booking `REFUND_PENDING` thành `REFUNDED` sau khi đã hoàn tiền ngoài hệ thống.

## 1.5. Quy tắc nghiệp vụ (Business Rules)

| Mã | Quy tắc |
|---|---|
| **BR-01** | Email đăng ký phải hợp lệ, được chuẩn hóa và duy nhất. Mật khẩu không được lưu ở dạng văn bản thuần. |
| **BR-02** | Chỉ tài khoản `ACTIVE` và đã xác minh email mới được đăng nhập thành công. |
| **BR-03** | OTP xác minh email và mã đặt lại mật khẩu gồm 6 chữ số, có hiệu lực theo cấu hình hiện tại (10 phút), chỉ sử dụng một lần; tối đa 5 lần nhập sai cho một mã và gửi lại có thời gian chờ tối thiểu 60 giây. |
| **BR-04** | Các API được bảo vệ sử dụng JWT. Vai trò của tài khoản không thay đổi được qua API; `ADMIN` chỉ được cấp ngoài hệ thống. |
| **BR-05** | `USER` chỉ được xem, xác nhận và hủy booking thuộc về mình. Quyền của `ADMIN` được xác định theo API và kiểm tra nghiệp vụ. |
| **BR-06** | Nhà xe, phương tiện, tuyến đường và chuyến phải tham chiếu dữ liệu hợp lệ; việc đổi trạng thái hoặc định danh có thể bị từ chối khi dữ liệu đang được sử dụng. |
| **BR-07** | Tuyến đường không được có điểm đi trùng điểm đến; cặp `(điểm đi, điểm đến)` có hướng phải tuân thủ ràng buộc duy nhất của hệ thống. |
| **BR-08** | Sức chứa phương tiện phải lớn hơn 0; chuyến xe có tuyến đường, phương tiện, thời gian và giá vé hợp lệ. |
| **BR-09** | Đặt vé cần chuyến `SCHEDULED`, giờ đi trong tương lai, số lượng vé dương và đủ ghế. |
| **BR-10** | Tạo booking và cập nhật số ghế phải nhất quán trong cùng giao dịch, kể cả khi có yêu cầu đồng thời. |
| **BR-11** | Booking lưu `unitPrice` và `totalAmount` tại thời điểm đặt, không tự động đổi theo giá Trip sau đó. |
| **BR-12** | Chủ booking chỉ được hủy trước giờ đi hơn 30 phút. Quản trị được bỏ qua mốc 30 phút nhưng không hủy được sau giờ đi. Hủy lặp booking đã `CANCELLED` trả lại booking đó, không hoàn ghế lần nữa. Booking `EXPIRED`, `REFUND_PENDING`, `REFUNDED` không hủy được. |
| **BR-13** | Hủy chuyến là chuyển trạng thái sang `CANCELLED`. Chuyến phải còn `SCHEDULED` và chưa khởi hành. Mọi booking `HELD` của chuyến chuyển sang `CANCELLED`; mọi booking `CONFIRMED` chuyển sang `REFUND_PENDING`, `USER` nhận email thông báo. `ADMIN` hoàn tiền ngoài hệ thống rồi đánh dấu `REFUNDED`. |
| **BR-14** | Không xóa vật lý nhà xe, địa điểm, phương tiện và tuyến đường qua API quản trị. |
| **BR-15** | Chức năng đăng ký công khai không cho phép tự chỉ định role `ADMIN`. Các thao tác nhạy cảm (đăng nhập, đăng xuất, đổi/đặt lại mật khẩu, thay đổi 2FA, cấp hoặc thu quyền `ADMIN`, quản trị chuyến, hủy booking do `ADMIN` thực hiện, hoàn tiền, sửa tuyến, xe và nhà xe) được ghi vào nhật ký kiểm toán. |
| **BR-16** | Trong 24 giờ, cùng tài khoản và cùng `Idempotency-Key` trả lại booking gốc nếu nội dung trùng, hoặc trả lỗi nếu nội dung thay đổi. |
| **BR-17** | Hai chuyến chưa hủy trên cùng xe không được chồng giờ. Chuyến có booking `HELD` hoặc `CONFIRMED` giữ tuyến và giờ đã bán; chỉ được đổi xe khi sức chứa xe mới không nhỏ hơn số ghế đã bán. |
| **BR-18** | Booking `HELD` phải được xác nhận trước `holdExpiresAt`; quá hạn, booking chuyển sang `EXPIRED` và ghế được trả lại cho chuyến. |
| **BR-19** | Đăng xuất, đặt lại mật khẩu và đổi mật khẩu thu hồi mọi JWT đã cấp cho tài khoản (JWT mang phiên bản token cũ bị từ chối). |
| **BR-20** | Mọi thời gian dạng giờ địa phương (giờ đi/đến, thời điểm đặt, hạn giữ chỗ) được lưu và hiển thị theo giờ Việt Nam (`Asia/Ho_Chi_Minh`). |

Xem giới hạn trường và mã HTTP trong [đặc tả API](04-api-design.md).

## 1.6. Luồng nghiệp vụ chính (Business Flows)

### BF-01 - Đăng ký, xác minh email và đăng nhập


```mermaid
flowchart TD
    A[GUEST nhập thông tin đăng ký] --> B{Dữ liệu hợp lệ?}
    B -- Không --> X[Trả lỗi đăng ký]
    B -- Có --> N{Email đã đăng ký?}
    N -- Có --> P[Trả 202 và gửi thông báo cho chủ tài khoản]
    N -- Không --> C[Tạo tài khoản USER, lưu OTP đã băm và job email, trả 202]
    C --> D[Worker gửi OTP qua SMTP]
    D --> E[Nhập OTP hoặc yêu cầu gửi lại]
    E --> F{OTP hợp lệ và còn hạn?}
    F -- Không --> E
    F -- Có --> G[Đánh dấu email đã xác minh]
    G --> H[GUEST đăng nhập bằng email và mật khẩu]
    H --> I{Tài khoản ACTIVE, email đã xác minh?}
    I -- Không --> Y[Từ chối đăng nhập]
    I -- Có --> J[Cấp access JWT và refresh cookie cho USER]
```

Khi SMTP tạm lỗi, worker tiếp tục thử gửi job trong hàng đợi. `GUEST` vẫn có thể yêu cầu mã khác theo quy tắc giới hạn tần suất.

### BF-02 - Tìm kiếm chuyến xe


```mermaid
flowchart TD
    A([GUEST])
    B["Lấy/chọn điểm đi, điểm đến"]
    C["Chọn ngày khởi hành"]
    D["Gửi yêu cầu tìm kiếm"]
    E["Xem danh sách chuyến phù hợp"]
    F{"Muốn xem chi tiết chuyến?"}
    G["Xem chi tiết chuyến"]
    H([Kết thúc])

    A --> B
    B --> C
    C --> D
    D --> E
    E --> F
    F -->|Có| G
    F -->|Không| H
    G --> H
```

### BF-03 - Tạo và xác nhận booking

```mermaid
flowchart TD
    A[USER đăng nhập bằng JWT] --> B[Chọn Trip và nhập hành khách, số vé]
    B --> C[Kiểm tra Trip và điều kiện đặt vé]
    C --> D{Có đủ ghế và hợp lệ?}
    D -- Không --> E[Từ chối booking]
    D -- Có --> F[Trong giao dịch: giảm ghế và ghi Booking HELD]
    F --> G{Ghi dữ liệu thành công?}
    G -- Không --> H[Rollback và trả lỗi]
    G -- Có --> I[Trả BookingResponse kèm holdExpiresAt]
    I --> J{Xác nhận trước holdExpiresAt?}
    J -- Có --> K[Booking CONFIRMED]
    J -- Không --> L[Job chuyển EXPIRED và trả ghế]
```

Việc kiểm tra/cập nhật ghế phải xử lý được các yêu cầu đặt đồng thời; chỉ kiểm tra số ghế một lần trước khi lưu là chưa đủ để bảo đảm an toàn cạnh tranh.

### BF-04 - Hủy booking

```mermaid
flowchart TD
    A([USER sở hữu vé hoặc ADMIN đã xác thực 2FA])
    B["Chọn booking cần hủy"]
    C["Kiểm tra JWT và quyền truy cập"]
    D{"Có quyền hủy booking?"}
    E{"Booking HELD/CONFIRMED và đủ điều kiện hủy?"}
    F["Chuyển trạng thái sang CANCELLED"]
    G["Hoàn lại số ghế trong cùng giao dịch"]
    H["Trả kết quả hủy thành công"]
    I["Từ chối yêu cầu"]
    J["Trả kết quả hoặc lỗi phù hợp"]
    K([Kết thúc])

    A --> B --> C --> D
    D -->|Có| E
    D -->|Không| I
    E -->|Có| F --> G --> H --> K
    E -->|Không| J --> K
    I --> K
```


### BF-05 - Quản trị chuyến xe

```mermaid
flowchart TD
    A([ADMIN đã xác thực 2FA])
    B["Chọn chức năng quản lý Trip"]
    C{"Thao tác?"}

    D["Tạo chuyến xe mới"]
    E["Cập nhật chuyến xe"]
    F["Yêu cầu hủy chuyến xe"]

    G["Kiểm tra Route, Vehicle, trạng thái, thời gian, giá vé và lịch xe"]
    H{"Dữ liệu và điều kiện hợp lệ?"}
    I["Tạo hoặc cập nhật Trip"]

    J["Kiểm tra Trip còn SCHEDULED và chưa khởi hành"]
    L{"Được phép hủy?"}
    M["Chuyển Trip sang CANCELLED, booking HELD sang CANCELLED, booking CONFIRMED sang REFUND_PENDING"]

    N["Trả TripView"]
    O["Trả lỗi nghiệp vụ"]
    P([Kết thúc])

    A --> B --> C

    C -->|Tạo mới| D --> G
    C -->|Cập nhật| E --> G
    C -->|Hủy| F --> J

    G --> H
    H -->|Có| I --> N
    H -->|Không| O

    J --> L
    L -->|Có| M --> N
    L -->|Không| O

    N --> P
    O --> P
```

Sau khi hủy chuyến, worker gửi email thông báo cho từng booking `REFUND_PENDING`; `ADMIN` hoàn tiền ngoài hệ thống rồi đánh dấu booking `REFUNDED`.

## 1.7. Yêu cầu chất lượng và giới hạn

- **Bảo mật:** xác thực JWT và refresh token, thu hồi token theo phiên bản token của tài khoản, phân quyền theo vai trò và kiểm tra ownership; OTP và mã đặt lại mật khẩu không được lưu/trả về dưới dạng văn bản thuần; bảy endpoint xác thực có [giới hạn riêng theo IP và endpoint](04-api-design.md#431-authentication). Đăng nhập, đổi mật khẩu và thiết lập 2FA còn có giới hạn theo tài khoản.
- **Toàn vẹn dữ liệu:** sử dụng khóa ngoại, ràng buộc database và giao dịch nghiệp vụ để tránh booking vượt ghế, hoàn ghế sai hoặc xếp một xe vào hai chuyến chồng giờ.
- **Dễ bảo trì:** source được tổ chức thành các module nghiệp vụ có ranh giới được kiểm tra tự động; bên trong mỗi module tách web, use case, domain và adapter, phù hợp việc sửa đổi/kiểm thử từng phần (xem [`03-system-architecture.md`](03-system-architecture.md)).
- **Có thể triển khai:** ứng dụng Spring Boot dùng PostgreSQL, Flyway và được đóng gói để chạy trên môi trường hỗ trợ Docker; cách chạy xem [`06-running-guide.md`](06-running-guide.md).
- **Đo lường hiệu năng:** kết quả tải Pha 1 trên Kaggle CPU được lưu trong [`../load-tests/phase1-baseline/README.md`](../load-tests/phase1-baseline/README.md); đây là **baseline tham khảo**, không phải cam kết SLA hay công suất tối đa của hệ thống. Bộ nghiệm thu Pha 2 nằm tại [`../load-tests/README.md`](../load-tests/README.md).
