# 3. Kiến trúc hệ thống (System Architecture)

- [3.1. Tổng quan kiến trúc](#31-tổng-quan-kiến-trúc-architecture-overview)
- [3.2. Kiến trúc logic](#32-kiến-trúc-logic-logical-architecture)
- [3.3. Kiến trúc module](#33-kiến-trúc-module-module-architecture)
- [3.4. Kiến trúc khi thực thi](#34-kiến-trúc-khi-thực-thi-runtime-architecture)
- [3.5. Kiến trúc vật lý](#35-kiến-trúc-vật-lý-physical-architecture)

## 3.1. Tổng quan kiến trúc (Architecture Overview)

BusBooking Phase 2 dùng **Modular Monolith**. Một ứng dụng Spring Boot chứa 9 module phân chia theo trách nhiệm nghiệp vụ và kỹ thuật. Các module gọi nhau trực tiếp trong JVM và [triển khai cùng nhau](02-architecture-drivers.md#25-đánh-đổi-kiến-trúc-architecture-trade-offs).

**[Bối cảnh hệ thống](01-overview-and-requirements.md#12-tác-nhân-actors) (System Context)**

```mermaid
flowchart LR
    G["GUEST"] -->|Tra cứu, đăng ký| B["BusBooking"]
    U["USER"] -->|Đặt và quản lý vé| B
    A["ADMIN"] -->|Quản trị, ghi nhận hoàn tiền| B
    B -->|OTP và thông báo| M["Dịch vụ SMTP"]
    A -->|Hoàn tiền thủ công| R["Quy trình bên ngoài"]
    R -.->|Kết quả hoàn tiền| A
```

[Ba động lực thiết kế](02-architecture-drivers.md#21-ba-động-lực-thiết-kế-design-drivers) chi phối cách tổ chức backend.

| Động lực | Cách xử lý trong Phase 2 |
|---|---|
| Hotspot Booking | `reservation` quản lý chuyến, tồn ghế và vé để việc trừ ghế và tạo vé cùng thành công hoặc cùng hoàn tác. |
| Peak Load Handling | `discovery` ghép dữ liệu theo lô. `reservation` giới hạn số yêu cầu giữ chỗ đồng thời trước khi mở giao dịch. |
| Architecture Evolution | Các module chỉ phụ thuộc vào hợp đồng công khai của nhau. `workflows` điều phối các nghiệp vụ cần nhiều module. |

## 3.2. Kiến trúc logic (Logical Architecture)

### 3.2.1. Thành phần logic (Logical Components)

Bảng dưới đây nhóm 27 thành phần logic (LC) theo 8 nhóm nghiệp vụ. [Sơ đồ phân bổ LC](diagrams/logical-components/) cho thấy 9 module hiện thực các trách nhiệm này. Ví dụ, `reservation` đảm nhận cả quản lý chuyến (Trip Operations) và đặt vé (Booking).

Cột [ASR](02-architecture-drivers.md#24-yêu-cầu-có-ý-nghĩa-kiến-trúc-architecturally-significant-requirements) ghi số hiệu yêu cầu kiến trúc, ví dụ `02` là `ASR-02`.

| Mã | Thành phần logic | Nhóm nghiệp vụ | Trách nhiệm | ASR |
|---|---|---|---|---|
| LC-01 | Account Registration | Identity & Access | Tạo tài khoản USER chưa xác minh. | 04, 06 |
| LC-02 | Account Verification | Identity & Access | Cấp và kiểm tra OTP xác minh email. | 04, 06 |
| LC-03 | Account Profile | Identity & Access | Cho chủ tài khoản xem và sửa hồ sơ. | 04, 08 |
| LC-04 | Authentication | Identity & Access | Kiểm tra mật khẩu, TOTP và giới hạn lượt thử. | 03, 04 |
| LC-05 | Authenticator Enrollment | Identity & Access | Thiết lập, thay hoặc khôi phục TOTP cho ADMIN. | 04, 08 |
| LC-06 | Authorization | Identity & Access | Kiểm tra vai trò và điều kiện 2FA khi truy cập API. | 04, 07 |
| LC-07 | Session Management | Identity & Access | Cấp, xoay vòng và thu hồi phiên. | 04, 05 |
| LC-08 | Password Recovery | Identity & Access | Đặt lại mật khẩu bằng OTP và thu hồi phiên cũ. | 04, 06 |
| LC-09 | Location Lookup | Search & Discovery | Tra cứu điểm đi và điểm đến. | 03 |
| LC-10 | Trip Discovery | Search & Discovery | Tìm, lọc, phân trang và xem chi tiết chuyến. | 03, 05 |
| LC-11 | Fleet Administration | Catalogue | Quản lý nhà xe, phương tiện và sức chứa. | 01, 04, 07 |
| LC-12 | Route Network Administration | Catalogue | Quản lý địa điểm và tuyến. | 04, 07 |
| LC-13 | Trip Scheduling | Trip Operations | Lập và sửa lịch, ngăn trùng xe. | 01, 04, 07 |
| LC-14 | Trip Cancellation | Trip Operations | Hủy chuyến, xử lý vé, trả ghế và yêu cầu gửi thư. | 01, 05, 06 |
| LC-15 | Trip Lifecycle | Trip Operations | Cập nhật trạng thái chuyến theo lịch. | 01, 05 |
| LC-16 | Booking Admission Control | Booking | Giới hạn yêu cầu giữ chỗ, xác nhận và hủy vé đồng thời. | 02, 05 |
| LC-17 | Seat Inventory | Booking | Kiểm tra hạn mức, cấp và trả ghế. | 01, 02, 05 |
| LC-18 | Booking Hold Lifecycle | Booking | Giữ chỗ, chốt giá và điều kiện hủy, chống trùng, xác nhận và thu hồi chỗ hết hạn. | 01, 02, 03, 05, 07 |
| LC-19 | Personal Booking Inquiry | Booking | Tra cứu lịch sử và chi tiết vé cá nhân. | 03, 04, 08 |
| LC-20 | Administrative Booking Inquiry | Booking | Tra cứu vé toàn hệ thống cho ADMIN. | 04, 08 |
| LC-21 | Booking Cancellation | Booking | Hủy vé theo chính sách đã chốt và trả ghế một lần. | 01, 03, 04, 07 |
| LC-22 | Refund Tracking | Booking | Ghi nhận kết quả hoàn tiền thủ công. | 01, 04, 05, 08 |
| LC-23 | OTP Email Delivery | Notification | Gửi OTP xác minh email hoặc đặt lại mật khẩu còn hiệu lực. | 04, 05, 06, 07 |
| LC-24 | Event Email Delivery | Notification | Gửi thư báo đăng ký trùng email, thông báo hủy chuyến và cảnh báo bảo mật (`SECURITY_ALERT`) về mật khẩu hoặc TOTP. | 05, 06, 07 |
| LC-25 | Audit Logging | Audit | Ghi sự kiện và quản lý thời hạn lưu nhật ký. | 04, 05, 07, 08 |
| LC-26 | Audit Inquiry | Audit | Lọc và tra cứu nhật ký theo thời gian. | 03, 04, 08 |
| LC-27 | Dashboard Reporting | Reporting | Tổng hợp số liệu danh mục, chuyến và vé cho ADMIN. | 03, 04, 07, 08 |

### 3.2.2. Ánh xạ yêu cầu (Requirements Mapping)

**LC chủ trì** chịu trách nhiệm về kết quả. **LC phối hợp** hỗ trợ xử lý, kể cả gửi thư và ghi nhật ký. Xem [26 yêu cầu chức năng](01-overview-and-requirements.md#132-yêu-cầu-chức-năng-functional-requirements) và [20 quy tắc nghiệp vụ](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules).

<details>
<summary>26 yêu cầu chức năng (FR)</summary>

| Mã | Nội dung | LC chủ trì | LC phối hợp |
|---|---|---|---|
| FR-01 | Đăng ký tài khoản | LC-01 | LC-02, LC-04, LC-23, LC-24 |
| FR-02 | Xác minh email bằng OTP | LC-02 | — |
| FR-03 | Gửi lại OTP | LC-02 | LC-23 |
| FR-04 | Đăng nhập và duy trì phiên | LC-04, LC-07 | LC-02, LC-25 |
| FR-05 | Đăng xuất | LC-07 | LC-25 |
| FR-06 | Quên và đặt lại mật khẩu | LC-08 | LC-04, LC-07, LC-23, LC-24, LC-25 |
| FR-07 | Xem/cập nhật hồ sơ | LC-03 | LC-06 |
| FR-08 | Đổi mật khẩu | LC-04 | LC-07, LC-24, LC-25 |
| FR-09 | Kiểm soát truy cập | LC-06 | LC-04, LC-07, LC-18, LC-19, LC-20, LC-21 |
| FR-10 | Xác thực hai yếu tố cho ADMIN | LC-05, LC-04 | LC-06, LC-07, LC-24, LC-25 |
| FR-11 | Tra cứu địa điểm công khai | LC-09 | LC-12 |
| FR-12 | Tìm kiếm chuyến xe | LC-10 | LC-11, LC-12, LC-13, LC-15, LC-17 |
| FR-13 | Xem chi tiết chuyến | LC-10 | LC-11, LC-12, LC-13, LC-15, LC-17 |
| FR-14 | Giữ chỗ | LC-18 | LC-13, LC-16, LC-17 |
| FR-15 | Kiểm tra khả năng đặt vé | LC-17 | LC-13, LC-15, LC-16, LC-18 |
| FR-16 | Xác nhận vé | LC-18 | LC-06, LC-13, LC-15, LC-16, LC-17, LC-25 |
| FR-17 | Xem vé | LC-19, LC-20 | LC-06, LC-10, LC-11, LC-12, LC-13 |
| FR-18 | Hủy vé | LC-21 | LC-06, LC-13, LC-15, LC-16, LC-17, LC-25 |
| FR-19 | Quản lý nhà xe | LC-11 | LC-13, LC-25 |
| FR-20 | Quản lý địa điểm | LC-12 | LC-25 |
| FR-21 | Quản lý phương tiện | LC-11 | LC-13, LC-25 |
| FR-22 | Quản lý tuyến đường | LC-12 | LC-13, LC-25 |
| FR-23 | Quản lý chuyến xe | LC-13, LC-14, LC-15 | LC-11, LC-12, LC-17, LC-22, LC-24, LC-25 |
| FR-24 | Tra cứu vé toàn hệ thống và ghi nhận hoàn tiền | LC-20, LC-22 | LC-06, LC-18, LC-21, LC-25 |
| FR-25 | Tra cứu nhật ký kiểm toán | LC-26 | LC-06, LC-25 |
| FR-26 | Xem tổng quan quản trị (Dashboard) | LC-27 | LC-11, LC-12, LC-13, LC-18 |

</details>

<details>
<summary>20 quy tắc nghiệp vụ (BR)</summary>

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

</details>

## 3.3. Kiến trúc module (Module Architecture)

### 3.3.1. Phân chia trách nhiệm

[Bảy module nghiệp vụ](06-code-organization.md#64-ánh-xạ-thành-phần-logic-logical-component-mapping) chủ trì 27 LC. Hai module hỗ trợ là `workflows` và `platform`. Ví dụ, `catalogue::read` là giao diện đọc do `catalogue` công bố.

| Module | LC chủ trì | Trách nhiệm | Hợp đồng được phép dùng |
|---|---|---|---|
| `identity` | LC-01 – LC-08 | Tài khoản, OTP và phiên | `notification::api`, `audit::api`, `platform::api` |
| `catalogue` | LC-09, LC-11, LC-12 | Nhà xe, xe, địa điểm và tuyến | `audit::api`, `platform::api` |
| `discovery` | LC-10 | Ghép dữ liệu tra cứu chuyến | `reservation::read`, `catalogue::read`, `platform::api` |
| `reservation` | LC-13 – LC-22 | Chuyến, tồn ghế và vé | `audit::api`, `platform::api` |
| `notification` | LC-23, LC-24 | Hàng đợi email | `platform::api` |
| `audit` | LC-25, LC-26 | Nhật ký kiểm toán | `platform::api` |
| `reporting` | LC-27 | Tổng hợp số liệu quản trị | `reservation::reporting`, `catalogue::read` |
| `workflows` | — | Điều phối LC-13, LC-14 và kiểm tra tham chiếu danh mục | `reservation::{commands, read, coordination}`<br>`catalogue::{read, coordination}`<br>`discovery::api`, `identity::api`, `notification::api`, `audit::api`, `platform::api` |
| `platform` | — | Thời gian, mã hóa, phân trang và xử lý lỗi | — |

### 3.3.2. Ranh giới và giao tiếp giữa các module

#### Sơ đồ phụ thuộc module (Module Dependency Diagram)

Mũi tên đi từ module sử dụng đến module cung cấp hợp đồng Java. Nét đứt biểu thị phụ thuộc vào `platform`. Nền xanh đánh dấu `workflows` và `platform`, hai module hỗ trợ.

Bảy trong chín module công bố giao diện Java qua `@NamedInterface`. Hai module `reporting` và `workflows` chỉ sử dụng hợp đồng do module khác công bố.

```mermaid
flowchart TB
    workflows --> reservation
    workflows --> identity
    catalogue & reservation --> audit
    workflows --> notification
    workflows --> discovery
    workflows & discovery & identity & catalogue & reservation & notification & audit -.-> platform
    identity --> notification & audit
    workflows --> catalogue
    reporting --> reservation & catalogue
    workflows --> audit
    discovery --> catalogue & reservation
    classDef support fill:#D7EEFF,stroke:#2871AB,color:#103963
    class workflows,platform support
```

#### Giao tiếp giữa các module

Mỗi module chỉ truy vấn trực tiếp [bảng mình sở hữu](04-database-design.md#41-tổng-quan-overview). Các module trao đổi dữ liệu qua [hợp đồng công khai](06-code-organization.md#63-quy-ước-tổ-chức-mã-nguồn-code-organization-conventions).

- **Phân quyền.** `identity` kiểm tra phiên, vai trò và 2FA. Khi xem, xác nhận hoặc hủy vé, `reservation` kiểm tra người thao tác là chủ vé hoặc ADMIN có quyền.
- **Truy vấn.** `discovery` ghép thông tin chuyến với tuyến và xe. `reporting` nhận số liệu tổng hợp từ `catalogue` và `reservation`. Cả hai đều không sở hữu bảng riêng.
- **Điều phối.** Khi lập lịch hoặc hủy chuyến, `workflows` phối hợp các module liên quan. `reservation` quyết định thay đổi nào hợp lệ đối với chuyến, ghế và vé.
- **Đảo chiều phụ thuộc.** `catalogue` định nghĩa `CatalogueUsageGuard` để kiểm tra ràng buộc với chuyến khi ngừng hoạt động nhà xe hoặc thay đổi xe, tuyến. `workflows` triển khai giao diện này và hỏi `reservation`. Vì vậy, [mã nguồn](diagrams/system-architecture/) phụ thuộc theo chiều `workflows → catalogue`. Cập nhật địa điểm không gọi giao diện này.

## 3.4. Kiến trúc khi thực thi (Runtime Architecture)

### 3.4.1. Phạm vi giao dịch

Trong [các luồng ghi](diagrams/sequence/), module chủ trì hoặc `workflows` mở giao dịch.

- **Ghi cùng giao dịch (`MANDATORY`).** Lệnh cập nhật chuyến, lưu tác vụ email và `AuditRecorder.record` cùng thành công hoặc cùng hoàn tác với thay đổi nghiệp vụ.
- **Ghi riêng (`REQUIRES_NEW`).** [`recordOutcome`](../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java) dùng giao dịch riêng để ghi nhận các kết quả như đăng nhập bị từ chối. Khi Spring đang đồng bộ giao dịch, `audit` ghi trong `afterCompletion`. Các trường hợp khác ghi ngay.

| Luồng | Cơ chế | Kết quả |
|---|---|---|
| Tìm chuyến | `discovery` đọc dữ liệu chuyến từ PostgreSQL và ghép với danh mục trong bộ nhớ JVM | Số ghế hiển thị chỉ để tham khảo |
| Lập lịch | `workflows` kiểm tra tuyến và xe với `catalogue` trước khi gọi `reservation` | Chuyến lưu sức chứa tại thời điểm gán xe |
| [Giữ chỗ](06-code-organization.md#65-luồng-thực-thi-execution-flow) | `reservation` chỉ trừ ghế khi chuyến còn bán và đủ ghế, rồi ghi vé `HELD` trong cùng giao dịch | Vé lưu giá, điều kiện hủy và hạn xác nhận |
| Xác nhận | Khóa chuyến trước vé và kiểm tra hạn giữ | Chuyển sang `CONFIRMED` mà không trừ ghế lần nữa |
| Hủy vé hoặc hết hạn | Khóa chuyến trước vé. Tác vụ thu hồi dùng `SKIP LOCKED` để bỏ qua chuyến đang bận | Trả ghế đúng một lần |

### 3.4.2. Hai nhóm cùng đặt những ghế cuối

Hai nhóm cùng thấy **3 ghế trống**, mỗi nhóm muốn giữ **2 ghế**. Hai yêu cầu đến hai JVM khác nhau và cùng vượt qua bước kiểm tra sơ bộ.

```mermaid
sequenceDiagram
    participant A as JVM 1 · Nhóm A
    participant DB as PostgreSQL
    participant B as JVM 2 · Nhóm B
    A->>DB: Trừ 2 ghế nếu còn đủ
    B->>DB: Trừ 2 ghế nếu còn đủ
    Note over DB: B chờ A hoàn tất giao dịch
    DB-->>A: Đã trừ 2 ghế
    A->>DB: Lưu vé HELD và commit
    Note over DB: Còn 1 ghế
    DB-->>B: Không có dòng nào được cập nhật
```

- **Tiếp nhận (LC-16).** Mỗi JVM giới hạn theo tài khoản khi giữ chỗ, xác nhận và hủy vé. Giữ chỗ có thêm giới hạn theo chuyến và toàn JVM. Nếu hàng đợi đầy, API trả [HTTP 503 kèm `Retry-After`](05-api-design.md#54-phân-quyền-bảo-mật-và-xử-lý-lỗi-authorization-security-and-error-handling).
- **Cấp ghế (LC-17).** PostgreSQL kiểm tra điều kiện `available_seats >= quantity` ngay trong lệnh `UPDATE`. Sau khi A commit, B không đủ 2 ghế nên không được cấp ghế nào.
- **Ghi vé (LC-18).** Nếu A ghi vé thất bại, giao dịch hoàn tác cả phần trừ ghế. Nếu mất phản hồi sau khi commit, A có thể gửi lại cùng khóa và nội dung trong 24 giờ để nhận trạng thái hiện tại của vé gốc theo [BR-16](01-overview-and-requirements.md#134-quy-tắc-nghiệp-vụ-business-rules).

### 3.4.3. Hủy chuyến khi dịch vụ email gián đoạn

1. **Trong giao dịch**, `workflows` điều phối hủy chuyến, trả ghế, ghi nhật ký và lưu tác vụ email cho từng vé chờ hoàn tiền đủ thông tin. Vé `HELD` chuyển sang `CANCELLED`, vé `CONFIRMED` chuyển sang `REFUND_PENDING`. Nếu thiếu tuyến hoặc email, hệ thống ghi `trip.cancellation_notice` để đối soát.
2. **Sau commit**, `notification` gửi thư qua SMTP và thử lại theo chính sách. [Lỗi gửi thư](07-deployment-and-operations.md#đối-soát-thư-hủy-chuyến) không làm thay đổi kết quả hủy chuyến.
3. **Sau khi hoàn tiền bên ngoài**, ADMIN ghi nhận `REFUNDED` độc lập với kết quả gửi thư.

## 3.5. Kiến trúc vật lý (Physical Architecture)

```mermaid
flowchart LR
    C["Trình duyệt"] --> F["Frontend tĩnh và proxy /api"]
    F --> B["Backend Spring Boot (1..N bản sao)"]
    B -->|JDBC| P[("PostgreSQL")]
    B -->|SMTP| M["Dịch vụ email"]
    B -.->|Giới hạn tần suất dùng chung| R[("Redis tùy chọn")]
```

- **[Triển khai](diagrams/deployment/).** Frontend và backend phát hành riêng. Mỗi bản sao backend chạy đủ 9 module trong một JAR. Docker Compose hỗ trợ [chạy cục bộ](07-deployment-and-operations.md#73-triển-khai-cục-bộ-local-deployment) và [triển khai tự quản lý với Nginx và TLS](07-deployment-and-operations.md#74-triển-khai-tự-quản-lý-self-hosted-deployment).
- **Dữ liệu chung.** PostgreSQL lưu nghiệp vụ và hàng đợi email trong `public`, nhật ký trong `audit`. Hai schema [cùng chịu ảnh hưởng khi mất kết nối](../src/test/README.md#kiểm-thử-phục-hồi-và-phiên-đăng-nhập-cục-bộ).
- **Cache và giới hạn tần suất.** Mỗi JVM kiểm tra phiên bản danh mục trong PostgreSQL để cập nhật cache. Khi bật Redis, các JVM dùng chung bộ đếm giới hạn tần suất xác thực.

**Giới hạn mở rộng.** Thêm bản sao backend giúp phân phối yêu cầu giữa các JVM. Các yêu cầu giữ ghế trên cùng một chuyến vẫn phải cập nhật cùng một dòng trong PostgreSQL.

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 04 · Thiết kế cơ sở dữ liệu](04-database-design.md)
