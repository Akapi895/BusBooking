# 1. Tổng quan và yêu cầu hệ thống

- [1.1. Mô tả bài toán](#11-mô-tả-bài-toán-description)
- [1.2. Tác nhân](#12-tác-nhân-actors)
- [1.3. Yêu cầu](#13-yêu-cầu-requirements)
- [1.4. Bối cảnh và giới hạn](#14-bối-cảnh-và-giới-hạn-additional-context)

## 1.1. Mô tả bài toán (Description)

**BusBooking** là hệ thống đặt vé xe khách trực tuyến, cho phép người dùng tìm chuyến, xem giá và đặt vé cho một hoặc nhiều hành khách. Đơn vị vận hành dùng hệ thống để lập lịch cho từng xe, quản lý số ghế mở bán và xử lý các vé bị ảnh hưởng khi lịch chạy thay đổi.

Vào dịp lễ, nhiều người có thể cùng tìm và đặt vé trên một chuyến xe. Số ghế trống hiển thị khi tra cứu có thể thay đổi trong lúc người đặt cân nhắc hoặc nhập thông tin hành khách. Khi nhận yêu cầu giữ chỗ, hệ thống phải kiểm tra xem chuyến xe còn đủ ghế cho cả nhóm hay không.

Chẳng hạn, Lan và Minh cùng thấy một chuyến xe còn **3 ghế**, mỗi người muốn đặt **2 ghế**. Nếu Lan giữ chỗ thành công trước, chuyến xe chỉ còn 1 ghế. Hệ thống báo cho Minh biết chuyến xe không còn đủ chỗ cho cả nhóm. Minh có thể chọn chuyến khác hoặc chủ động đặt lại 1 ghế.

Khi [giữ chỗ](#bf-03-giữ-chỗ-và-xác-nhận-vé) thành công (`HELD`), Lan được chốt giá vé và có tối đa **10 phút** để xác nhận theo cấu hình mặc định. Nếu quá hạn, lượt giữ chỗ chuyển sang trạng thái hết hạn (`EXPIRED`) và hệ thống mở bán lại 2 ghế. Nếu xác nhận đúng hạn trước khi chuyến khởi hành (`CONFIRMED`), Lan cam kết mua vé với mức giá đã chốt. Việc thu tiền diễn ra bên ngoài BusBooking.

Nếu đơn vị vận hành [hủy chuyến](#bf-05-quản-trị-chuyến-xe) sau khi Lan đã xác nhận, vé của Lan chuyển sang trạng thái chờ hoàn tiền (`REFUND_PENDING`). Đơn vị vận hành thực hiện hoàn tiền bên ngoài hệ thống và ghi nhận kết quả trên BusBooking để đối soát.

## 1.2. Tác nhân (Actors)

| Tác nhân | Vai trò | Tương tác chính với BusBooking | Điều kiện truy cập |
|---|---|---|---|
| **GUEST** | Người truy cập công khai | Tra cứu địa điểm, chuyến, giá và số ghế. Đăng ký, xác minh email, yêu cầu gửi lại OTP, đăng nhập hoặc đặt lại mật khẩu. | Chưa đăng nhập. Đăng ký công khai luôn tạo tài khoản **USER**. |
| **USER** | Người đặt vé | Tìm chuyến, giữ chỗ, xác nhận vé, xem lịch sử và hủy vé đã đặt. Quản lý hồ sơ và phiên đăng nhập. | Đã đăng nhập với vai trò **USER**. Chỉ `USER` được đặt vé và xem lịch sử cá nhân. Quyền quản lý vé thuộc tài khoản đã đặt, kể cả khi đặt hộ. |
| **ADMIN** | Quản trị viên | Tra cứu chuyến, quản lý hồ sơ, phiên và 2FA. Quản lý danh mục, chuyến và vé, ghi nhận hoàn tiền, xem tổng quan và tra cứu nhật ký kiểm toán. | Được [cấp quyền ADMIN](07-deployment-and-operations.md#76-quản-trị-hệ-thống-system-administration). Phải thiết lập xác thực hai yếu tố (2FA) và đăng nhập lại để dùng chức năng quản trị. |

#### Các bên liên quan (Stakeholders)

| Bên liên quan | Mối quan tâm và trách nhiệm |
|---|---|
| Nhà xe | Bảo đảm lịch chạy khả thi và đủ chỗ cho các vé đã nhận. |
| Đơn vị vận hành | Quản lý dữ liệu thay cho nhà xe và đối chiếu thông tin khi có khiếu nại. |
| Nhóm kỹ thuật | Kiểm thử, phát hành và khôi phục dịch vụ khi xảy ra sự cố. |

## 1.3. Yêu cầu (Requirements)

- [1.3.1. Yêu cầu nghiệp vụ](#131-yêu-cầu-nghiệp-vụ-business-requirements)
- [1.3.2. Yêu cầu chức năng](#132-yêu-cầu-chức-năng-functional-requirements)
- [1.3.3. Yêu cầu phi chức năng](#133-yêu-cầu-phi-chức-năng-non-functional-requirements)
- [1.3.4. Quy tắc nghiệp vụ](#134-quy-tắc-nghiệp-vụ-business-rules)
- [1.3.5. Luồng nghiệp vụ](#135-luồng-nghiệp-vụ-business-workflows)

### 1.3.1. Yêu cầu nghiệp vụ (Business Requirements)

Mỗi mã `BReq` mô tả một kết quả mà hành khách hoặc đơn vị vận hành cần đạt được. Hai cột cuối dẫn đến [chức năng](#132-yêu-cầu-chức-năng-functional-requirements) (`FR`) và [quy tắc nghiệp vụ](#134-quy-tắc-nghiệp-vụ-business-rules) (`BR`) tương ứng.

| Mã | Nhu cầu | Kết quả cần đạt | Chức năng | Quy tắc chính |
|---|---|---|---|---|
| **BReq&#8209;01** | Tìm chuyến phù hợp | Trước khi đăng nhập, hành khách so sánh được hành trình, giờ đi, giá và số ghế còn lại. | FR&#8209;11&#8288;–&#8288;13 | BR&#8209;07&#8288;–&#8288;09,&nbsp;BR&#8209;20 |
| **BReq&#8209;02** | Tự quản lý vé | Người đặt biết hạn giữ chỗ, xác nhận được vé, xem lại hoặc hủy vé theo chính sách. | FR&#8209;14&#8288;–&#8288;18 | BR&#8209;05,&nbsp;BR&#8209;11&#8288;–&#8288;12,&nbsp;BR&#8209;18 |
| **BReq&#8209;03** | Giữ đủ ghế cho cả nhóm | Hệ thống giữ đủ số ghế được yêu cầu hoặc từ chối toàn bộ. Nếu mất kết nối, người đặt có thể kiểm tra và thử lại cùng yêu cầu theo BR&#8209;16 mà không tạo vé trùng. | FR&#8209;14&#8288;–&#8288;16,&nbsp;FR&#8209;18 | BR&#8209;09&#8288;–&#8288;10,&nbsp;BR&#8209;16,&nbsp;BR&#8209;18 |
| **BReq&#8209;04** | Duy trì bán vé lúc cao điểm | Người đặt phân biệt được chuyến hết chỗ với hệ thống tạm bận và biết khi nào có thể thử lại. Người đi chuyến khác vẫn tra cứu và đặt vé được. | FR&#8209;12,&nbsp;FR&#8209;14&#8288;–&#8288;15 | BR&#8209;09&#8288;–&#8288;10,&nbsp;BR&#8209;16 |
| **BReq&#8209;05** | Điều phối xe và lịch chạy | Đơn vị vận hành tránh xếp trùng lịch xe và bảo đảm xe thay thế đủ chỗ cho các vé đang giữ hoặc đã xác nhận. | FR&#8209;19&#8288;–&#8288;23 | BR&#8209;06&#8288;–&#8288;08,&nbsp;BR&#8209;14,&nbsp;BR&#8209;17 |
| **BReq&#8209;06** | Xử lý hủy vé và hủy chuyến | Mỗi ghế chỉ được trả một lần. Đơn vị vận hành biết vé nào cần hoàn tiền và vé nào đã hoàn xong. | FR&#8209;18,&nbsp;FR&#8209;23&#8288;–&#8288;24 | BR&#8209;12&#8288;–&#8288;13,&nbsp;BR&#8209;15 |
| **BReq&#8209;07** | Bảo vệ tài khoản và vé | Chủ tài khoản có thể khôi phục quyền truy cập. Chỉ người đủ quyền mới được xem hoặc thay đổi thông tin được bảo vệ. | FR&#8209;01&#8288;–&#8288;10,&nbsp;FR&#8209;17&#8288;–&#8288;18 | BR&#8209;01&#8288;–&#8288;05,&nbsp;BR&#8209;19 |
| **BReq&#8209;08** | Theo dõi và giải trình | Đơn vị vận hành xem được số liệu tổng hợp và tra cứu ai đã thực hiện thao tác nhạy cảm, vào lúc nào và với kết quả gì. | FR&#8209;24&#8288;–&#8288;26 | BR&#8209;05,&nbsp;BR&#8209;15 |
| **BReq&#8209;09** | Thông báo cho đúng người | Chủ tài khoản nhận mã xác minh hoặc khôi phục qua email. Khi hủy chuyến, người có vé chờ hoàn tiền được thông báo. | FR&#8209;01&#8288;–&#8288;03,&nbsp;FR&#8209;06,&nbsp;FR&#8209;23 | BR&#8209;03,&nbsp;BR&#8209;13 |

### 1.3.2. Yêu cầu chức năng (Functional Requirements)

[Bảng truy vết](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping) nối 26 FR và 20 BR với 27 Logical Components. Xem [cách phân chia 9 module](03-system-architecture.md#331-phân-chia-module-module-decomposition). Các mã FR mô tả kết quả người dùng hoặc người vận hành có thể kiểm tra. Một chức năng có thể cần nhiều API. Xem [danh sách API](05-api-design.md#52-danh-sách-các-api-đã-triển-khai) để đối chiếu phương thức, đường dẫn và quyền truy cập.

#### Tài khoản, xác thực và phân quyền

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR&#8209;01** | Đăng ký tài khoản | `GUEST` cung cấp họ tên, email, số điện thoại và mật khẩu. Với email mới và dữ liệu hợp lệ, hệ thống tạo `USER` chưa xác minh và gửi mã xác minh. Với email đã đăng ký, hệ thống không tạo thêm tài khoản. Cả hai trường hợp đều trả thông báo chung. Với email đã đăng ký, chủ email nhận thư báo có người thử đăng ký bằng email của mình, tối đa một thư mỗi 24 giờ. Tài khoản không được xác minh trong 7 ngày bị xóa tự động. |
| **FR&#8209;02** | Xác minh email bằng OTP | `GUEST` cung cấp email, mã nhận qua thư và mật khẩu đã đặt khi đăng ký. Hệ thống chỉ đánh dấu đã xác minh khi mật khẩu khớp và mã đúng, còn hiệu lực, chưa dùng. Sai mã hay sai mật khẩu đều trả cùng một lỗi và tính là một lần nhập sai. Hệ thống không hiển thị OTP trong kết quả xác minh. |
| **FR&#8209;03** | Gửi lại OTP | `GUEST` có thể xin mã mới cho tài khoản chưa xác minh sau thời gian chờ. Khi cấp mã mới, hệ thống vô hiệu hóa mã cũ ngay và xếp thư vào hàng đợi. Trong thời gian chờ, hệ thống trả cùng thông báo nhưng không gửi mã mới. |
| **FR&#8209;04** | Đăng nhập và duy trì phiên | Người đăng nhập phải đáp ứng BR&#8209;02. `ADMIN` đã bật 2FA phải nhập thêm mã TOTP; nhập sai mã 5 lần liên tiếp thì không đăng nhập được bằng 2FA trong 1 giờ. Hệ thống giới hạn số lần thử theo IP và tài khoản. Khi vượt giới hạn, người đăng nhập phải chờ trước khi thử lại. Sau khi đăng nhập thành công, người dùng có thể tiếp tục làm việc bằng cách gia hạn phiên còn hiệu lực trong thời hạn của BR&#8209;04. |
| **FR&#8209;05** | Đăng xuất | `USER` và `ADMIN` có thể đăng xuất. Thao tác này kết thúc mọi phiên của tài khoản, kể cả phiên trên thiết bị khác. |
| **FR&#8209;06** | Quên và đặt lại mật khẩu | `GUEST` yêu cầu mã qua email. Tài khoản `ACTIVE` nhận được mã, kể cả khi chưa xác minh email. Hệ thống trả cùng một thông báo dù tài khoản có đủ điều kiện nhận mã hay không. Mã hợp lệ cho phép đặt mật khẩu mới, đánh dấu email đã xác minh và kết thúc các phiên cũ. |
| **FR&#8209;07** | Xem/cập nhật hồ sơ | `USER` và `ADMIN` xem hồ sơ, thay đổi họ tên và số điện thoại của mình. Chức năng này không cho phép thay đổi vai trò, trạng thái hoặc tình trạng xác minh email. |
| **FR&#8209;08** | Đổi mật khẩu | `USER` và `ADMIN` cung cấp mật khẩu hiện tại và mật khẩu mới khác mật khẩu cũ. Hệ thống giới hạn số lần thử theo tài khoản như khi đăng nhập. Đổi thành công sẽ thu hồi cả phiên đang dùng. Chủ tài khoản nhận email cảnh báo khi mật khẩu được đổi hoặc đặt lại. |
| **FR&#8209;09** | Kiểm soát truy cập | Hệ thống kiểm tra phiên và vai trò khi truy cập tài nguyên được bảo vệ. Với dữ liệu cá nhân, hệ thống còn kiểm tra quyền trên từng bản ghi theo BR&#8209;05. |
| **FR&#8209;10** | Xác thực hai yếu tố cho ADMIN | Trước khi sử dụng quyền quản trị, `ADMIN` phải thiết lập TOTP bằng mật khẩu hiện tại, xác nhận mã trên thiết bị và đăng nhập lại. Lần thiết lập đầu tiên còn cần mã thiết lập do người vận hành cấp khi trao quyền (hạn 24 giờ, hết hiệu lực khi 2FA được bật). Mỗi mã chỉ dùng một lần. Khi đổi thiết bị, `ADMIN` phải cung cấp thêm mã còn hiệu lực từ thiết bị hiện tại. Nếu mất thiết bị, người vận hành xác minh chủ tài khoản trước khi khôi phục. Chủ tài khoản nhận email cảnh báo khi TOTP được thiết lập và khi đăng nhập bằng TOTP bị khóa sau 5 lần sai liên tiếp. |

Các thao tác xác thực khi chưa đăng nhập bị giới hạn số lần thử theo IP. Đăng nhập, đổi mật khẩu và 2FA còn bị giới hạn theo tài khoản. Mã xác minh email và mã đặt lại mật khẩu bị vô hiệu sau 5 lần nhập sai, và mỗi tài khoản chỉ nhận mã mới sau 60 giây (BR&#8209;03). Xem [quy định về xác thực và phiên đăng nhập](05-api-design.md#531-authentication).

#### Địa điểm và tra cứu chuyến xe

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR&#8209;11** | Tra cứu địa điểm công khai | `GUEST`, `USER` và `ADMIN` có thể tìm địa điểm theo từ khóa để chọn điểm đi và điểm đến. |
| **FR&#8209;12** | Tìm kiếm chuyến xe | Người tra cứu có thể lọc theo điểm đi, điểm đến và ngày khởi hành. Kết quả chỉ gồm chuyến `SCHEDULED` chưa khởi hành và còn ghế, sắp theo giờ đi rồi mã định danh chuyến. Danh sách có phân trang, tổng số kết quả và số trang. |
| **FR&#8209;13** | Xem chi tiết chuyến | Người tra cứu xem tuyến, nhà xe, loại xe, giờ đi và đến, giá vé, số ghế còn trống và trạng thái. Thông tin hiển thị chưa bảo đảm còn chỗ khi đặt. Hệ thống kiểm tra lại theo FR&#8209;15. |

#### Đặt vé và quản lý vé

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR&#8209;14** | Giữ chỗ | `USER` chọn chuyến, nhập tên hành khách, số điện thoại và số ghế. Khi thành công, hệ thống trừ ghế, tạo vé `HELD` và trả mã vé, đơn giá, tổng tiền cùng hạn xác nhận. Nếu dùng mã chống đặt trùng, `USER` có thể gửi lại cùng yêu cầu theo BR&#8209;16 mà không tạo vé trùng. |
| **FR&#8209;15** | Kiểm tra khả năng đặt vé | Hệ thống kiểm tra chuyến, số ghế và hạn mức tài khoản trước khi chấp nhận toàn bộ yêu cầu. Khi nhiều người cùng đặt, số ghế đã cấp không được vượt sức chứa. Khi thiếu ghế, người đặt được báo để chọn lại số lượng hoặc đổi chuyến. Khi hệ thống tạm quá tải, người đặt nhận được hướng dẫn về thời gian chờ trước khi thử lại. |
| **FR&#8209;16** | Xác nhận vé | Chủ vé hoặc `ADMIN` đã xác thực 2FA có thể xác nhận vé `HELD` còn hạn nếu chuyến vẫn `SCHEDULED` và chưa khởi hành. Vé chuyển sang `CONFIRMED` mà không trừ ghế lần nữa. Xác nhận lặp trả lại vé đã xác nhận. Từ đúng thời điểm hết hạn, hệ thống từ chối xác nhận và tác vụ nền thu hồi giữ chỗ theo BR&#8209;18. |
| **FR&#8209;17** | Xem vé | `USER` xem lịch sử có phân trang và chi tiết vé của mình, bao gồm giao dịch vừa đặt. `ADMIN` có thể xem chi tiết theo quyền quản trị. |
| **FR&#8209;18** | Hủy vé | Chủ vé hoặc `ADMIN` được hủy vé `HELD` hoặc `CONFIRMED` theo BR&#8209;12. Hệ thống chuyển vé sang `CANCELLED` và trả lại số ghế trong cùng giao dịch. |

#### Quản trị danh mục và vận hành

Các chức năng dưới đây yêu cầu `ADMIN` đã xác thực hai yếu tố.

| Mã | Chức năng | Hành vi và kết quả mong đợi |
|---|---|---|
| **FR&#8209;19** | Quản lý nhà xe | Xem, tạo và cập nhật nhà xe. Trước khi đổi trạng thái, hệ thống kiểm tra các phương tiện và chuyến liên quan. |
| **FR&#8209;20** | Quản lý địa điểm | Xem, tạo và sửa thông tin địa điểm. Địa điểm không có thao tác đổi trạng thái. |
| **FR&#8209;21** | Quản lý phương tiện | Xem, tạo và cập nhật nhà xe sở hữu, biển số, loại xe, sức chứa và trạng thái. Hệ thống từ chối thay đổi vi phạm ràng buộc của chuyến đang sử dụng xe. |
| **FR&#8209;22** | Quản lý tuyến đường | Xem, tạo và cập nhật tuyến, điểm đi, điểm đến và thời gian dự kiến. Khi tuyến đã được tham chiếu, hệ thống bảo vệ thông tin hành trình theo BR&#8209;06 và BR&#8209;07. |
| **FR&#8209;23** | Quản lý chuyến xe | Xem và lọc danh sách chuyến ở mọi trạng thái, tạo chuyến và cập nhật lịch theo BR&#8209;17. Chỉ được sửa hoặc hủy chuyến `SCHEDULED` chưa khởi hành. Hủy chuyến phải xử lý các vé liên quan theo BR&#8209;13. Với chuyến chạy theo lịch, tác vụ nền chuyển `SCHEDULED` sang `IN_PROGRESS` khi đến giờ đi và sang `COMPLETED` khi đến giờ đến. |
| **FR&#8209;24** | Tra cứu vé toàn hệ thống và ghi nhận hoàn tiền | Lọc danh sách vé theo tài khoản, chuyến hoặc trạng thái. Sau khi hoàn tiền bên ngoài, `ADMIN` ghi nhận vé `REFUND_PENDING` thành `REFUNDED`. Việc xem, xác nhận và hủy từng vé dùng chung các chức năng FR&#8209;16&#8288;–&#8288;18 theo quyền quản trị. |
| **FR&#8209;25** | Tra cứu nhật ký kiểm toán | Tìm sự kiện theo thao tác, kết quả, người thực hiện, đối tượng, mã yêu cầu hoặc khoảng thời gian. Kết quả có phân trang, mới nhất trước. Bộ lọc thời gian bao gồm mốc bắt đầu và loại trừ mốc kết thúc. |
| **FR&#8209;26** | Xem tổng quan quản trị (Dashboard) | Xem tổng số địa điểm, nhà xe, tuyến, phương tiện và số chuyến, số vé theo từng trạng thái. Mỗi trạng thái đều có số đếm, kể cả khi bằng 0. Bảng tổng hợp không trả hồ sơ hành khách hay thông tin từng vé. |

Xem [API quản trị](05-api-design.md#535-admin-trip-và-booking) để đối chiếu bộ lọc, phân trang và dữ liệu trả về cho FR-23–26.

### 1.3.3. Yêu cầu phi chức năng (Non-functional Requirements)

[Ba động lực thiết kế](02-architecture-drivers.md#21-ba-động-lực-thiết-kế) định hướng việc lựa chọn sáu đặc tính kiến trúc. **Security** là yêu cầu phi chức năng bắt buộc cho mọi phương án. Các quy tắc nghiệp vụ luôn phải đúng. Mục tiêu chất lượng dịch vụ (SLO) được đánh giá theo từng kịch bản và môi trường đo. [Chương 02](02-architecture-drivers.md#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) mô tả điều kiện đo cho từng ASR. [Chương 08](08-verification-and-validation.md#86-ma-trận-kiểm-chứng-asr) ghi kết quả kiểm chứng thực tế.

| Yêu cầu phi chức năng | Ưu tiên | Mục tiêu chính | Yêu cầu kiến trúc |
|---|---|---|---|
| Data integrity | Rất cao | Không bán vượt số ghế, tạo vé trùng hay ghi dở giao dịch. Vé đã lưu thành công phải được bảo toàn khi một instance API gặp sự cố hoặc PostgreSQL khởi động lại. | ASR&#8209;01,&nbsp;ASR&#8209;05,&nbsp;ASR&#8209;08 |
| Responsiveness | Rất cao | P95 tra cứu ≤ 300 ms. P95 giữ chỗ chuyến thường, xác nhận, hủy vé và đăng nhập ≤ 500 ms. Tỷ lệ lỗi ngoài dự kiến ≤ 0,1% cho từng thao tác. Với bài tranh ghế, chấm độ trễ chuyến thường sau 30 giây tải Normal. | ASR&#8209;02,&nbsp;ASR&#8209;03 |
| Scalability | Rất cao | Theo dõi độ trễ, thông lượng thành công và tỷ lệ lỗi khi tăng riêng số người dùng đồng thời, tốc độ giao dịch hoặc lượng dữ liệu lịch sử trên cùng cấu hình. AC-06 quy định tính nhất quán giữa các instance. | ASR&#8209;03 |
| Modularity | Rất cao | Thay đổi hạn giữ chỗ qua cấu hình. Có thể thay nhà cung cấp email mà vẫn giữ nguyên mã xử lý đặt vé và lớp tiếp nhận yêu cầu. | ASR&#8209;07 |
| Security | Cao | Kiểm tra quyền trên từng vé, bắt buộc 2FA cho quản trị, thu hồi phiên trên mọi instance và bảo vệ nhật ký kiểm toán tối thiểu 90 ngày. | ASR&#8209;04,&nbsp;ASR&#8209;08 |
| Fault tolerance | Cao | Cô lập tải trên chuyến nóng để chuyến khác vẫn nhận đặt vé. Duy trì tra cứu và đặt vé khi SMTP gián đoạn. Giữ công việc gửi thư hủy chuyến ít nhất 7 ngày để có thể gửi bù. Tạm dừng nhận đặt vé khi không thể xác minh tồn ghế. | ASR&#8209;02,&nbsp;ASR&#8209;05,&nbsp;ASR&#8209;06 |
| Simplicity | Cao | Giới hạn phạm vi thay đổi, giữ một đơn vị triển khai backend và quy trình vận hành đơn giản. | ASR&#8209;07 |

P95 là thời gian mà ít nhất 95% yêu cầu hoàn tất trong giới hạn đó. Theo dõi thêm P99 để phát hiện các yêu cầu chậm ở cuối phân bố.

### 1.3.4. Quy tắc nghiệp vụ (Business Rules)

| Mã | Quy tắc | Điều kiện phải bảo đảm |
|---|---|---|
| **BR&#8209;01** | Email và mật khẩu | Email đăng ký phải hợp lệ, được chuẩn hóa và duy nhất. Mật khẩu mới dài 12–128 ký tự, không bắt buộc chữ hoa hay ký tự đặc biệt và không thuộc danh sách khoảng 10.000 mật khẩu phổ biến. Quy tắc chỉ áp dụng khi đặt mật khẩu mới; mật khẩu đang dùng vẫn đăng nhập được. Hệ thống chỉ lưu giá trị băm của mật khẩu. |
| **BR&#8209;02** | Điều kiện đăng nhập | Chỉ tài khoản `ACTIVE` đã xác minh email và cung cấp đủ thông tin xác thực hợp lệ mới được đăng nhập. |
| **BR&#8209;03** | Vòng đời OTP | OTP xác minh email và mã đặt lại mật khẩu gồm 8 chữ số, dùng một lần, mặc định có hiệu lực 10 phút. Mỗi mã cho phép tối đa 5 lần nhập sai. Hai lần gửi cách nhau ít nhất 60 giây. |
| **BR&#8209;04** | Phiên hợp lệ và quyền | Mỗi thao tác cần đăng nhập chỉ được thực hiện khi phiên còn hiệu lực và tài khoản có đủ quyền. Phiên `USER` kéo dài tối đa 7 ngày kể từ khi đăng nhập. Phiên `ADMIN` kéo dài tối đa 12 giờ và kết thúc sau 30 phút không hoạt động. Người dùng không thể tự cấp quyền khi đăng ký hoặc thay đổi vai trò qua chức năng cập nhật hồ sơ. |
| **BR&#8209;05** | Chủ vé và quyền ADMIN | `USER` chỉ được xem, xác nhận và hủy vé do tài khoản của mình đặt; vé của tài khoản khác được xử lý như vé không tồn tại. `ADMIN` thực hiện các thao tác được cấp quyền sau khi xác thực hai yếu tố. |
| **BR&#8209;06** | Tham chiếu danh mục | Nhà xe, xe, tuyến và chuyến phải tham chiếu dữ liệu hợp lệ. Hệ thống kiểm tra các chuyến liên quan trước khi cho phép đổi định danh hoặc trạng thái danh mục đang sử dụng. |
| **BR&#8209;07** | Tuyến hợp lệ và duy nhất | Điểm đi và điểm đến phải khác nhau. Mỗi cặp điểm đi và điểm đến theo cùng chiều chỉ có một tuyến. |
| **BR&#8209;08** | Sức chứa và dữ liệu chuyến | Xe phải có sức chứa dương. Chuyến cần tuyến, phương tiện, giờ đi, giờ đến và giá hợp lệ. |
| **BR&#8209;09** | Điều kiện giữ chỗ | Chỉ giữ chỗ trên chuyến `SCHEDULED` chưa khởi hành. Số ghế yêu cầu là số nguyên dương và không vượt số còn trống. Theo cấu hình mặc định, tổng ghế `HELD` và `CONFIRMED` của một tài khoản trên một chuyến không vượt 10. |
| **BR&#8209;10** | Toàn vẹn tồn ghế | Tạo vé và trừ ghế cùng thành công hoặc cùng hoàn tác. Kể cả khi có yêu cầu đồng thời, số ghế còn lại phải bằng sức chứa trừ số ghế thuộc các vé `HELD` và `CONFIRMED`, luôn trong khoảng từ 0 đến sức chứa. |
| **BR&#8209;11** | Chốt giá | Vé lưu đơn giá và tổng tiền bằng VND tại thời điểm giữ chỗ. Tổng tiền bằng đơn giá nhân số ghế. Đổi giá chuyến về sau không làm thay đổi giá đã ghi trên vé. |
| **BR&#8209;12** | Điều kiện hủy từng vé | `USER` chỉ tự hủy khi thời gian còn lại trước giờ đi lớn hơn thời hạn báo trước đã chốt trên vé (mặc định **30 phút**). `ADMIN` được bỏ qua mốc này. Cả hai chỉ hủy khi chuyến còn `SCHEDULED` và chưa khởi hành. Hủy lại vé `CANCELLED` trả kết quả cũ và không hoàn ghế lần nữa. Không hủy vé `EXPIRED`, `REFUND_PENDING` hoặc `REFUNDED`. |
| **BR&#8209;13** | Hủy chuyến và hoàn tiền | Hủy chuyến chuyển chuyến sang `CANCELLED`, hủy các vé `HELD`, chuyển các vé `CONFIRMED` sang `REFUND_PENDING` và trả ghế trong cùng giao dịch. Hệ thống xếp email cho từng vé chờ hoàn tiền. Sau khi hoàn tiền bên ngoài, `ADMIN` ghi nhận `REFUNDED`. |
| **BR&#8209;14** | Giữ bản ghi nghiệp vụ | Chức năng quản trị không xóa vật lý nhà xe, địa điểm, phương tiện, tuyến hoặc chuyến. |
| **BR&#8209;15** | Ghi nhật ký nhạy cảm | Nhật ký ghi nhận thao tác nhạy cảm về đăng nhập, đăng xuất, mật khẩu, 2FA, cấp hoặc thu quyền quản trị, sửa nhà xe, phương tiện và tuyến, quản lý chuyến, hủy vé bởi `ADMIN` và ghi nhận hoàn tiền. |
| **BR&#8209;16** | Chống đặt trùng | Trong 24 giờ, nếu cùng một tài khoản gửi lại cùng nội dung sau khi chuẩn hóa với cùng mã chống đặt trùng, hệ thống trả trạng thái hiện tại của vé gốc và không tạo thêm vé. Nếu nội dung khác, hệ thống từ chối dùng lại mã đó. |
| **BR&#8209;17** | Lịch và đổi xe | Hai chuyến chưa hủy trên cùng một xe không được chồng giờ. Chuyến có vé `HELD` hoặc `CONFIRMED` phải giữ nguyên tuyến và giờ đã cam kết. Nếu đổi xe, sức chứa mới phải đủ cho mọi ghế đang giữ và đã xác nhận. |
| **BR&#8209;18** | Hạn giữ chỗ | Thời gian giữ chỗ mặc định là 10 phút. Chỉ được xác nhận trước hạn giữ chỗ và trước giờ khởi hành. Khi hết hạn, tác vụ nền chuyển vé còn `HELD` sang `EXPIRED` và trả ghế đúng một lần. |
| **BR&#8209;19** | Thu hồi phiên | Đăng xuất, đổi mật khẩu hoặc đặt lại mật khẩu thành công sẽ kết thúc mọi phiên của tài khoản trên tất cả thiết bị. Các phiên cũ không thể gia hạn. |
| **BR&#8209;20** | Giờ Việt Nam | Giờ đi, giờ đến, thời điểm đặt và hạn giữ chỗ được tính và hiển thị theo giờ Việt Nam (`Asia/Ho_Chi_Minh`). |

**Ví dụ về mốc hủy vé.** Chuyến khởi hành lúc 08:00, vé áp dụng mốc báo trước 30 phút. Nếu các điều kiện khác đều hợp lệ, `USER` còn có thể hủy lúc 07:29. Từ 07:30, chỉ `ADMIN` được hủy trước giờ đi. Từ 08:00, cả hai đều không được hủy vé này.

### 1.3.5. Luồng nghiệp vụ (Business Workflows)

#### BF-01. Đăng ký, xác minh email và đăng nhập

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `GUEST` |
| **Điều kiện tiên quyết** | Người đăng ký có thể nhận OTP tại địa chỉ email đã cung cấp. |
| **Điều kiện sau khi thực hiện** | Với email mới, hệ thống tạo tài khoản `USER`. Sau khi xác minh email và đăng nhập thành công, người dùng nhận phiên đăng nhập. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;07,&nbsp;BReq&#8209;09 |
| **Yêu cầu chức năng** | FR&#8209;01&#8288;–&#8288;04,&nbsp;FR&#8209;10 |
| **Quy tắc nghiệp vụ** | BR&#8209;01&#8288;–&#8288;04 |

```mermaid
flowchart TD
    A["GUEST gửi thông tin đăng ký"] --> B{"Dữ liệu hợp lệ?"}
    B -->|Không| X["Yêu cầu sửa thông tin"]
    B -->|Có| C{"Email đã đăng ký?"}
    C -->|Có| D["Trả thông báo chung và báo cho chủ tài khoản"]
    C -->|Chưa| E["Tạo USER chưa xác minh và xếp thư OTP"]
    E --> F["GUEST nhập mã từ email và mật khẩu đã đặt"]
    F --> G{"Mã còn hiệu lực, mã và mật khẩu đúng?"}
    G -->|Không| H["Thử lại hoặc xin mã mới theo BR-03"]
    H --> F
    G -->|Có| I["Xác minh email"]
    I --> J["Đăng nhập bằng email và mật khẩu"]
    J --> K{"Đáp ứng BR-02?"}
    K -->|Có| L["Cấp phiên USER"]
    K -->|Không| M["Từ chối đăng nhập"]
```

Nếu dịch vụ email tạm ngừng, hệ thống giữ công việc gửi thư để thử lại trong thời hạn của mã. Tài khoản được cấp quyền `ADMIN` sau đó phải hoàn tất FR-10 trước khi quản trị.

Nếu email đã bị người khác đăng ký nhưng chưa xác minh, chủ email nhận thư báo tài khoản đã tồn tại. Chủ email dùng chức năng quên mật khẩu ([BF-06](#bf-06-quản-lý-tài-khoản-phiên-đăng-nhập-và-khôi-phục-mật-khẩu)) để đặt mật khẩu của mình và xác minh email trong cùng bước; mật khẩu do người đăng ký trước đặt mất hiệu lực. Mã xác minh một mình không kích hoạt được tài khoản này, vì bước xác minh còn yêu cầu mật khẩu mà chỉ người đăng ký trước biết.

#### BF-02. Tìm kiếm chuyến xe

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `GUEST`, `USER`, `ADMIN` |
| **Điều kiện tiên quyết** | Có thể tra cứu trước khi đăng nhập. |
| **Điều kiện sau khi thực hiện** | Hệ thống hiển thị các chuyến phù hợp để so sánh và xem chi tiết, hoặc thông báo không có kết quả. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;01 |
| **Yêu cầu chức năng** | FR&#8209;11&#8288;–&#8288;13 |
| **Quy tắc nghiệp vụ** | BR&#8209;07&#8288;–&#8288;09,&nbsp;BR&#8209;20 |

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

#### BF-03. Giữ chỗ và xác nhận vé

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `USER` tạo và xác nhận vé. `ADMIN` đã xác thực 2FA cũng có thể xác nhận vé. |
| **Điều kiện tiên quyết** | `USER` đã đăng nhập và chọn chuyến còn mở bán. Để xác nhận, người yêu cầu phải có quyền đối với vé theo BR&#8209;05. |
| **Điều kiện sau khi thực hiện** | Giữ chỗ thành công tạo vé `HELD`. Vé chuyển sang `CONFIRMED` nếu được xác nhận đúng hạn khi chuyến còn `SCHEDULED` và chưa khởi hành. Nếu hết hạn, vé chuyển sang `EXPIRED` và hệ thống trả ghế đúng một lần. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;02&#8288;–&#8288;04 |
| **Yêu cầu chức năng** | FR&#8209;14&#8288;–&#8288;17 |
| **Quy tắc nghiệp vụ** | BR&#8209;05,&nbsp;BR&#8209;09&#8288;–&#8288;11,&nbsp;BR&#8209;16,&nbsp;BR&#8209;18 |

```mermaid
flowchart TD
    A["USER nhập hành khách và số ghế"] --> B{"Hệ thống nhận xử lý?"}
    B -->|Tạm quá tải| C["Báo bận và thời gian chờ"]
    C -->|Thử lại sau thời gian chờ| B
    B -->|Có| D{"Tài khoản đã dùng mã chống đặt trùng này?"}
    D -->|Có, cùng nội dung| E["Trả vé gốc theo trạng thái hiện tại"]
    D -->|Có, khác nội dung| F["Từ chối dùng lại mã chống đặt trùng"]
    D -->|Chưa dùng hoặc không gửi mã| G{"Chuyến hợp lệ, đủ ghế và trong hạn mức?"}
    G -->|Không| H["Từ chối toàn bộ yêu cầu"]
    G -->|Có| I["Trừ ghế và tạo vé HELD trong một giao dịch"]
    I -->|Lỗi| J["Hoàn tác toàn bộ giao dịch"]
    I -->|Thành công| K["Hiển thị mã vé, giá và hạn xác nhận"]
    K --> L{"Điều gì xảy ra tiếp theo?"}
    L -->|Yêu cầu xác nhận| S{"Vé còn trong hạn giữ chỗ?"}
    S -->|Không| T["Từ chối xác nhận vé hết hạn"]
    S -->|Có| Q{"Chuyến SCHEDULED và chưa khởi hành?"}
    Q -->|Có| M["CONFIRMED · Giữ nguyên số ghế đã trừ"]
    Q -->|Không| R["Từ chối xác nhận dù vé còn hạn"]
    L -->|Hết hạn giữ| N["EXPIRED · Trả ghế đúng một lần"]
    L -->|Yêu cầu hủy vé| O["Xử lý theo BF-04"]
    L -->|ADMIN hủy chuyến| P["Xử lý theo BF-05"]
```

Khi không nhận được phản hồi, người đặt có thể kiểm tra lịch sử hoặc gửi lại cùng nội dung và mã chống đặt trùng đã dùng. Nếu hết ghế, người đặt có thể quay lại BF-02 để chọn chuyến khác. Xem [quyết định về vòng đời vé](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md), [hợp đồng đặt vé](05-api-design.md#534-booking) và [sơ đồ trình tự kỹ thuật](diagrams/sequence/README.md).

#### BF-04. Hủy vé

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `USER` là chủ vé hoặc `ADMIN` đã xác thực 2FA. |
| **Điều kiện tiên quyết** | Vé đã tồn tại và người yêu cầu có quyền hủy. Với vé `HELD` hoặc `CONFIRMED`, áp dụng BR&#8209;12. Với vé `CANCELLED`, cho phép gửi lại yêu cầu hủy. |
| **Điều kiện sau khi thực hiện** | Vé chuyển sang `CANCELLED` và hệ thống trả ghế đúng một lần. Yêu cầu hủy lặp trả lại kết quả cũ. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;02&#8288;–&#8288;03,&nbsp;BReq&#8209;06 |
| **Yêu cầu chức năng** | FR&#8209;17&#8288;–&#8288;18 |
| **Quy tắc nghiệp vụ** | BR&#8209;05,&nbsp;BR&#8209;10,&nbsp;BR&#8209;12 |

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

#### BF-05. Quản trị chuyến xe

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `ADMIN` |
| **Điều kiện tiên quyết** | `ADMIN` đã đăng nhập và xác thực 2FA. Chỉ được sửa hoặc hủy chuyến `SCHEDULED` chưa khởi hành. |
| **Điều kiện sau khi thực hiện** | Khi tạo hoặc sửa, hệ thống lưu lịch và sức chứa. Khi hủy chuyến, hệ thống trả ghế, hủy vé `HELD` và chuyển vé `CONFIRMED` sang `REFUND_PENDING`. `ADMIN` ghi nhận `REFUNDED` sau khi hoàn tiền. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;05&#8288;–&#8288;06,&nbsp;BReq&#8209;08&#8288;–&#8288;09 |
| **Chức năng trực tiếp** | FR&#8209;23,&nbsp;FR&#8209;24 |
| **Chức năng liên quan** | FR&#8209;19&#8288;–&#8288;22,&nbsp;FR&#8209;25&#8288;–&#8288;26 |
| **Quy tắc nghiệp vụ** | BR&#8209;06&#8288;–&#8288;08,&nbsp;BR&#8209;13&#8288;–&#8288;15,&nbsp;BR&#8209;17 |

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

#### BF-06. Quản lý tài khoản, phiên đăng nhập và khôi phục mật khẩu

| Thuộc tính | Nội dung |
|---|---|
| **Tác nhân** | `USER` và `ADMIN` quản lý tài khoản của mình. `GUEST` có thể yêu cầu đặt lại mật khẩu. |
| **Điều kiện tiên quyết** | Quản lý hồ sơ, đổi mật khẩu và đăng xuất cần phiên hợp lệ. Để nhận mã đặt lại mật khẩu, tài khoản phải ở trạng thái `ACTIVE`, đã xác minh email hay chưa đều được. |
| **Điều kiện sau khi thực hiện** | Cập nhật hồ sơ giữ nguyên vai trò và trạng thái tài khoản. Đăng xuất, đổi hoặc đặt lại mật khẩu thành công kết thúc mọi phiên trên tất cả thiết bị. Đặt lại mật khẩu thành công còn đánh dấu email đã xác minh và hủy mã xác minh email đang chờ. |
| **Yêu cầu nghiệp vụ** | BReq&#8209;07,&nbsp;BReq&#8209;09 |
| **Yêu cầu chức năng** | FR&#8209;05&#8288;–&#8288;09 |
| **Quy tắc nghiệp vụ** | BR&#8209;01,&nbsp;BR&#8209;03&#8288;–&#8288;04,&nbsp;BR&#8209;19 |

```mermaid
flowchart TD
    A{"Nhu cầu của người dùng?"}
    A -->|Quản lý tài khoản| B{"Phiên hợp lệ và đủ quyền?"}
    B -->|Không| C["Từ chối truy cập"]
    B -->|Có| D{"Thao tác?"}
    D -->|Hồ sơ| E["Xem hồ sơ hoặc cập nhật họ tên, số điện thoại"]
    D -->|Đăng xuất| F["Kết thúc mọi phiên của tài khoản"]
    D -->|Đổi mật khẩu| G{"Mật khẩu hiện tại và mật khẩu mới đáp ứng FR-08?"}
    G -->|Không| H["Từ chối thay đổi mật khẩu"]
    G -->|Có| I["Lưu mật khẩu mới"]
    A -->|Quên mật khẩu| J["Nhập email và nhận thông báo chung"]
    J --> K{"Tài khoản đủ điều kiện nhận mã?"}
    K -->|Không| L["Không gửi mã"]
    K -->|Có| U["Gửi mã qua email theo BR-03"]
    U --> M["Nhập mã và mật khẩu mới"]
    M --> N{"Mã và mật khẩu mới hợp lệ?"}
    N -->|Không| H
    N -->|Có| O["Đánh dấu mã đã sử dụng và email đã xác minh"]
    O --> I
    I --> F
    F --> P["Đăng nhập lại để tiếp tục sử dụng tài khoản"]
```

## 1.4. Bối cảnh và giới hạn (Additional Context)

### 1.4.1. Bối cảnh vận hành (Operational Context)

Phase 2 chưa có số liệu sử dụng thực tế. Các giả định dưới đây là cơ sở xây dựng [kịch bản kiểm thử hiệu năng](../load-tests/ACCEPTANCE.md#ma-trận-kịch-bản-kiến-trúc) và [các mức tải giả định](../load-tests/ACCEPTANCE.md#các-mức-tải-phase-2).

| Điều kiện | Mô tả |
|---|---|
| Nhu cầu đi lại | Lượng truy cập có thể tăng mạnh vào cuối tuần, dịp lễ và Tết. |
| Hành vi tra cứu | `GUEST` và `USER` có thể xem nhiều chuyến trước khi quyết định đặt vé. Số lượt tra cứu dự kiến cao hơn số lượt giữ chỗ. |
| Tranh chấp ghế | Nhiều `USER` có thể cùng yêu cầu giữ những ghế cuối của một chuyến trong khi các chuyến khác vẫn nhận đặt vé. |
| Dịch vụ email | Khi dịch vụ email gián đoạn, mã xác minh và thông báo có thể đến muộn. `ADMIN` vẫn có thể theo dõi và ghi nhận hoàn tiền cho từng vé. |
| Tăng trưởng dữ liệu | Lịch sử chuyến xe, vé và nhật ký kiểm toán tích lũy theo thời gian. |
| Môi trường triển khai | Hệ thống phục vụ học tập, trình diễn và đánh giá kiến trúc. Môi trường demo và kiểm tải tuân theo [ràng buộc hạ tầng AC&#8209;03](02-architecture-drivers.md#24-ràng-buộc-kiến-trúc-architecture-constraints). |

### 1.4.2. Phạm vi hệ thống (System Scope)

| Nhóm nghiệp vụ | Trong phạm vi Phase 2 (In Scope) | Ngoài phạm vi Phase 2 (Out of Scope) |
|---|---|---|
| Quản lý tài khoản | Đăng ký, xác minh email, đăng nhập, quản lý phiên, cập nhật hồ sơ, khôi phục tài khoản và xác thực hai yếu tố cho `ADMIN` | Vai trò `STAFF`, tài khoản riêng cho từng nhà xe và API quản trị để liệt kê, đổi vai trò hoặc bật/tắt tài khoản |
| Quản lý danh mục | Quản lý nhà xe, địa điểm, phương tiện và tuyến xe | Xóa vĩnh viễn bản ghi danh mục qua giao diện hoặc API quản trị, đồng bộ danh mục với hệ thống nhà xe |
| Quản lý chuyến xe | Lập lịch, cập nhật trạng thái và hủy chuyến | Theo dõi vị trí xe theo thời gian thực, xóa vĩnh viễn chuyến qua giao diện hoặc API quản trị |
| Đặt vé | Tra cứu chuyến, giữ chỗ, xác nhận vé, xem lịch sử, hủy vé và trả ghế khi hết hạn giữ chỗ | Chọn ghế trên sơ đồ, đồng bộ ghế với quầy vé, khuyến mãi và đánh giá nhà xe |
| Thanh toán và hoàn tiền | Chốt giá khi giữ chỗ, theo dõi và ghi nhận hoàn tiền thủ công | Thanh toán trực tuyến, hoàn tiền tự động và đối soát giao dịch thanh toán |
| Quản trị và báo cáo | Tra cứu vé, xem thống kê tổng quan và tra cứu nhật ký kiểm toán | Phân tích nâng cao và dự báo nhu cầu |
| Kênh tương tác | Website và email | Ứng dụng di động riêng, trò chuyện và thông báo theo thời gian thực |

---

**Đọc tiếp**

- [Mục lục tài liệu](README.md#từ-bài-toán-đến-quyết-định-kiến-trúc)
- [Chương 02 · Đặc tính kiến trúc và tiêu chí nghiệm thu](02-architecture-drivers.md)
- [Chương 03 · Trách nhiệm của từng thành phần](03-system-architecture.md#321-thành-phần-logic-logical-components)
- [Chương 08 · Kiểm chứng các yêu cầu](08-verification-and-validation.md#truy-vết-yêu-cầu-đến-dữ-liệu)
