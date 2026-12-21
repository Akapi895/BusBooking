# 3. Kiến trúc hệ thống (System Architecture)

- [3.1. Tổng quan kiến trúc](#31-tổng-quan-kiến-trúc-architecture-overview)
- [3.2. Kiến trúc logic](#32-kiến-trúc-logic-logical-architecture)
- [3.3. Kiến trúc module](#33-kiến-trúc-module-module-architecture)
- [3.4. Kiến trúc khi thực thi](#34-kiến-trúc-khi-thực-thi-runtime-architecture)
- [3.5. Kiến trúc vật lý](#35-kiến-trúc-vật-lý-physical-architecture)

## 3.1. Tổng quan kiến trúc (Architecture Overview)

### 3.1.1. Bối cảnh hệ thống (System Context)

```mermaid
flowchart LR
    G["GUEST"] -->|Tra cứu, đăng ký| B["BusBooking"]
    U["USER"] -->|Đặt và quản lý vé| B
    A["ADMIN"] -->|Quản trị, đối soát| B
    B -->|OTP và thông báo| M["Dịch vụ SMTP"]
    A -->|Hoàn tiền thủ công| R["Quy trình hoàn tiền bên ngoài"]
    R -.->|Kết quả để ADMIN ghi nhận| A
```

- [Phạm vi và luồng nghiệp vụ](01-overview-and-requirements.md#135-luồng-nghiệp-vụ-business-workflows)
- [Sơ đồ use case](diagrams/use-case/)

### 3.1.2. Kiểu kiến trúc (Architecture Style)

BusBooking Phase 2 sử dụng **Modular Monolith**. Một ứng dụng Spring Boot triển khai 27 thành phần logic trong 9 module. Module `reservation` quản lý chuyến, ghế và vé để việc cấp ghế và tạo vé cùng thành công hoặc cùng hoàn tác.

| Đặc tính | Quyết định kiến trúc | Đánh đổi |
|---|---|---|
| Data integrity | Cập nhật tồn ghế và tạo vé trong một giao dịch PostgreSQL | Các yêu cầu cùng chuyến có thể phải chờ khóa |
| Responsiveness | Giới hạn số yêu cầu trước khi mở giao dịch giữ chỗ | Khi quá tải, một số yêu cầu phải thử lại |
| Scalability | Chạy nhiều bản sao backend dùng chung PostgreSQL | Các bản sao vẫn tranh chấp khi ghi vào cùng một chuyến |
| Modularity | Chỉ cho phép truy cập qua hợp đồng công khai của module | Thay đổi hợp đồng cần phối hợp với các module sử dụng |
| Security | Kiểm tra vai trò tại biên HTTP và quyền sở hữu tại module nghiệp vụ | Cần duy trì nhất quán danh tính qua cả hai lớp |
| Fault tolerance | Lưu tác vụ gửi thư cùng giao dịch nghiệp vụ, gửi sau khi commit | Email có thể đến muộn khi SMTP gián đoạn |
| Simplicity | Đóng gói chín module trong một JAR | Mọi module cùng phát hành và mở rộng theo backend |

- [Thứ tự ưu tiên các đặc tính](02-architecture-drivers.md#224-thứ-tự-ưu-tiên-characteristics-prioritization)
- [ADR-001 — Lựa chọn Modular Monolith](adr/ADR-001-adopt-modular-monolith.md)

## 3.2. Kiến trúc logic (Logical Architecture)

- [27 thành phần](#321-thành-phần-logic-logical-components)
- [26 FR](#26-yêu-cầu-chức-năng)
- [20 BR](#20-quy-tắc-nghiệp-vụ)
- [Quan hệ phụ thuộc](#323-quan-hệ-phụ-thuộc-component-dependencies)

### 3.2.1. Thành phần logic (Logical Components)

- **LC** — Mã thành phần logic, đánh số liên tục theo 8 nhóm nghiệp vụ.
- **ASR** — Số hiệu [yêu cầu kiến trúc chi phối](02-architecture-drivers.md#25-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements). Mã `02` tương ứng `ASR-02`. AC-06 áp dụng cho toàn bộ backend.

| Mã | Logical Component | Nhóm nghiệp vụ | Trách nhiệm | ASR |
|---|---|---|---|---|
| LC-01 | Account Registration | Identity & Access | Chuẩn hóa email, tạo USER chưa xác minh nếu email mới và trả thông báo chung. | 04, 06 |
| LC-02 | Account Verification | Identity & Access | Cấp, cấp lại và kiểm tra OTP xác minh email. Vô hiệu hóa mã cũ khi cấp lại. | 04, 06 |
| LC-03 | Account Profile | Identity & Access | Cho phép chủ tài khoản xem và sửa các trường hồ sơ được phép. | 04, 08 |
| LC-04 | Authentication | Identity & Access | Kiểm tra thông tin đăng nhập và TOTP, giới hạn lượt thử và xử lý đổi mật khẩu. | 03, 04 |
| LC-05 | Authenticator Enrollment | Identity & Access | Thiết lập, thay và khôi phục TOTP của ADMIN theo quy trình cấp quyền. | 04, 08 |
| LC-06 | Authorization | Identity & Access | Kiểm tra vai trò và điều kiện 2FA. Các thao tác trên vé kiểm tra thêm quyền sở hữu. | 04, 07 |
| LC-07 | Session Management | Identity & Access | Cấp, xoay vòng và thu hồi phiên trên các instance API. | 04, 05 |
| LC-08 | Password Recovery | Identity & Access | Yêu cầu và kiểm tra OTP đặt lại mật khẩu, đổi mật khẩu và thu hồi phiên cũ. | 04, 06 |
| LC-09 | Location Lookup | Search & Discovery | Tra cứu công khai điểm đi và điểm đến theo từ khóa. | 03 |
| LC-10 | Trip Discovery | Search & Discovery | Tìm, lọc, phân trang và xem chi tiết chuyến. Số ghế hiển thị chỉ để tham khảo. | 03, 05 |
| LC-11 | Fleet Administration | Catalogue | Quản lý nhà xe, xe và sức chứa. Kiểm tra các chuyến đang sử dụng xe. | 01, 04, 07 |
| LC-12 | Route Network Administration | Catalogue | Quản lý địa điểm và tuyến. Bảo vệ hành trình đã được tham chiếu. | 04, 07 |
| LC-13 | Trip Scheduling | Trip Operations | Lập và sửa lịch, tránh trùng xe và bảo vệ các cam kết với vé đã nhận. | 01, 04, 07 |
| LC-14 | Trip Cancellation | Trip Operations | Hủy chuyến, hủy vé đang giữ, chuyển vé đã xác nhận sang chờ hoàn tiền, trả ghế và xếp thư. | 01, 05, 06 |
| LC-15 | Trip Lifecycle | Trip Operations | Chuyển trạng thái chuyến theo giờ khởi hành và giờ đến, cho phép chạy bù. | 01, 05 |
| LC-16 | Booking Admission Control | Booking | Giới hạn số yêu cầu giữ chỗ đồng thời và thời gian chờ trước giao dịch. | 02, 05 |
| LC-17 | Seat Inventory | Booking | Kiểm tra sức chứa và hạn mức, bảo toàn tồn ghế khi cấp hoặc trả. | 01, 02, 05 |
| LC-18 | Booking Hold Lifecycle | Booking | Giữ chỗ, chốt giá và điều kiện hủy, chống đặt trùng, xác nhận hoặc thu hồi chỗ hết hạn. | 01, 02, 03, 05, 07 |
| LC-19 | Personal Booking Inquiry | Booking | Trả lịch sử và chi tiết vé của USER đang truy cập, gồm cả vé vừa đặt. | 03, 04, 08 |
| LC-20 | Administrative Booking Inquiry | Booking | Cho ADMIN tra cứu toàn hệ thống theo tài khoản, chuyến, trạng thái và xem chi tiết. | 04, 08 |
| LC-21 | Booking Cancellation | Booking | Hủy từng vé theo quyền và chính sách áp dụng cho vé đó, trả ghế đúng một lần. | 01, 03, 04, 07 |
| LC-22 | Refund Tracking | Booking | Ghi nhận kết quả hoàn tiền bên ngoài theo xác nhận của ADMIN. | 01, 04, 05, 08 |
| LC-23 | OTP Email Delivery | Notification | Gửi mã xác minh email và đặt lại mật khẩu còn hiệu lực. Bỏ qua mã hết hạn hoặc bị thay thế. | 04, 05, 06, 07 |
| LC-24 | Event Email Delivery | Notification | Gửi thông báo đăng ký và hủy chuyến. Thử lại và hỗ trợ gửi bù thư hủy chuyến. | 05, 06, 07 |
| LC-25 | Audit Logging | Audit | Ghi sự kiện nhạy cảm, bảo vệ dữ liệu và áp dụng thời hạn lưu nhật ký. | 04, 05, 07, 08 |
| LC-26 | Audit Inquiry | Audit | Cho ADMIN lọc, phân trang và tra cứu sự kiện theo khoảng thời gian. | 03, 04, 08 |
| LC-27 | Dashboard Reporting | Reporting | Tổng hợp số liệu danh mục, chuyến và vé theo trạng thái cho ADMIN. | 03, 04, 07, 08 |

### 3.2.2. Ánh xạ yêu cầu (Requirements Mapping)

- **LC chủ trì** chịu trách nhiệm về kết quả của yêu cầu.
- **LC phối hợp** cung cấp dữ liệu hoặc thực hiện một phần nghiệp vụ.

#### [26 yêu cầu chức năng](01-overview-and-requirements.md#132-yêu-cầu-chức-năng-functional-requirements)

| Mã | Nội dung | LC chủ trì | LC phối hợp |
|---|---|---|---|
| FR-01 | Đăng ký tài khoản | LC-01 | LC-02, LC-04, LC-23, LC-24 |
| FR-02 | Xác minh email bằng OTP | LC-02 | — |
| FR-03 | Gửi lại OTP | LC-02 | LC-23 |
| FR-04 | Đăng nhập và duy trì phiên | LC-04, LC-07 | LC-02, LC-25 |
| FR-05 | Đăng xuất | LC-07 | LC-25 |
| FR-06 | Quên và đặt lại mật khẩu | LC-08 | LC-04, LC-07, LC-23, LC-25 |
| FR-07 | Xem/cập nhật hồ sơ | LC-03 | LC-06 |
| FR-08 | Đổi mật khẩu | LC-04 | LC-07, LC-25 |
| FR-09 | Kiểm soát truy cập | LC-06 | LC-04, LC-07, LC-18, LC-19, LC-20, LC-21 |
| FR-10 | Xác thực hai yếu tố cho ADMIN | LC-05, LC-04 | LC-06, LC-07, LC-25 |
| FR-11 | Tra cứu địa điểm công khai | LC-09 | LC-12 |
| FR-12 | Tìm kiếm chuyến xe | LC-10 | LC-11, LC-12, LC-13, LC-15, LC-17 |
| FR-13 | Xem chi tiết chuyến | LC-10 | LC-11, LC-12, LC-13, LC-15, LC-17 |
| FR-14 | Giữ chỗ | LC-18 | LC-13, LC-16, LC-17 |
| FR-15 | Kiểm tra khả năng đặt vé | LC-17 | LC-13, LC-15, LC-16, LC-18 |
| FR-16 | Xác nhận vé | LC-18 | LC-06, LC-13, LC-15, LC-17 |
| FR-17 | Xem vé | LC-19, LC-20 | LC-06, LC-10, LC-11, LC-12, LC-13 |
| FR-18 | Hủy vé | LC-21 | LC-06, LC-13, LC-15, LC-17, LC-25 |
| FR-19 | Quản lý nhà xe | LC-11 | LC-13, LC-25 |
| FR-20 | Quản lý địa điểm | LC-12 | — |
| FR-21 | Quản lý phương tiện | LC-11 | LC-13, LC-25 |
| FR-22 | Quản lý tuyến đường | LC-12 | LC-13, LC-25 |
| FR-23 | Quản lý chuyến xe | LC-13, LC-14, LC-15 | LC-11, LC-12, LC-17, LC-22, LC-24, LC-25 |
| FR-24 | Tra cứu vé toàn hệ thống và ghi nhận hoàn tiền | LC-20, LC-22 | LC-06, LC-18, LC-21, LC-25 |
| FR-25 | Tra cứu nhật ký kiểm toán | LC-26 | LC-06, LC-25 |
| FR-26 | Xem tổng quan quản trị (Dashboard) | LC-27 | LC-11, LC-12, LC-13, LC-18 |

#### [20 quy tắc nghiệp vụ](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules)

| Mã | Nội dung | LC chủ trì | LC phối hợp |
|---|---|---|---|
| BR-01 | Email và mật khẩu | LC-01, LC-04 | LC-08 |
| BR-02 | Điều kiện đăng nhập | LC-04 | LC-02 |
| BR-03 | Vòng đời OTP | LC-02, LC-08 | LC-23 |
| BR-04 | Phiên hợp lệ và quyền | LC-06, LC-07 | LC-01, LC-03, LC-04, LC-05 |
| BR-05 | Chủ vé và quyền ADMIN | LC-06 | LC-04, LC-05, LC-18, LC-19, LC-20, LC-21, LC-22, LC-26, LC-27 |
| BR-06 | Tham chiếu danh mục | LC-11, LC-12 | LC-13 |
| BR-07 | Tuyến hợp lệ và duy nhất | LC-12 | — |
| BR-08 | Sức chứa và dữ liệu chuyến | LC-11, LC-13 | LC-17 |
| BR-09 | Điều kiện giữ chỗ | LC-17 | LC-13, LC-15, LC-18 |
| BR-10 | Toàn vẹn tồn ghế | LC-17, LC-18 | LC-13, LC-14, LC-21 |
| BR-11 | Chốt giá | LC-18 | LC-13 |
| BR-12 | Điều kiện hủy từng vé | LC-21 | LC-06, LC-13, LC-15, LC-17 |
| BR-13 | Hủy chuyến và hoàn tiền | LC-14, LC-22 | LC-17, LC-24, LC-25 |
| BR-14 | Giữ bản ghi nghiệp vụ | LC-11, LC-12, LC-13, LC-14 | — |
| BR-15 | Ghi nhật ký nhạy cảm | LC-25 | LC-04, LC-05, LC-06, LC-07, LC-08, LC-11, LC-12, LC-13, LC-14, LC-21, LC-22 |
| BR-16 | Chống đặt trùng | LC-18 | LC-17 |
| BR-17 | Lịch và đổi xe | LC-13 | LC-11, LC-12, LC-14, LC-17 |
| BR-18 | Hạn giữ chỗ | LC-18 | LC-17 |
| BR-19 | Thu hồi phiên | LC-07 | LC-04, LC-08 |
| BR-20 | Giờ Việt Nam | LC-13, LC-18 | LC-10, LC-14, LC-15, LC-17, LC-19, LC-20, LC-21 |

[Kiểm chứng trên dữ liệu](08-verification-and-validation.md#truy-vết-yêu-cầu-đến-dữ-liệu)

### 3.2.3. Quan hệ phụ thuộc (Component Dependencies)

| Thành phần | Phụ thuộc nghiệp vụ chính | Kết quả cần có |
|---|---|---|
| Tìm chuyến (LC-10) | LC-11, LC-12, LC-13, LC-15, LC-17 | Thông tin tuyến, xe, lịch, trạng thái và số ghế tham khảo |
| Lập lịch (LC-13) | LC-11, LC-12 | Xe và tuyến hợp lệ |
| Giữ chỗ (LC-18) | LC-16, LC-17 | Yêu cầu được tiếp nhận và cấp đủ số ghế |
| Hủy vé (LC-21) | LC-18, LC-17 | Kiểm tra điều kiện hủy đã chốt và trả ghế đúng một lần |
| Hủy chuyến (LC-14) | LC-17, LC-18, LC-22, LC-24, LC-25 | Cập nhật vé, trả ghế, theo dõi hoàn tiền, thông báo và ghi nhật ký |
| Báo cáo (LC-27) | LC-11, LC-12, LC-13, LC-18 | Tổng số bản ghi danh mục và thống kê chuyến, vé theo trạng thái |

## 3.3. Kiến trúc module (Module Architecture)

### 3.3.1. Phân chia module (Module Decomposition)

**7 module nghiệp vụ** chủ trì 27 thành phần logic. **2 module hỗ trợ** đảm nhận điều phối và cung cấp tiện ích kỹ thuật.

| Module | Logical Components | Cơ sở phân chia |
|---|---|---|
| `identity` | LC-01 – LC-08 | Xác thực, phân quyền và quản lý phiên cùng phụ thuộc vào trạng thái bảo mật của tài khoản. |
| `catalogue` | LC-09, LC-11, LC-12 | Địa điểm, tuyến, nhà xe và phương tiện là dữ liệu dùng chung cho lập lịch và tra cứu. |
| `discovery` | LC-10 | Ghép thông tin chuyến cho tìm kiếm, chi tiết chuyến và lịch sử vé. Tối ưu truy vấn đọc độc lập với thao tác đặt vé. |
| `reservation` | LC-13 – LC-22 | Quản lý lịch chuyến, tồn ghế và vé trong cùng ranh giới giao dịch. |
| `notification` | LC-23, LC-24 | Tách thời gian gửi và thử lại email khỏi giao dịch nghiệp vụ. |
| `audit` | LC-25, LC-26 | Nhật ký có quy tắc ghi, quyền tra cứu và thời hạn lưu riêng. |
| `reporting` | LC-27 | Tổng hợp số liệu quản trị từ các hợp đồng chỉ đọc của danh mục và đặt vé. |
| `workflows` | Phối hợp LC-13, LC-14 | Điều phối quản trị chuyến và kiểm tra việc sử dụng danh mục qua các hợp đồng công khai. |
| `platform` | Dùng chung | Cung cấp quy ước thời gian, mã hóa, phân trang và xử lý lỗi. |

- **LC-13 và LC-14** — `reservation` quyết định lịch, trạng thái chuyến và cách xử lý vé. `workflows` mở giao dịch và phối hợp với các module liên quan. Hai thành phần này chỉ được tính một lần.
- **LC-17** — Trong `reservation`, hai nhóm `trip` và `booking` phối hợp qua `SeatInventory` và `SeatCommitments` trong `internal.inventory`.
- **LC-27** — `reporting` tổng hợp số liệu từ `catalogue` và `reservation` trong một giao dịch chỉ đọc.
- **BR-20** — `platform` cung cấp quy ước giờ Việt Nam cho các thành phần xử lý thời gian.

- [Sơ đồ phân bổ 27 LC](diagrams/logical-components/)
- [Tra cứu lớp triển khai](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping)

### 3.3.2. Ranh giới module (Module Boundaries)

- **Hợp đồng công khai** — Các module công bố giao diện qua `api/` (*named interfaces*).
- **Chi tiết nội bộ** — Mỗi module giữ các lớp triển khai trong `internal/`. Chỉ mã thuộc chính module đó được truy cập.
- **Quyền truy cập** — `identity` xác thực và kiểm tra vai trò. `reservation` kiểm tra quyền sở hữu vé. API quản trị yêu cầu ADMIN đã hoàn tất 2FA.

- [Quy ước khai báo và sử dụng hợp đồng module](06-code-organization.md#63-quy-ước-tổ-chức-mã-nguồn-code-organization-conventions)
- [Ma trận phân quyền](05-api-design.md#ma-trận-quyền-tổng-quát)

### 3.3.3. Phụ thuộc giữa các module (Module Dependencies)

Spring Modulith giới hạn phụ thuộc mã nguồn theo `allowedDependencies` trong từng `package-info.java`. [Sơ đồ kiến trúc](diagrams/system-architecture/) biểu diễn chiều phụ thuộc cho phép.

| Module | Được phép dùng |
|---|---|
| `reservation` | `audit::api`, `platform::api` |
| `reporting` | `reservation::reporting`, `catalogue::read` |
| `catalogue` | `audit::api`, `platform::api` |
| `discovery` | `reservation::read`, `catalogue::read`, `platform::api` |
| `identity` | `notification::api`, `audit::api`, `platform::api` |
| `notification` | `platform::api` |
| `audit` | `platform::api` |
| `workflows` | `reservation::{commands, read, coordination}`, `catalogue::{read, coordination}`, `discovery::api`, `identity::api`, `notification::api`, `audit::api`, `platform::api` |
| `platform` | — |

Hai module hỗ trợ nằm ở hai đầu của đồ thị phụ thuộc. `workflows` gọi API của các module khác và không công bố API Java cho chúng. `platform` cung cấp API dùng chung và không phụ thuộc module nào trong hệ thống.

Nếu chuyển nguyên `AdminTripController` vào `reservation`, việc gọi `TripViews` sẽ tạo vòng `reservation → discovery → reservation`. [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md) giải thích lựa chọn giữ `workflows` riêng và cách kiểm soát phạm vi của module này.

### 3.3.4. Giao tiếp giữa các module (Module Communication)

| Cơ chế | Hợp đồng và cách sử dụng |
|---|---|
| Truy vấn đồng bộ | `discovery` đọc dữ liệu qua `reservation::read` và `catalogue::read`. [ADR-002](adr/ADR-002-compose-trip-read-models.md) |
| Điều phối lệnh | `workflows` lấy thông tin tuyến, xe qua `catalogue::coordination` và gọi `reservation::commands` trong cùng giao dịch. |
| Đảo chiều phụ thuộc | `catalogue` định nghĩa `CatalogueUsageGuard`. `workflows` hiện thực giao diện này và hỏi `reservation` về chuyến đang sử dụng danh mục. [ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md) |
| Gửi thư bất đồng bộ | `identity` hoặc `workflows` gọi `notification::api` để lưu tác vụ. Tiến trình gửi thư xử lý sau khi giao dịch hoàn tất. [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |

### 3.3.5. Quyền sở hữu dữ liệu (Data Ownership)

| Module sở hữu | Dữ liệu được quản lý |
|---|---|
| `reservation` | Chuyến, tồn ghế, vé và khóa chống đặt trùng |
| `catalogue` | Địa điểm, nhà xe, tuyến, phương tiện và phiên bản danh mục |
| `identity` | Tài khoản, vai trò, thông tin xác minh và phiên |
| `notification` | Tác vụ gửi thư |
| `audit` | Nhật ký kiểm toán |

- Mỗi module chỉ truy vấn trực tiếp các bảng mình sở hữu. Các module khác tham chiếu bằng ID và lấy dữ liệu qua hợp đồng.
- `discovery`, `reporting`, `workflows` và `platform` không sở hữu bảng riêng.
- `reservation` chốt sức chứa khi gán xe cho chuyến. Thay đổi danh mục về sau không tự sửa sức chứa đã chốt. [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md)

- [Ánh xạ bảng và module](04-database-design.md#41-tổng-quan)
- [ERD](diagrams/erd/)

## 3.4. Kiến trúc khi thực thi (Runtime Architecture)

### 3.4.1. Tương tác giữa các thành phần (Component Interactions)

| Luồng | Tương tác chính | Điều kiện cần bảo đảm |
|---|---|---|
| Đăng ký và khôi phục mật khẩu | `identity` tạo yêu cầu xác minh, `notification` nhận tác vụ gửi OTP | Chỉ gửi mã còn hiệu lực |
| Đăng nhập | LC-04 kiểm tra mật khẩu trước khi khóa tài khoản. LC-07 cấp phiên sau khi kiểm tra lại trạng thái tài khoản và TOTP nếu áp dụng. Lần sai TOTP được ghi trước khi từ chối; sai 5 lần liên tiếp thì khóa TOTP 1 giờ | Giới hạn thời gian giữ kết nối trong lúc xử lý BCrypt. [ADR-009](adr/ADR-009-use-two-phase-authentication.md) |
| Tìm chuyến | LC-10 ghép dữ liệu chuyến với bản sao danh mục trên từng instance | Giá, trạng thái và số ghế lấy từ PostgreSQL. [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md) |
| Lịch sử vé | LC-19 lấy một trang vé của USER. Discovery ghép thông tin chuyến theo lô qua `BookingTripViews` | Giữ thứ tự vé, kể cả chuyến đã hủy hoặc đã kết thúc. [ADR-002](adr/ADR-002-compose-trip-read-models.md) |
| Lập lịch | LC-13 kiểm tra tuyến, xe và lịch đã sử dụng trước khi ghi chuyến | Bảo toàn cam kết với vé đã nhận |
| Báo cáo | LC-27 trong `reporting` lấy số liệu tổng hợp từ `catalogue` và `reservation` | Mỗi module tự đếm trên dữ liệu mình sở hữu |

#### Giữ chỗ và xử lý yêu cầu gửi lại

```mermaid
sequenceDiagram
actor U as USER
    participant A as LC-16 Kiểm soát tải
    participant B as LC-18 Giữ chỗ
    participant S as LC-17 Tồn ghế
    participant D as PostgreSQL
    U->>A: Yêu cầu đã qua phân quyền
    alt Hàng đợi đầy hoặc hết thời gian chờ
        A-->>U: Từ chối trước giao dịch
    else Được tiếp nhận
        A->>B: Xử lý yêu cầu giữ chỗ
        B->>D: Mở giao dịch, kiểm tra khóa nếu có
        alt Khóa đã dùng, cùng tài khoản và nội dung
            B-->>U: Trả vé đã tạo
        else Khóa đã dùng, cùng tài khoản nhưng khác nội dung
            B-->>U: Từ chối do xung đột khóa
        else Khóa mới hoặc không có khóa
            B->>S: Yêu cầu cấp đủ ghế
            S->>D: Cập nhật chuyến nếu còn bán và đủ ghế
            D-->>S: Kết quả cập nhật
            S-->>B: Kết quả cấp ghế
            alt Cấp đủ ghế, còn giờ bán và trong hạn mức
                B->>D: Ghi vé HELD, liên kết khóa nếu có và commit
                B-->>U: Trả vé và hạn xác nhận
            else Không thỏa điều kiện
                B->>D: Hoàn tác giao dịch
                B-->>U: Từ chối yêu cầu
            end
        end
    end
```

- [Sơ đồ tuần tự API](diagrams/sequence/)
- [Đường đi trong mã nguồn](06-code-organization.md#65-luồng-thực-thi-execution-flow)
- [Hợp đồng đặt vé](05-api-design.md#534-booking)

### 3.4.2. Quản lý giao dịch (Transaction Management)

Module chủ trì hoặc `workflows` mở giao dịch. Các hợp đồng ghi dùng `MANDATORY` để tham gia giao dịch hiện có.

| Nghiệp vụ | Module mở giao dịch | Phạm vi ghi |
|---|---|---|
| Giữ chỗ | `reservation` | Trừ ghế, ghi vé, chốt giá và điều kiện hủy, liên kết khóa chống trùng nếu có |
| Xác nhận | `reservation` | Chuyển `HELD` sang `CONFIRMED`, xóa hạn giữ và giữ nguyên số ghế trống |
| Hủy hoặc hết hạn giữ chỗ | `reservation` | Chuyển trạng thái vé, trả ghế một lần, ghi nhật ký khi ADMIN hủy |
| Ghi nhận hoàn tiền | `reservation` | Chuyển `REFUND_PENDING` sang `REFUNDED` và ghi nhật ký |
| Tạo, sửa hoặc hủy chuyến | `workflows` | Cập nhật chuyến và nhật ký. Khi hủy, xử lý cả vé, ghế và yêu cầu gửi thư |
| Thay đổi danh mục | `catalogue` | Kiểm tra dữ liệu đang được sử dụng trước khi cập nhật và ghi nhật ký |
| Đăng ký, cấp lại OTP hoặc quên mật khẩu | `identity` | Lưu yêu cầu xác minh và tác vụ gửi thư tương ứng |
| Đổi hoặc đặt lại mật khẩu | `identity` | Cập nhật mật khẩu, thu hồi phiên và ghi nhật ký |
| Làm mới phiên | `identity` | Khóa tài khoản, xoay refresh token và xử lý việc dùng lại token theo [ADR-011](adr/ADR-011-secure-browser-sessions.md). Từ chối phiên `ADMIN` đã quá 30 phút không làm mới |

**Ngoại lệ kiểm toán** — `audit` có thể ghi riêng kết quả bị từ chối qua `recordOutcome` khi không có đồng bộ giao dịch hoặc trong `afterCompletion`. [ADR-006](adr/ADR-006-isolate-audit-schema.md#khi-nào-sự-kiện-được-lưu)

### 3.4.3. Kiểm soát đồng thời (Concurrency Control)

| Thao tác | Thứ tự khóa hoặc cơ chế phối hợp |
|---|---|
| Giữ chỗ | Khóa chống trùng theo tài khoản nếu có → cập nhật chuyến → kiểm tra lại điều kiện và lưu vé |
| Xác nhận, hủy vé hoặc hủy chuyến | Khóa chuyến trước vé. Từ chối xác nhận quá hạn kể cả khi tác vụ thu hồi chưa chạy |
| Thu hồi chỗ hết hạn | `SKIP LOCKED` bỏ qua chuyến đang bận để xử lý ở lượt sau |
| Tạo hoặc sửa chuyến | Tạo theo thứ tự tuyến → xe → chuyến. Sửa theo thứ tự chuyến → tuyến → xe |
| Xác minh OTP | Khóa tài khoản trước yêu cầu xác minh. Ghi nhận cả lần nhập sai |
| Xử lý email | Worker nhận tác vụ bằng `SKIP LOCKED`, kiểm tra lại trạng thái tác vụ, lease và hạn OTP ngay trước khi truyền nội dung. Thư hủy chuyến mất phản hồi sau khi truyền nội dung được giữ để đối soát. SMTP chạy ngoài giao dịch. [ADR-005](adr/ADR-005-use-transactional-email-outbox.md) |

#### Hai nhóm cùng đặt ghế cuối

1. Hai nhóm cùng thấy 3 ghế trống khi [tìm chuyến](01-overview-and-requirements.md#bf-02-tìm-kiếm-chuyến-xe). Mỗi nhóm yêu cầu 2 ghế.
2. LC-16 kiểm soát số yêu cầu trên từng JVM trước khi mở giao dịch. Các bản sao backend cùng cập nhật một dòng chuyến trong PostgreSQL.
3. LC-17 dùng `UPDATE … RETURNING` có điều kiện. Sau khi nhóm đầu giữ thành công, chỉ còn 1 ghế. Nếu chưa có ghế được trả, yêu cầu 2 ghế còn lại bị từ chối toàn bộ.
4. Nếu mất phản hồi, nhóm đã giữ chỗ gửi lại cùng khóa và nội dung để nhận vé gốc theo BR-16. [ADR-004](adr/ADR-004-manage-seat-inventory-and-booking-lifecycle.md)

### 3.4.4. Xử lý lỗi khi thực thi (Failure Handling)

#### Hủy chuyến khi dịch vụ email gián đoạn

| Thời điểm | Trách nhiệm | Kết quả |
|---|---|---|
| Trong giao dịch | LC-14 điều phối `reservation` hủy chuyến và trả ghế | Vé `HELD` chuyển sang `CANCELLED`, vé `CONFIRMED` chuyển sang `REFUND_PENDING` |
| Trong giao dịch | LC-25 ghi `trip.cancelled`. `workflows` lấy thông tin tuyến và email chủ vé chờ hoàn tiền | LC-24 lưu tác vụ `TRIP_CANCELLED` cho từng vé đủ thông tin |
| Thiếu tuyến hoặc email | Ghi `trip.cancellation_notice` để đối soát thủ công | Vé vẫn ở trạng thái `REFUND_PENDING` |
| Sau commit | `notification` gửi thư qua SMTP và thử lại khi lỗi | Kết quả hủy chuyến đã được lưu. Thư thất bại kéo dài được [xử lý thủ công](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến) |
| Sau khi hoàn tiền bên ngoài | ADMIN ghi nhận kết quả qua LC-22 | Vé chuyển sang `REFUNDED` |

#### Phạm vi ảnh hưởng của lỗi

| Sự cố | Phản ứng của hệ thống | Phạm vi ảnh hưởng |
|---|---|---|
| Hàng đợi giữ chỗ đầy hoặc quá hạn chờ khóa | Trả HTTP `503` kèm `Retry-After` | Yêu cầu đang chờ bị từ chối. [Hợp đồng lỗi](05-api-design.md#54-phân-quyền-bảo-mật-và-xử-lý-lỗi) |
| Redis gián đoạn khi bật bộ đếm chung | Tạm từ chối yêu cầu cần kiểm tra hạn mức | Các thao tác xác thực dùng Redis |
| SMTP gián đoạn | Tiến trình gửi thư thử lại theo chính sách từng loại thư | LC-23 và LC-24 dùng chung hàng đợi. Bộ lập lịch gửi thư chạy riêng, vẫn dùng chung JVM và pool kết nối PostgreSQL với các tác vụ khác |

## 3.5. Kiến trúc vật lý (Physical Architecture)

### 3.5.1. Cấu trúc triển khai (Deployment Topology)

```mermaid
flowchart LR
    C["Trình duyệt"] --> F["Frontend tĩnh và proxy /api"]
    F --> B["Backend Spring Boot (1..N bản sao)"]
    B -->|JDBC| P[("PostgreSQL")]
    B -->|SMTP| M["Dịch vụ email"]
    B -.->|Giới hạn tần suất dùng chung| R[("Redis tùy chọn")]
```

- **Đơn vị triển khai** — Frontend tĩnh và backend có thể phát hành riêng. Chín module backend được đóng gói cùng một JAR.
- **Mở rộng** — Tăng số bản sao của toàn bộ backend. Mỗi bản sao chạy đủ chín module và kết nối cùng cơ sở dữ liệu.
- **Định tuyến** — Nginx chuyển tiếp `/api/` trong Compose. Render Static Site dùng quy tắc viết lại đường dẫn tương ứng.

- [Sơ đồ triển khai theo môi trường](diagrams/deployment/)
- [Cấu hình và vận hành](07-deployment-and-operations.md)

### 3.5.2. Phân bố dữ liệu (Data Topology)

| Nơi lưu | Phạm vi | Hệ quả |
|---|---|---|
| PostgreSQL, schema `public` | Dữ liệu nghiệp vụ và hàng đợi email dùng chung | Mọi bản sao backend cùng kiểm tra và cấp ghế trên dữ liệu gốc |
| PostgreSQL, schema `audit` | Nhật ký kiểm toán trong cùng cơ sở dữ liệu | Có thể ghi cùng giao dịch nghiệp vụ. Sự cố cơ sở dữ liệu ảnh hưởng cả hai schema |
| Bộ nhớ JVM | Bản sao danh mục và bộ đếm xác thực cục bộ | Instance ghi vô hiệu hóa cache sau commit. Các instance khác kiểm tra phiên bản PostgreSQL khi đọc, mặc định mỗi giây một lần. [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md) |
| Redis tùy chọn | Bộ đếm giới hạn tần suất xác thực dùng chung | Hạn mức được chia sẻ giữa các bản sao khi bật Redis |

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 04 · Thiết kế cơ sở dữ liệu](04-database-design.md)
