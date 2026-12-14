# 1. Tổng quan và yêu cầu hệ thống

[Mô tả bài toán](#11-mô-tả-bài-toán-description) · [Người sử dụng](#12-người-sử-dụng-user) · [Yêu cầu](#13-yêu-cầu-requirements) · [Bối cảnh và giới hạn](#14-bối-cảnh-và-giới-hạn-additional-context)

## 1.1. Mô tả bài toán (Description)

BusBooking giúp hành khách tìm chuyến xe, giữ chỗ cho một hoặc nhiều người và xác nhận vé trực tuyến. Đơn vị vận hành lập lịch cho từng xe, quản lý số ghế mở bán và xử lý các vé bị ảnh hưởng khi lịch chạy thay đổi.

**Điều gì xảy ra khi hai người cùng muốn đặt những ghế cuối?** Một chuyến còn 3 ghế. Lan và Minh cùng nhìn thấy con số này và mỗi người đều muốn giữ 2 ghế. Nếu Lan giữ thành công trước, Minh chỉ còn 1 ghế để chọn. Hệ thống phải báo không đủ chỗ cho cả nhóm của Minh. Minh có thể đổi chuyến hoặc chủ động đặt lại 1 ghế.

Ví dụ này cho thấy ba thời điểm có ý nghĩa khác nhau với người đặt vé.

| Thời điểm | Người đặt có thể tin vào điều gì? |
|---|---|
| Xem chuyến | Số ghế hiển thị giúp so sánh các chuyến. Người khác vẫn có thể đặt trước. |
| Giữ chỗ (`HELD`) | Hệ thống đã dành đủ số ghế trên vé, chốt giá và cho biết hạn xác nhận. |
| Xác nhận (`CONFIRMED`) | Người đặt cam kết mua vé. Việc thu tiền diễn ra bên ngoài BusBooking. |

Nếu Lan không xác nhận trong thời hạn giữ chỗ (mặc định 10 phút), hệ thống trả lại 2 ghế. Nếu Lan đã xác nhận và đơn vị vận hành hủy chuyến, vé của Lan chuyển sang chờ hoàn tiền. Hai tình huống này dẫn đến các nghĩa vụ khác nhau với hành khách, được mô tả ở [BF-03](#bf-03---tạo-và-xác-nhận-booking) và [BF-05](#bf-05---quản-trị-chuyến-xe).

## 1.2. Người sử dụng (User)

Người đặt có thể giữ chỗ và xác nhận vé cho người khác. **Quyền quản lý vé thuộc tài khoản đã đặt**, kể cả khi tên và số điện thoại hành khách trên vé là của người khác.

| Người sử dụng | Nhu cầu và quyền hạn |
|---|---|
| **GUEST** | Tìm chuyến, xem giá và số ghế trước khi đăng nhập. Có thể đăng ký, xác minh email, xin mã mới, đăng nhập hoặc đặt lại mật khẩu. |
| **USER** | Tra cứu chuyến, giữ chỗ, xác nhận, xem lịch sử và hủy vé của mình. Có thể quản lý hồ sơ và phiên đăng nhập. |
| **ADMIN** | Tra cứu công khai, quản lý hồ sơ, phiên và xác thực hai lớp (2FA). Sau khi xác thực hai lớp, được quản lý danh mục, chuyến và vé, ghi nhận hoàn tiền, xem tổng quan và tra cứu nhật ký. |

`GUEST` là trạng thái chưa đăng nhập. Hệ thống lưu hai vai trò `USER` và `ADMIN`. Đăng ký công khai luôn tạo `USER`. Chỉ `USER` được tạo booking và xem lịch sử đặt vé cá nhân. Người vận hành cấp quyền `ADMIN` theo [quy trình riêng](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration).

**Các bên liên quan.** Nhà xe cần lịch chạy khả thi và xe đủ chỗ cho những vé đã nhận. Đơn vị vận hành quản lý dữ liệu thay cho nhà xe và chịu trách nhiệm đối chiếu khi có khiếu nại. Nhóm kỹ thuật chịu trách nhiệm kiểm thử, phát hành và khôi phục dịch vụ khi xảy ra sự cố.

Xem [sơ đồ ca sử dụng](diagrams/use-case/README.md) và [ma trận phân quyền API](05-api-design.md#ma-trận-quyền-tổng-quát).

## 1.3. Yêu cầu (Requirements)

[Yêu cầu nghiệp vụ](#131-yêu-cầu-nghiệp-vụ-business-requirements) · [Yêu cầu chức năng](#132-yêu-cầu-chức-năng-functional-requirements) · [Yêu cầu phi chức năng](#133-yêu-cầu-phi-chức-năng-non-functional-requirements) · [Quy tắc nghiệp vụ](#134-quy-tắc-nghiệp-vụ-business-rules) · [Luồng nghiệp vụ](#135-luồng-nghiệp-vụ-business-workflows)

### 1.3.1. Yêu cầu nghiệp vụ (Business Requirements)

Mỗi mã `BReq` mô tả một kết quả mà hành khách hoặc đơn vị vận hành cần đạt được. Hai cột cuối dẫn đến [chức năng](#132-yêu-cầu-chức-năng-functional-requirements) (`FR`) và [quy tắc nghiệp vụ](#134-quy-tắc-nghiệp-vụ-business-rules) (`BR`) tương ứng.

| Mã | Nhu cầu | Kết quả cần đạt | Chức năng | Quy tắc chính |
|---|---|---|---|---|
| **BReq-01** | Tìm chuyến phù hợp | Trước khi đăng nhập, hành khách so sánh được hành trình, giờ đi, giá và số ghế còn lại. | FR-11–13 | BR-07–09, BR-20 |
| **BReq-02** | Tự quản lý vé | Người đặt biết hạn giữ chỗ, xác nhận được vé, xem lại hoặc hủy vé theo chính sách. | FR-14–18 | BR-05, BR-11–12, BR-18 |
| **BReq-03** | Giữ đủ ghế cho cả nhóm | Hệ thống giữ đủ số ghế được yêu cầu hoặc từ chối toàn bộ. Nếu mất kết nối, người đặt có thể kiểm tra và thử lại cùng yêu cầu theo BR-16 mà không tạo vé trùng. | FR-14–16, FR-18 | BR-09–10, BR-16, BR-18 |
| **BReq-04** | Duy trì bán vé lúc cao điểm | Người đặt phân biệt được chuyến hết chỗ với hệ thống tạm bận và biết khi nào có thể thử lại. Người đi chuyến khác vẫn tra cứu và đặt vé được. | FR-12, FR-14–15 | BR-09–10, BR-16 |
| **BReq-05** | Điều phối xe và lịch chạy | Đơn vị vận hành tránh xếp trùng lịch xe và bảo đảm xe thay thế đủ chỗ cho các vé đang giữ hoặc đã xác nhận. | FR-19–23 | BR-06–08, BR-14, BR-17 |
| **BReq-06** | Xử lý hủy vé và hủy chuyến | Mỗi ghế chỉ được trả một lần. Đơn vị vận hành biết vé nào cần hoàn tiền và vé nào đã hoàn xong. | FR-18, FR-23–24 | BR-12–13, BR-15 |
| **BReq-07** | Bảo vệ tài khoản và vé | Chủ tài khoản có thể khôi phục quyền truy cập. Chỉ người đủ quyền mới được xem hoặc thay đổi thông tin được bảo vệ. | FR-01–10, FR-17–18 | BR-01–05, BR-19 |
| **BReq-08** | Theo dõi và giải trình | Đơn vị vận hành xem được số liệu tổng hợp và tra cứu ai đã thực hiện thao tác nhạy cảm, vào lúc nào và với kết quả gì. | FR-24–26 | BR-05, BR-15 |
| **BReq-09** | Thông báo cho đúng người | Chủ tài khoản nhận mã xác minh hoặc khôi phục qua email. Khi hủy chuyến, người có vé chờ hoàn tiền được thông báo. | FR-01–03, FR-06, FR-23 | BR-03, BR-13 |

### 1.3.2. Yêu cầu chức năng (Functional Requirements)

[Bảng truy vết](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) nối 26 FR và 20 BR với 27 Logical Components. Xem [cách phân chia 8 module](03-system-architecture.md#331-phân-chia-module-module-decomposition). Các mã FR mô tả kết quả người dùng hoặc người vận hành có thể kiểm tra. Một chức năng có thể cần nhiều API. Xem [danh sách API](05-api-design.md#52-danh-sách-các-api-đã-triển-khai) để đối chiếu phương thức, đường dẫn và quyền truy cập.

#### Tài khoản, xác thực và phân quyền

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR-01** | Đăng ký tài khoản | `GUEST` cung cấp họ tên, email, số điện thoại và mật khẩu. Với email mới và dữ liệu hợp lệ, hệ thống tạo `USER` chưa xác minh và gửi mã xác minh. Với email đã đăng ký, hệ thống không tạo thêm tài khoản. Cả hai trường hợp đều trả thông báo chung. |
| **FR-02** | Xác minh email bằng OTP | `GUEST` cung cấp email và mã nhận qua thư. Hệ thống chỉ đánh dấu đã xác minh khi mã đúng, còn hiệu lực và chưa dùng. Phản hồi API không chứa OTP. |
| **FR-03** | Gửi lại OTP | `GUEST` có thể xin mã mới cho tài khoản chưa xác minh sau thời gian chờ. Khi cấp mã mới, hệ thống vô hiệu hóa mã cũ ngay và xếp thư vào hàng đợi. |
| **FR-04** | Đăng nhập và duy trì phiên | Người đăng nhập phải đáp ứng BR-02. `ADMIN` đã bật 2FA phải nhập thêm mã TOTP. Hệ thống giới hạn số lần thử theo IP và tài khoản. Khi vượt giới hạn, người đăng nhập phải chờ trước khi thử lại. Sau khi đăng nhập thành công, người dùng có thể tiếp tục làm việc bằng cách gia hạn phiên còn hiệu lực. |
| **FR-05** | Đăng xuất | `USER` và `ADMIN` có thể đăng xuất. Thao tác này kết thúc mọi phiên của tài khoản, kể cả phiên trên thiết bị khác. |
| **FR-06** | Quên và đặt lại mật khẩu | `GUEST` yêu cầu mã qua email. Hệ thống trả cùng một thông báo dù tài khoản có đủ điều kiện nhận mã hay không. Mã hợp lệ cho phép đặt mật khẩu mới và kết thúc các phiên cũ. |
| **FR-07** | Xem/cập nhật hồ sơ | `USER` và `ADMIN` xem hồ sơ, thay đổi họ tên và số điện thoại của mình. Chức năng này không cho phép thay đổi vai trò, trạng thái hoặc tình trạng xác minh email. |
| **FR-08** | Đổi mật khẩu | `USER` và `ADMIN` cung cấp mật khẩu hiện tại và mật khẩu mới khác mật khẩu cũ. Hệ thống giới hạn số lần thử theo tài khoản như khi đăng nhập. Đổi thành công sẽ thu hồi cả phiên đang dùng. |
| **FR-09** | Kiểm soát truy cập | Hệ thống kiểm tra phiên và vai trò khi truy cập tài nguyên được bảo vệ. Với dữ liệu cá nhân, hệ thống còn kiểm tra quyền trên từng bản ghi theo BR-05. |
| **FR-10** | Xác thực hai lớp cho ADMIN | Trước khi sử dụng quyền quản trị, `ADMIN` phải thiết lập TOTP bằng mật khẩu hiện tại, xác nhận mã trên thiết bị và đăng nhập lại. Mỗi mã chỉ dùng một lần. Khi đổi thiết bị, `ADMIN` phải cung cấp thêm mã còn hiệu lực từ thiết bị hiện tại. Nếu mất thiết bị, người vận hành xác minh chủ tài khoản trước khi khôi phục. |

Hệ thống giới hạn tần suất của bảy thao tác xác thực theo IP và loại thao tác. Hệ thống cũng giới hạn theo tài khoản khi đăng nhập, đổi mật khẩu, thiết lập và xác nhận 2FA. Xem [hợp đồng xác thực](05-api-design.md#531-authentication) và [cơ chế bảo vệ phiên trình duyệt](adr/ADR-011-secure-browser-sessions.md) để kiểm tra giới hạn tần suất, cookie và CSRF.

#### Địa điểm và tra cứu chuyến xe

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR-11** | Tra cứu địa điểm công khai | `GUEST`, `USER` và `ADMIN` có thể tìm địa điểm theo từ khóa để chọn điểm đi và điểm đến. |
| **FR-12** | Tìm kiếm chuyến xe | Người tra cứu có thể lọc theo điểm đi, điểm đến và ngày khởi hành. Kết quả chỉ gồm chuyến `SCHEDULED` chưa khởi hành và còn ghế, sắp theo giờ đi rồi mã định danh chuyến. Danh sách có phân trang, tổng số kết quả và số trang. |
| **FR-13** | Xem chi tiết chuyến | Người tra cứu xem tuyến, nhà xe, loại xe, giờ đi và đến, giá vé, số ghế còn trống và trạng thái. Thông tin hiển thị chưa bảo đảm còn chỗ khi đặt. Hệ thống kiểm tra lại theo FR-15. |

#### Đặt vé và lịch sử booking

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR-14** | Tạo booking (giữ chỗ) | `USER` chọn chuyến, nhập tên hành khách, số điện thoại và số ghế. Khi thành công, hệ thống trừ ghế, tạo booking `HELD` và trả mã vé, đơn giá, tổng tiền cùng hạn xác nhận (`holdExpiresAt`). `USER` có thể gửi khóa `Idempotency-Key` để thử lại an toàn theo BR-16. |
| **FR-15** | Kiểm tra khả năng đặt vé | Hệ thống kiểm tra chuyến, số ghế và hạn mức tài khoản trước khi chấp nhận toàn bộ yêu cầu. Khi nhiều người cùng đặt, số ghế đã cấp không được vượt sức chứa. Khi thiếu ghế, người đặt được báo để chọn lại số lượng hoặc đổi chuyến. Khi hệ thống tạm quá tải, người đặt nhận được hướng dẫn về thời gian chờ trước khi thử lại. |
| **FR-16** | Xác nhận booking | Chủ vé hoặc `ADMIN` đã xác thực 2FA có thể xác nhận vé `HELD` còn hạn nếu chuyến vẫn `SCHEDULED` và chưa khởi hành. Vé chuyển sang `CONFIRMED` mà không trừ ghế lần nữa. Xác nhận lặp trả lại vé đã xác nhận. Từ đúng thời điểm hết hạn, hệ thống từ chối xác nhận (`409 HOLD_EXPIRED`) và tác vụ nền thu hồi giữ chỗ theo BR-18. |
| **FR-17** | Xem booking | `USER` xem lịch sử có phân trang và chi tiết vé của mình, bao gồm giao dịch vừa đặt. `ADMIN` có thể xem chi tiết theo quyền quản trị. |
| **FR-18** | Hủy booking | Chủ vé hoặc `ADMIN` được hủy vé `HELD` hoặc `CONFIRMED` theo BR-12. Hệ thống chuyển vé sang `CANCELLED` và trả lại số ghế trong cùng giao dịch. |

#### Quản trị danh mục và vận hành

Các chức năng dưới đây yêu cầu `ADMIN` đã xác thực hai lớp.

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR-19** | Quản lý nhà xe | Xem, tạo và cập nhật nhà xe. Trước khi đổi trạng thái, hệ thống kiểm tra các phương tiện và chuyến liên quan. |
| **FR-20** | Quản lý địa điểm | Xem, tạo và sửa thông tin địa điểm. Địa điểm không có thao tác đổi trạng thái. |
| **FR-21** | Quản lý phương tiện | Xem, tạo và cập nhật nhà xe sở hữu, biển số, loại xe, sức chứa và trạng thái. Hệ thống từ chối thay đổi vi phạm ràng buộc của chuyến đang sử dụng xe. |
| **FR-22** | Quản lý tuyến đường | Xem, tạo và cập nhật tuyến, điểm đi, điểm đến và thời gian dự kiến. Khi tuyến đã được tham chiếu, hệ thống bảo vệ thông tin hành trình theo BR-06 và BR-07. |
| **FR-23** | Quản lý chuyến xe | Xem và lọc danh sách chuyến ở mọi trạng thái, tạo chuyến và cập nhật lịch theo BR-17. Chỉ được sửa hoặc hủy chuyến `SCHEDULED` chưa khởi hành. Hủy chuyến phải xử lý các vé liên quan theo BR-13. Với chuyến chạy theo lịch, tác vụ nền chuyển `SCHEDULED` sang `IN_PROGRESS` khi đến giờ đi và sang `COMPLETED` khi đến giờ đến. |
| **FR-24** | Tra cứu booking quản trị và ghi nhận hoàn tiền | Lọc danh sách vé theo tài khoản, chuyến hoặc trạng thái. Sau khi hoàn tiền bên ngoài, `ADMIN` ghi nhận vé `REFUND_PENDING` thành `REFUNDED`. Việc xem, xác nhận và hủy từng vé dùng chung các chức năng FR-16–18 theo quyền quản trị. |
| **FR-25** | Tra cứu nhật ký kiểm toán | Tìm sự kiện theo thao tác, kết quả, người thực hiện, đối tượng, mã yêu cầu hoặc khoảng thời gian. Kết quả có phân trang, mới nhất trước. Bộ lọc thời gian bao gồm mốc bắt đầu và loại trừ mốc kết thúc. |
| **FR-26** | Xem tổng quan quản trị (Dashboard) | Xem tổng số địa điểm, nhà xe, tuyến, phương tiện và số chuyến, số booking theo từng trạng thái. Mỗi trạng thái đều có số đếm, kể cả khi bằng 0. Bảng tổng hợp không trả hồ sơ hành khách hay thông tin từng vé. |

Xem [API quản trị](05-api-design.md#535-admin-trip-và-booking) để đối chiếu bộ lọc, phân trang và dữ liệu trả về cho FR-23–26.

### 1.3.3. Yêu cầu phi chức năng (Non-functional Requirements)

Bảy đặc tính dưới đây xác định mức chất lượng cần đạt ở Phase 2. Các ngưỡng là mục tiêu nghiệm thu. [Chương 02](02-architecture-drivers.md#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) mô tả điều kiện đo cho từng ASR. [Chương 08](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi kết quả kiểm chứng thực tế.

| Đặc tính | Ưu tiên | Mục tiêu chính | Yêu cầu kiến trúc |
|---|---|---|---|
| Data integrity | Rất cao | Không bán vượt số ghế, tạo vé trùng hay ghi dở giao dịch. Booking đã ghi bền phải được bảo toàn khi một instance API gặp sự cố hoặc PostgreSQL khởi động lại. | ASR-01, ASR-02 |
| Responsiveness | Rất cao | P95 tra cứu chuyến ≤ 300 ms, giữ ghế chuyến thường ≤ 500 ms. Khi có tranh ghế, P95 chuyến thường tăng tối đa 20% và P99 giữ ghế chuyến nóng ≤ 2 giây. | ASR-03, ASR-04 |
| Scalability | Rất cao | Khi cơ sở dữ liệu chưa bão hòa, tăng từ 1 lên 3 instance API phải tăng thông lượng đáp ứng mục tiêu chất lượng ít nhất 2,1 lần. | ASR-05 |
| Modularity | Rất cao | Thay đổi hạn giữ ghế qua cấu hình. Có thể thay nhà cung cấp email mà vẫn giữ nguyên mã xử lý đặt vé và controller. | ASR-09 |
| Security | Cao | Kiểm tra quyền trên từng vé, bắt buộc 2FA cho quản trị, thu hồi phiên trên mọi instance và bảo vệ nhật ký kiểm toán tối thiểu 90 ngày. | ASR-06, ASR-10 |
| Fault tolerance | Cao | Duy trì tra cứu và đặt vé khi SMTP gián đoạn. Giữ công việc gửi thư hủy chuyến ít nhất 7 ngày để có thể gửi bù. Tạm dừng nhận đặt vé khi không thể xác minh tồn ghế. | ASR-07, ASR-08 |
| Simplicity | Cao | Khởi chạy cục bộ bằng một lệnh. Quy trình CI hoàn thành trong tối đa 15 phút và có thể quay lại bản trước trong tối đa 5 phút. | ASR-11 |

P95 và P99 là các ngưỡng thời gian mà lần lượt 95% và 99% số yêu cầu hoàn tất trong giới hạn đó.

### 1.3.4. Quy tắc nghiệp vụ (Business Rules)

| Mã | Quy tắc | Điều kiện phải bảo đảm |
|---|---|---|
| **BR-01** | Email và mật khẩu | Email đăng ký phải hợp lệ, được chuẩn hóa và duy nhất. Mật khẩu mới dài 8–128 ký tự, có ít nhất một chữ hoa A–Z và một ký tự đặc biệt. Hệ thống chỉ lưu giá trị băm của mật khẩu. |
| **BR-02** | Điều kiện đăng nhập | Chỉ tài khoản `ACTIVE` đã xác minh email và cung cấp đủ thông tin xác thực hợp lệ mới được đăng nhập. |
| **BR-03** | Vòng đời OTP | OTP xác minh email và mã đặt lại mật khẩu gồm 6 chữ số, dùng một lần, mặc định có hiệu lực 10 phút. Mỗi mã cho phép tối đa 5 lần nhập sai. Hai lần gửi cách nhau ít nhất 60 giây. |
| **BR-04** | Phiên hợp lệ và quyền | API được bảo vệ kiểm tra JWT và phiên bản token của tài khoản. Người dùng không thể tự cấp quyền qua đăng ký hoặc thay đổi vai trò qua API. |
| **BR-05** | Chủ vé và quyền ADMIN | `USER` chỉ được xem, xác nhận và hủy vé do tài khoản của mình đặt. `ADMIN` thực hiện các thao tác được cấp quyền sau khi xác thực hai lớp. |
| **BR-06** | Tham chiếu danh mục | Nhà xe, xe, tuyến và chuyến phải tham chiếu dữ liệu hợp lệ. Hệ thống kiểm tra các chuyến liên quan trước khi cho phép đổi định danh hoặc trạng thái danh mục đang sử dụng. |
| **BR-07** | Tuyến hợp lệ và duy nhất | Điểm đi và điểm đến phải khác nhau. Mỗi cặp điểm đi và điểm đến theo cùng chiều chỉ có một tuyến. |
| **BR-08** | Sức chứa và dữ liệu chuyến | Xe phải có sức chứa dương. Chuyến cần tuyến, phương tiện, giờ đi, giờ đến và giá hợp lệ. |
| **BR-09** | Điều kiện giữ ghế | Chỉ giữ ghế trên chuyến `SCHEDULED` chưa khởi hành. Số ghế yêu cầu là số nguyên dương và không vượt số còn trống. Theo cấu hình mặc định, tổng ghế `HELD` và `CONFIRMED` của một tài khoản trên một chuyến không vượt 10. |
| **BR-10** | Toàn vẹn tồn ghế | Tạo booking và trừ ghế cùng thành công hoặc cùng hoàn tác. Kể cả khi có yêu cầu đồng thời, số ghế còn lại phải bằng sức chứa trừ số ghế thuộc các vé `HELD` và `CONFIRMED`, luôn trong khoảng từ 0 đến sức chứa. |
| **BR-11** | Chốt giá | Vé lưu đơn giá và tổng tiền bằng VND tại thời điểm giữ chỗ. Tổng tiền bằng đơn giá nhân số ghế. Đổi giá chuyến về sau không làm thay đổi giá đã ghi trên vé. |
| **BR-12** | Điều kiện hủy từng vé | `USER` chỉ tự hủy khi thời gian còn lại trước giờ đi lớn hơn thời hạn báo trước đã chốt trên vé (mặc định **30 phút**). `ADMIN` được bỏ qua mốc này. Cả hai chỉ hủy khi chuyến còn `SCHEDULED` và chưa khởi hành. Hủy lại vé `CANCELLED` trả kết quả cũ và không hoàn ghế lần nữa. Không hủy vé `EXPIRED`, `REFUND_PENDING` hoặc `REFUNDED`. |
| **BR-13** | Hủy chuyến và hoàn tiền | Hủy chuyến chuyển chuyến sang `CANCELLED`, hủy các vé `HELD`, chuyển các vé `CONFIRMED` sang `REFUND_PENDING` và trả ghế trong cùng giao dịch. Hệ thống xếp email cho từng vé chờ hoàn tiền. Sau khi hoàn tiền bên ngoài, `ADMIN` ghi nhận `REFUNDED`. |
| **BR-14** | Giữ bản ghi nghiệp vụ | Chức năng quản trị không xóa vật lý nhà xe, địa điểm, phương tiện, tuyến hoặc chuyến. |
| **BR-15** | Ghi nhật ký nhạy cảm | Nhật ký ghi nhận thao tác nhạy cảm về đăng nhập, đăng xuất, mật khẩu, 2FA, cấp hoặc thu quyền quản trị, sửa nhà xe, phương tiện và tuyến, quản lý chuyến, hủy vé bởi `ADMIN` và ghi nhận hoàn tiền. |
| **BR-16** | Chống đặt trùng | Trong 24 giờ, cùng tài khoản và cùng `Idempotency-Key` với nội dung đã chuẩn hóa giống nhau chỉ tạo tối đa một booking. Lần gửi lại trả trạng thái hiện tại của vé gốc. Dùng lại khóa với nội dung khác bị từ chối. |
| **BR-17** | Lịch và đổi xe | Hai chuyến chưa hủy trên cùng một xe không được chồng giờ. Chuyến có vé `HELD` hoặc `CONFIRMED` phải giữ nguyên tuyến và giờ đã cam kết. Nếu đổi xe, sức chứa mới phải đủ cho mọi ghế đang giữ và đã xác nhận. |
| **BR-18** | Hạn giữ chỗ | Thời gian giữ chỗ mặc định là 10 phút. Chỉ được xác nhận trước `holdExpiresAt`. Khi hết hạn, tác vụ nền chuyển vé còn `HELD` sang `EXPIRED` và trả ghế đúng một lần. |
| **BR-19** | Thu hồi phiên | Đăng xuất, đặt lại mật khẩu hoặc đổi mật khẩu làm mất hiệu lực toàn bộ JWT và refresh token đã cấp cho tài khoản. |
| **BR-20** | Giờ Việt Nam | Giờ đi, giờ đến, thời điểm đặt và hạn giữ chỗ được tính và hiển thị theo giờ Việt Nam (`Asia/Ho_Chi_Minh`). |

**Ví dụ về mốc hủy vé.** Chuyến khởi hành lúc 08:00, vé áp dụng mốc báo trước 30 phút. Nếu các điều kiện khác đều hợp lệ, `USER` còn có thể hủy lúc 07:29. Từ 07:30, chỉ `ADMIN` được hủy trước giờ đi. Từ 08:00, cả hai đều không được hủy vé này.

### 1.3.5. Luồng nghiệp vụ (Business Workflows)

Có thể tìm chuyến trước khi đăng nhập. Để đặt vé, người dùng cần tài khoản `USER`. Hai luồng cuối phân biệt hủy từng vé với hủy toàn bộ chuyến.

#### BF-01 - Đăng ký, xác minh email và đăng nhập

**Thành phần** · LC-01 và LC-02 đăng ký, xác minh email qua LC-23. LC-04 kiểm tra đăng nhập và LC-07 cấp phiên.

**Liên quan** · BReq-07, BReq-09 · FR-01–04, FR-10 · BR-01–04

```mermaid
flowchart TD
    A["GUEST gửi thông tin đăng ký"] --> B{"Dữ liệu hợp lệ?"}
    B -->|Không| X["Yêu cầu sửa thông tin"]
    B -->|Có| C{"Email đã đăng ký?"}
    C -->|Có| D["Trả thông báo chung và báo cho chủ tài khoản"]
    C -->|Chưa| E["Tạo USER chưa xác minh và xếp thư OTP"]
    E --> F["GUEST nhập mã từ email"]
    F --> G{"Mã đúng và còn hiệu lực?"}
    G -->|Không| H["Thử lại hoặc xin mã mới theo BR-03"]
    H --> F
    G -->|Có| I["Xác minh email"]
    I --> J["Đăng nhập bằng email và mật khẩu"]
    J --> K{"Đáp ứng BR-02?"}
    K -->|Có| L["Cấp phiên USER"]
    K -->|Không| M["Từ chối đăng nhập"]
```

Nếu dịch vụ email tạm ngừng, hệ thống giữ công việc gửi thư để thử lại trong thời hạn của mã. Tài khoản được cấp quyền `ADMIN` sau đó phải hoàn tất FR-10 trước khi quản trị.

#### BF-02 - Tìm kiếm chuyến xe

**Thành phần** · LC-09 tra địa điểm, LC-10 ghép lịch và thông tin công khai.

**Liên quan** · BReq-01 · FR-11–13 · BR-07–09, BR-20

```mermaid
flowchart TD
    A["Chọn điểm đi, điểm đến và ngày đi"] --> B["Tìm các chuyến còn mở bán"]
    B --> C{"Có chuyến phù hợp?"}
    C -->|Không| D["Thông báo không có kết quả"]
    D -->|Đổi điều kiện| A
    C -->|Có| E["So sánh giờ đi, nhà xe, giá và số ghế"]
    E --> F["Xem chi tiết chuyến"]
    F --> G{"Muốn giữ chỗ?"}
    G -->|Có| H["Dùng tài khoản USER để tiếp tục BF-03"]
    G -->|Không| I["Kết thúc tra cứu"]
```

#### BF-03 - Tạo và xác nhận booking

**Thành phần** · LC-16 kiểm soát tải. LC-17 cấp ghế, LC-18 giữ chỗ và xác nhận vé.

**Liên quan** · BReq-02–04 · FR-14–17 · BR-05, BR-09–11, BR-16, BR-18

```mermaid
flowchart TD
    A["USER nhập hành khách và số ghế"] --> B{"Hệ thống nhận xử lý?"}
    B -->|Tạm quá tải| C["Báo bận và thời gian chờ"]
    C -->|Thử lại với cùng nội dung và khóa| B
    B -->|Có| D{"Đã có booking cùng khóa?"}
    D -->|Có, cùng nội dung| E["Trả booking gốc theo trạng thái hiện tại"]
    D -->|Có, khác nội dung| F["Từ chối dùng lại khóa"]
    D -->|Chưa có hoặc không gửi khóa| G{"Chuyến hợp lệ, đủ ghế và trong hạn mức?"}
    G -->|Không| H["Từ chối toàn bộ yêu cầu"]
    G -->|Có| I["Trừ ghế và tạo vé HELD trong một giao dịch"]
    I -->|Lỗi| J["Hoàn tác toàn bộ giao dịch"]
    I -->|Thành công| K["Hiển thị mã vé, giá và hạn xác nhận"]
    K --> L{"Điều gì xảy ra tiếp theo?"}
    L -->|Xác nhận hợp lệ trước hạn| M["CONFIRMED · Giữ nguyên số ghế đã trừ"]
    L -->|Hết hạn giữ| N["EXPIRED · Trả ghế đúng một lần"]
    L -->|Yêu cầu hủy vé| O["Xử lý theo BF-04"]
    L -->|ADMIN hủy chuyến| P["Xử lý theo BF-05"]
```

Khi không nhận được phản hồi, người đặt có thể kiểm tra lịch sử hoặc gửi lại cùng nội dung và khóa đã dùng. Nếu hết ghế, người đặt có thể quay lại BF-02 để chọn chuyến khác. Xem [quyết định về vòng đời vé](adr/ADR-012-implement-booking-lifecycle.md), [hợp đồng đặt vé](05-api-design.md#534-booking) và [sơ đồ trình tự kỹ thuật](diagrams/sequence/README.md).

#### BF-04 - Hủy booking

**Thành phần** · LC-06 kiểm tra quyền truy cập. LC-21 kiểm tra quyền trên vé và điều kiện hủy, LC-17 trả ghế.

**Liên quan** · BReq-02–03, BReq-06 · FR-17–18 · BR-05, BR-10, BR-12

```mermaid
flowchart TD
    A["Chọn vé cần hủy"] --> B{"Chủ vé hoặc ADMIN đủ quyền?"}
    B -->|Không| C["Từ chối truy cập"]
    B -->|Có| D{"Vé đã CANCELLED?"}
    D -->|Có| E["Trả kết quả cũ, không hoàn ghế lần nữa"]
    D -->|Chưa| F{"Vé HELD hoặc CONFIRMED và đủ điều kiện BR-12?"}
    F -->|Không| G["Từ chối và giữ nguyên dữ liệu"]
    F -->|Có| H["Chuyển vé sang CANCELLED và trả ghế cùng giao dịch"]
    H -->|Thành công| I["Trả vé đã hủy"]
    H -->|Lỗi| J["Hoàn tác cả hai thay đổi"]
```

Hủy một vé theo BF-04 không làm thay đổi lịch chạy của chuyến. Trạng thái chờ hoàn tiền trong BF-05 áp dụng khi đơn vị vận hành hủy cả chuyến có vé đã xác nhận.

#### BF-05 - Quản trị chuyến xe

**Thành phần** · LC-13 lập lịch, LC-14 hủy chuyến, LC-15 cập nhật trạng thái theo giờ. LC-24 gửi thư hủy chuyến và LC-22 ghi nhận hoàn tiền.

**Liên quan** · BReq-05–06, BReq-08–09 · FR-19–26 · BR-06–08, BR-13–15, BR-17

```mermaid
flowchart TD
    A["ADMIN đã xác thực 2FA"] --> B{"Thao tác?"}
    B -->|Tạo hoặc sửa| C["Kiểm tra tuyến, xe, lịch, giá và các ghế đã cam kết"]
    C --> D{"Thỏa điều kiện FR-23 và BR-17?"}
    D -->|Không| X["Từ chối thay đổi"]
    D -->|Có| E["Lưu lịch chuyến và sức chứa"]
    B -->|Hủy chuyến| F{"Chuyến SCHEDULED và chưa khởi hành?"}
    F -->|Không| X
    F -->|Có| G["Hủy chuyến và xử lý vé trong cùng giao dịch"]
    G --> H["Vé HELD thành CANCELLED, vé CONFIRMED thành REFUND_PENDING"]
    H --> I["Trả ghế, ghi nhật ký và xếp thư cho các vé chờ hoàn tiền"]
    I -->|Lỗi giao dịch| J["Hoàn tác, không gửi thư"]
    I -->|Đã ghi thành công| K{"Có vé chờ hoàn tiền?"}
    K -->|Không| L["Kết thúc hủy chuyến"]
    K -->|Có| P["Theo dõi từng vé REFUND_PENDING"]
    P --> M["Gửi thông báo qua hàng đợi"]
    P --> N["ADMIN theo dõi và hoàn tiền bên ngoài"]
    N --> O["Ghi nhận REFUNDED cho từng vé đã hoàn tiền"]
```

Gửi email và hoàn tiền là hai công việc riêng. Lỗi gửi thư sau khi giao dịch thành công không khôi phục chuyến đã hủy. Nếu thiếu thông tin tuyến hoặc email, hệ thống [ghi nhận để xử lý thủ công](03-system-architecture.md#hủy-chuyến-khi-dịch-vụ-email-gián-đoạn) và giữ vé ở trạng thái chờ hoàn tiền. `ADMIN` dùng FR-24 để theo dõi từng vé, FR-25 để đối chiếu thao tác và FR-26 để xem tổng số vé theo trạng thái.
## 1.4. Bối cảnh và giới hạn (Additional Context)

### 1.4.1. Điều kiện vận hành

**Quy mô sử dụng.** Phase 2 chưa xác định số người dùng thực tế. Giả định ngày thường có 20–50 lượt đọc và khoảng 1 lượt giữ ghế mỗi giây. Khi mở bán dịp lễ, hàng trăm người có thể cùng đặt một chuyến. Đây là giả định để xây dựng kịch bản kiểm thử. Một người có thể thực hiện nhiều lượt tra cứu.

**Mở bán dịp lễ.** Nhu cầu có thể tập trung vào một vài chuyến thuận giờ. Số ghế trên mỗi chuyến vẫn cố định. Các kịch bản kiểm tải cần đo cả thời gian giữ ghế trên chuyến nóng và mức ảnh hưởng đến người đặt các chuyến khác.

**Hủy chuyến khi email gián đoạn.** Đơn vị vận hành vẫn cần biết vé nào đang chờ hoàn tiền và vé nào đã được xử lý. Việc gửi bù thông báo và việc hoàn tiền cho hành khách diễn ra độc lập.

**Môi trường sử dụng.** Hệ thống phục vụ qua web và REST API. Bản demo và các đợt kiểm tải dùng cấu hình theo [AC-03 ở mục 2.4](02-architecture-drivers.md#24-ràng-buộc-kiến-trúc-architecture-constraints).

### 1.4.2. Phạm vi Phase 2

| Nhóm | Trong phạm vi | Ngoài phạm vi |
|---|---|---|
| Tài khoản | Đăng ký, xác minh email, đăng nhập, quản lý phiên, khôi phục tài khoản, hồ sơ và 2FA cho `ADMIN` | Vai trò `STAFF`, tài khoản riêng cho từng nhà xe, API liệt kê mọi tài khoản, đổi vai trò hoặc bật/tắt tài khoản |
| Đặt vé | Tra cứu, giữ chỗ, xác nhận, xem lịch sử, hủy vé và trả ghế hết hạn | Sơ đồ chọn ghế, đồng bộ ghế với quầy vé, khuyến mãi và đánh giá nhà xe |
| Vận hành | Quản lý nhà xe, địa điểm, phương tiện, tuyến và chuyến. Tra cứu vé, xử lý hủy chuyến, xem tổng quan và nhật ký | Xóa vật lý bản ghi danh mục hoặc chuyến qua giao diện hay API quản trị |
| Thanh toán | Chốt giá khi giữ ghế, theo dõi và ghi nhận hoàn tiền | Thu tiền trực tuyến, hoàn tiền tự động và đối soát giao dịch thanh toán |
| Kênh liên lạc | Web và email | Ứng dụng di động riêng, trò chuyện và thông báo thời gian thực |

---

**Đọc tiếp** · [Mục lục kiến trúc](README.md#từ-bài-toán-đến-quyết-định-kiến-trúc) · [Đặc tính kiến trúc và tiêu chí nghiệm thu](02-architecture-drivers.md) · [Trách nhiệm của từng thành phần](03-system-architecture.md#321-thành-phần-logic-logical-components) · [Kiểm chứng các yêu cầu](08-verification-and-validation.md#truy-vết-yêu-cầu-đến-dữ-liệu)
