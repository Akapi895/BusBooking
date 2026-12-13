# 3. Kiến trúc hệ thống

[Tổng quan](#31-tổng-quan) · [Kiến trúc logic](#32-kiến-trúc-logic-logical-architecture) · [Sở hữu dữ liệu](#33-sở-hữu-dữ-liệu) · [Bên trong một module](#34-bên-trong-một-module) · [Luồng nghiệp vụ chính](#35-luồng-nghiệp-vụ-chính) · [Giao dịch và khóa](#36-ranh-giới-transaction-và-thứ-tự-khóa) · [Bảo mật và xử lý lỗi](#37-bảo-mật-và-xử-lý-lỗi) · [Kiến trúc triển khai](#38-kiến-trúc-triển-khai) · [Kiểm soát kiến trúc](#39-kiểm-soát-kiến-trúc-architecture-governance)

## 3.1. Tổng quan

BusBooking là backend đặt vé xe khách viết bằng **Java 21, Spring Boot 4**, cung cấp **REST/JSON** và lưu dữ liệu trên **PostgreSQL** với schema quản lý bằng **Flyway**. Hệ thống gồm:

- **Một ứng dụng backend duy nhất**, tổ chức theo kiến trúc **modular monolith**: tám module do Spring Modulith kiểm tra ranh giới ([ADR-001](adr/ADR-001-adopt-modular-monolith.md)). Có thể chạy nhiều instance giống nhau sau Nginx.
- **PostgreSQL** lưu nghiệp vụ trong `public` và nhật ký chỉ ghi thêm trong `audit`.
- **Redis tùy chọn**, chỉ dùng cho giới hạn tần suất xác thực khi chạy nhiều instance.
- **Giao diện web tĩnh** (`frontend/`) dùng HTML, JavaScript và CSS, không cần bước build. Khi `window.BUSBOOKING_API` trong `frontend/config.js` để trống, trình duyệt gọi `/api` cùng origin. Nginx chuyển tiếp yêu cầu khi chạy Docker Compose. Trên Render, quy tắc rewrite chuyển `/api/*` tới backend.

Bộ sơ đồ nguồn (Mermaid/PlantUML) nằm ở [`diagrams/`](diagrams/).

```mermaid
flowchart LR
    C["Trình duyệt"] -->|HTTP| NG["Nginx: UI tĩnh + proxy /api"]
    NG --> APP
    subgraph APP["Backend Spring Boot (1..N instance)"]
        direction TB
        W["workflows"] --> CO["core"] & CA["catalogue"] & DI["discovery"] & ID["identity"] & NO["notification"] & AU["audit"]
        DI --> CO & CA
        ID --> NO & AU
        CO --> AU
        CA --> AU
        PL["platform (mọi module dùng)"]
    end
    APP -->|JDBC| PG[("PostgreSQL · public + audit")]
    APP -->|SMTP| MAIL["SMTP / Mailpit"]
    APP -.->|"rate limit khi chạy nhiều instance"| R[("Redis")]
```

Mũi tên giữa các module là **phụ thuộc mã nguồn được phép**, không phải mọi lời gọi lúc chạy.

## 3.2. Kiến trúc logic (Logical Architecture)

### 3.2.1. Thành phần logic (Logical Components)

Một thành phần logic tập hợp các trách nhiệm phục vụ cùng một mục đích nghiệp vụ. BusBooking có chín nhóm trách nhiệm được triển khai trong tám module. Chẳng hạn, `core` đảm nhiệm cả quản lý tồn ghế, lập lịch chuyến và xử lý vé. `platform` cung cấp tiện ích kỹ thuật dùng chung.

Khi tìm chuyến, `discovery` hiển thị số ghế còn lại để hành khách lựa chọn. Khi đặt vé, `core` kiểm tra lại tồn ghế trong giao dịch trước khi cấp chỗ. Cách phân công này giữ quyền quyết định số ghế ở một nơi theo [ASR-01](02-architecture-drivers.md#asr-01--tính-đúng-đắn-của-giao-dịch).

### 3.2.2. Trách nhiệm và hợp đồng của module (Responsibilities)

Mỗi package con trực tiếp của `com.example.busbooking` là một module. Các module gọi nhau qua hợp đồng công bố dưới `api/` (named interface). Mã trong `internal/` chỉ dùng bên trong module sở hữu. [ADR-001](adr/ADR-001-adopt-modular-monolith.md#quyết-định-decision) giải thích lựa chọn này.

| Module | Trách nhiệm | Hợp đồng công bố |
|---|---|---|
| `core` | Quản lý chuyến, lịch xe, số ghế, vòng đời vé và hoàn tiền. Kiểm tra yêu cầu gửi lại và thu hồi chỗ hết hạn. | `core::read` (`TripReadQueries`, `TripSnapshot`, `TripStatus`). `core::commands` (`TripCommands`, `SaveTripCommand`, `AssignedVehicle`, `TripCancellation`). `core::coordination` (`TripUsageQueries`), `core::reporting` (`BookingStatistics`) |
| `catalogue` | Quản lý địa điểm, tuyến, nhà xe, phương tiện và bản sao danh mục. Kiểm tra dữ liệu đang được sử dụng trước khi cho phép sửa. | `catalogue::read` (`CatalogueQueries`, `CatalogueStatistics`, `RouteSummary`, `VehicleSummary`). `catalogue::coordination` (`TripResources`, SPI `CatalogueUsageGuard`) |
| `discovery` | Ghép lịch chuyến và số ghế từ `core` với thông tin từ `catalogue` để phục vụ tra cứu công khai. | `discovery::api` (`TripViews`, `TripView`) |
| `identity` | Quản lý tài khoản, phiên, JWT, OTP, TOTP, giới hạn tần suất và quyền truy cập HTTP. | `identity::api` (`IdentityQueries`) |
| `notification` | Lưu yêu cầu gửi thư trong `notification_jobs`, tạo nội dung, gửi qua SMTP và xử lý các lần thử lại. | `notification::api` (`NotificationCommands`, `NotificationRequest`, `NotificationKind`) |
| `audit` | Ghi sự kiện trong giao dịch nghiệp vụ hoặc qua `recordOutcome`, hỗ trợ tra cứu và dọn nhật ký sau thời hạn lưu. | `audit::api` (`AuditRecorder`, `AuditEvent`, `AuditOutcome`) |
| `workflows` | Điều phối tạo, sửa, hủy và liệt kê chuyến, tổng hợp số liệu cho `ADMIN` và cung cấp thông tin sử dụng danh mục. | Không công bố API cho module khác |
| `platform` | Cung cấp xử lý lỗi HTTP, `Actor`, phân trang, thời gian, mã hóa, mã yêu cầu, OpenAPI và cấu hình lập lịch. | `platform::api` |

### 3.2.3. Ánh xạ yêu cầu (Requirements Mapping)

Bảng dưới nối [26 yêu cầu chức năng](01-overview-and-requirements.md#15-yêu-cầu-chức-năng-functional-requirements) với thành phần logic và module thực hiện. Một yêu cầu có thể cần nhiều thành phần. Ví dụ, FR-23 liên quan đến lịch chuyến, vé và thông báo.

| Thành phần logic | Chức năng | Trách nhiệm và giới hạn | Module |
|---|---|---|---|
| Tài khoản và kiểm soát truy cập | FR-01–10 | Quản lý danh tính, xác minh, phiên và quyền quản trị. Thành phần quản lý vé kiểm tra quyền sở hữu từng vé. | `identity` |
| Danh mục và tra cứu địa điểm | FR-11, FR-19–22 | Quản lý nhà xe, địa điểm, tuyến và xe. Kiểm tra ảnh hưởng đến chuyến trước khi cho phép sửa dữ liệu đang dùng. | `catalogue`, `workflows` phối hợp kiểm tra |
| Tìm và xem chuyến | FR-12–13 | Ghép thông tin lịch, số ghế và danh mục để hiển thị. Việc xem chuyến không tạo giữ chỗ. | `discovery` |
| Tồn ghế và vòng đời vé | FR-14–18 | Kiểm tra hạn mức, xử lý yêu cầu gửi lại, giữ đủ ghế, xác nhận, hủy và thu hồi chỗ hết hạn. | `core` |
| Lập lịch và điều hành chuyến | FR-23 | Kiểm tra tuyến, xe, lịch và sức chứa. Khi hủy chuyến, xác định cách xử lý từng vé. | `core` quản lý lịch và vé, `workflows` điều phối |
| Quản trị vé và hoàn tiền | FR-16–18, FR-24 | Tra cứu vé toàn hệ thống, áp dụng cùng quy tắc vòng đời vé và ghi nhận khoản đã hoàn bên ngoài. | `core` |
| Thông báo | FR-01–03, FR-06, FR-23 | Gửi email, thử lại khi gặp lỗi và loại bỏ thư chứa mã đã hết hiệu lực. | `notification` |
| Kiểm toán | FR-25, BR-15 | Ghi sự kiện từ các nghiệp vụ, cung cấp bộ lọc tra cứu và quản lý thời hạn lưu. | `audit` |
| Tổng quan quản trị | FR-26 | Tổng hợp số liệu danh mục, chuyến và vé từ các thành phần sở hữu dữ liệu. | `workflows` |

### 3.2.4. Quan hệ phụ thuộc (Component Dependencies)

Mỗi `package-info.java` khai báo `@ApplicationModule(allowedDependencies = …)` như một danh sách đóng.

| Module | Được phép dùng |
|---|---|
| `core` | `audit::api`, `platform::api` |
| `catalogue` | `audit::api`, `platform::api` |
| `discovery` | `core::read`, `catalogue::read`, `platform::api` |
| `identity` | `notification::api`, `audit::api`, `platform::api` |
| `notification` | `platform::api` |
| `audit` | `platform::api` |
| `workflows` | `core::{commands, read, reporting, coordination}`, `catalogue::{read, coordination}`, `discovery::api`, `identity::api`, `notification::api`, `audit::api`, `platform::api` |
| `platform` | không gì cả |

Đồ thị phụ thuộc không có vòng. Có một chỗ phụ thuộc theo chiều ngược về mặt nghiệp vụ: Catalogue cần biết xe hay tuyến còn chuyến hay không. Chiều này đi qua SPI `CatalogueUsageGuard` do Catalogue định nghĩa và Workflows hiện thực ([ADR-003](adr/ADR-003-enforce-catalogue-usage-rules.md)).

## 3.3. Sở hữu dữ liệu

| Bảng | Module sở hữu | Ghi chú |
|---|---|---|
| `trips`, `bookings`, `booking_idempotency` | core | `trips.seat_capacity` là sức chứa của chuyến, chốt khi gán xe ([ADR-004](adr/ADR-004-store-trip-seat-capacity.md)) |
| `locations`, `routes`, `vehicles`, `bus_operators` | catalogue | Khóa ngoại từ `trips` vẫn giữ trong DB |
| `users`, `roles`, `email_verifications`, `password_resets`, `refresh_tokens` | identity | |
| `notification_jobs` | notification | Người nhận và dữ liệu được mã hóa AES-GCM |
| `audit.audit_log` | `audit` | Ghi sự kiện, tra cứu qua API quản trị và dọn lịch sử quá 90 ngày |

SQL của một module chỉ được nêu tên bảng của chính module đó. Dữ liệu của module khác được lấy qua hợp đồng và tham chiếu bằng ID. Luồng tìm chuyến ghép dữ liệu theo lô, không JOIN chéo module ([ADR-002](adr/ADR-002-compose-trip-read-models.md)).

## 3.4. Bên trong một module

Bên trong `internal/`, mỗi module vẫn theo **kiến trúc phân lớp kết hợp ports và adapters**:

- `web`: controller, DTO request/response, mapper DTO.
- `application` (hoặc `booking`, `trip` trong Core): use case, command, chính sách đầu vào.
- `domain`: model, enum trạng thái, exception nghiệp vụ.
- `port`: interface mà use case cần từ hạ tầng (repository, hasher, token provider…).
- `persistence`: adapter hiện thực port bằng Spring Data JPA hoặc `JdbcTemplate`, entity JPA, mapper domain ↔ entity.
- `config`, `security`, `scheduling`: cấu hình bean, bảo mật HTTP, trigger job.

```mermaid
flowchart TD
    WEB["internal/web: Controller, DTO"] --> APP["internal/application: Use case"]
    APP --> DOM["internal/domain: Model, Enum, Exception"]
    APP --> PORT["internal/port: Interface"]
    PERS["internal/persistence: Adapter, Entity, Spring Data"] -.->|implements| PORT
    PERS --> DB[("PostgreSQL")]
    APP -->|"chỉ qua api/ của module khác"| OTHER["Module khác"]
```

Use case không biết JPA hay JDBC. Adapter phụ thuộc vào port, không ngược lại. Chỗ cần SQL đặc thù (giữ ghế, idempotency, OTP, refresh token, hàng đợi) dùng `JdbcTemplate`.

## 3.5. Luồng nghiệp vụ chính

### Đặt vé: `POST /api/bookings`

```mermaid
sequenceDiagram
    actor Client as USER
    participant SEC as Security filters
    participant API as BookingController
    participant H as BookingHolds
    participant BS as BookingService
    participant DB as PostgreSQL

    Client->>SEC: POST /api/bookings, Bearer token, Idempotency-Key tùy chọn
    SEC->>API: Tài khoản còn hoạt động và có quyền
    API->>H: hold(...)
    H->>H: BookingAdmission kiểm tra suất theo chuyến và toàn instance, trả 503 nếu hết chỗ chờ hoặc quá hạn
    H->>BS: create(...) mở transaction
    BS->>DB: Giữ hoặc đọc Idempotency-Key của tài khoản
    alt Key đã có booking, cùng nội dung
        BS-->>API: Booking hiện tại
    else Yêu cầu mới
        BS->>DB: UPDATE trips … available_seats - q WHERE còn bán và đủ ghế RETURNING giá, giờ đi
        BS->>DB: Kiểm tra giới hạn 10 ghế/tài khoản, lưu booking HELD, gắn key
        BS-->>API: Booking HELD, hold_expires_at = now + 10 phút
    end
    API-->>Client: 201 Created
    Client->>API: POST /api/bookings/{bookingId}/confirm trước hạn
    API->>BS: confirm: khóa chuyến rồi booking, kiểm tra còn hạn và chuyến chưa khởi hành
    BS-->>API: CONFIRMED, số ghế trống giữ nguyên
    API-->>Client: 200 OK, CONFIRMED
```

- [Giữ ghế](adr/ADR-012-implement-booking-lifecycle.md) dùng một câu `UPDATE … RETURNING` có điều kiện, nên PostgreSQL là nơi duy nhất quyết định số ghế bán được.
  - Service kiểm tra lại giờ đi sau khi câu lệnh lấy được khóa.
  - Khi không giữ được ghế, service đọc dòng chuyến dưới khóa để phân biệt chuyến không tồn tại, không còn bán hay hết ghế.
- `BookingAdmission` kiểm soát số yêu cầu trước transaction. Mỗi JVM mặc định cho phép 8 yêu cầu giữ ghế đang xử lý, tối đa 4 trên một chuyến. Tối đa 128 yêu cầu có thể chờ. Bước chờ theo chuyến và bước chờ suất chung cùng dùng một hạn 500 ms, chưa chiếm kết nối DB của giao dịch đặt vé. Khi hàng đợi đầy hoặc quá hạn, API trả `503` kèm `Retry-After`. Xem [cách phân loại và đo tải](../load-tests/README.md#3-so-một-và-hai-backend-khi-tranh-ghế).
- Job `expireHolds` (mặc định 15 s, `booking.hold-expiry-interval-ms`) chuyển hold quá hạn sang `EXPIRED` và trả ghế trong một câu lệnh.
  - Job bỏ qua chuyến đang bị khóa (`SKIP LOCKED`) và an toàn khi chạy song song trên mọi instance.
  - Xác nhận một hold đã quá hạn bị từ chối (`HOLD_EXPIRED`) kể cả khi job chưa chạy.
  - Key idempotency quá 24 giờ được dọn mỗi 60 s.

#### Hai nhóm cùng đặt ghế cuối

Trong [BF-02](01-overview-and-requirements.md#bf-02---tìm-kiếm-chuyến-xe), cả hai nhóm đều thấy 3 ghế trống. Mỗi nhóm yêu cầu 2 ghế trong [BF-03](01-overview-and-requirements.md#bf-03---tạo-và-xác-nhận-booking). Sau khi một nhóm giữ thành công, chỉ còn 1 ghế. Nếu chưa có lượt trả ghế, `core` từ chối toàn bộ yêu cầu của nhóm còn lại.

Tạo vé và trừ ghế phải cùng thành công. Nếu nhóm đã giữ chỗ bị mất phản hồi, gửi lại cùng khóa và nội dung theo BR-16 sẽ trả về vé gốc. Nếu sau này tách hai thao tác ghi sang hai dịch vụ, thiết kế mới vẫn phải bảo đảm điều kiện này.

### Tìm và xem chuyến: `GET /api/trips`, `GET /api/trips/{tripId}`

`TripDiscovery` lấy một trang chuyến từ Core (chỉ chuyến `SCHEDULED`, chưa khởi hành, còn ghế, sắp theo giờ đi), rồi bổ sung tên tuyến, địa điểm, loại xe và nhà xe từ Catalogue theo lô.

- Mỗi instance giữ bản sao danh mục riêng. Khi TTL hết hạn (mặc định 30 giây), truy vấn tiếp theo kích hoạt nạp lại. Sau khi ghi danh mục và commit, chỉ instance thực hiện ghi đánh dấu bản sao của mình là cũ. Trong lúc nạp lại, các truy vấn khác có thể dùng bản trước đó. Xem [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md).
- Ghế trống, giá và trạng thái luôn đọc từ DB. [ADR-002](adr/ADR-002-compose-trip-read-models.md#quyết-định-decision) mô tả trường hợp cần đếm thêm tổng số chuyến để trả header phân trang.

### Đăng ký, xác minh email, quên mật khẩu

1. **Đăng ký.** `AuthService.register` tạo tài khoản chưa xác minh. Cùng transaction đó, `EmailVerificationService` ghi challenge OTP (HMAC digest) và enqueue một job `VERIFY_EMAIL`. API luôn trả `202` với cùng thông điệp. Nếu email đã có tài khoản, chủ email nhận thư `REGISTRATION_NOTICE`.
2. **Gửi email.** `NotificationDeliveryWorker` claim job tới hạn (`SKIP LOCKED` + lease) và gửi SMTP ngoài transaction. Gửi lỗi thì thử lại với backoff, tối đa 8 lần. Job hết hạn thì không gửi.
3. **Xác minh và gửi lại.**
   - `GUEST` xác minh OTP (hạn 10 phút, tối đa 5 lần sai), rồi đăng nhập.
   - Gửi lại mã phải cách lần trước ít nhất 60 s; mã cũ hết hiệu lực ngay.
4. **Quên mật khẩu.**
   - `POST /api/auth/forgot-password` ghi challenge vào `password_resets` và enqueue `PASSWORD_RESET` theo cùng mô hình bất đồng bộ.
   - `POST /api/auth/reset-password` kiểm tra mã, ghi hash mới, tăng `users.token_version` và xóa challenge trong một transaction có khóa dòng tài khoản.

### Đăng nhập: `POST /api/auth/login`

Đăng nhập chia hai giai đoạn để không giữ connection trong lúc BCrypt chạy ([ADR-009](adr/ADR-009-use-two-phase-authentication.md)):

1. **Không transaction:** đọc tài khoản và so mật khẩu.
2. **Một transaction ngắn:**
   - khóa dòng tài khoản và đối chiếu lại trạng thái bảo mật (hash, `token_version`, trạng thái, xác minh email);
   - kiểm tra mã TOTP nếu ADMIN đã bật 2FA;
   - cấp refresh token và ghi audit.

Đổi mật khẩu dùng cùng mô hình.

### Vòng đời chuyến và hủy chuyến

```mermaid
stateDiagram-v2
    [*] --> SCHEDULED
    SCHEDULED --> IN_PROGRESS: Đến giờ đi
    IN_PROGRESS --> COMPLETED: Đến giờ đến
    SCHEDULED --> COMPLETED: Job chạy sau giờ đến
    SCHEDULED --> CANCELLED: ADMIN hủy trước giờ đi
```

Job vòng đời (mặc định 30 s, `booking.lifecycle.interval-ms`) chuyển trạng thái bằng một câu `UPDATE` so với giờ Việt Nam hiện tại.

#### Hủy chuyến khi dịch vụ email gián đoạn

Trong [BF-05](01-overview-and-requirements.md#bf-05---quản-trị-chuyến-xe), khi `ADMIN` hủy chuyến, [`TripScheduling.cancel`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) của `workflows` điều phối các bước sau trong **một giao dịch**.

1. `core` hủy chuyến, chuyển vé `HELD` sang `CANCELLED`, vé `CONFIRMED` sang `REFUND_PENDING` và trả ghế.
2. `audit` ghi sự kiện `trip.cancelled`. Nếu có vé chờ hoàn tiền, `workflows` lấy thông tin tuyến từ `catalogue` và email chủ vé qua `IdentityQueries`.
3. `notification` lưu yêu cầu gửi thư `TRIP_CANCELLED` cho từng vé đủ thông tin. Nếu thiếu tuyến hoặc email, hệ thống ghi sự kiện `trip.cancellation_notice` để xử lý thủ công. Vé vẫn ở trạng thái `REFUND_PENDING`.

Sau khi giao dịch hoàn tất, [worker gửi email](adr/ADR-005-use-transactional-email-outbox.md) có thể thử lại khi SMTP phục hồi. Sự cố SMTP không làm mất kết quả hủy chuyến. Chỉ sau khi hoàn tiền bên ngoài, `ADMIN` mới gọi `POST /api/admin/bookings/{id}/refund` để chuyển vé sang `REFUNDED`.

```mermaid
stateDiagram-v2
    [*] --> HELD
    HELD --> CONFIRMED: USER sở hữu vé hoặc ADMIN xác nhận trước hạn
    HELD --> EXPIRED: Job hết hạn giữ chỗ
    HELD --> CANCELLED: USER hoặc ADMIN hủy vé, hoặc chuyến bị hủy
    CONFIRMED --> CANCELLED: USER hủy khi còn hơn 30 phút, ADMIN hủy trước giờ đi
    CONFIRMED --> REFUND_PENDING: Chuyến bị hủy
    REFUND_PENDING --> REFUNDED: ADMIN đánh dấu đã hoàn tiền
```

## 3.6. Ranh giới transaction và thứ tự khóa

| Use case | Transaction do ai mở | Thứ tự khóa | Ghi kèm trong cùng transaction |
|---|---|---|---|
| Giữ chỗ | `BookingService.create` (admission ở `BookingHolds`, bên ngoài) | chuyến (`UPDATE … RETURNING`) | booking, Idempotency-Key |
| Xác nhận vé | `BookingService.confirm` | chuyến → booking | `HELD` → `CONFIRMED`, xóa hạn giữ và giữ nguyên số ghế trống |
| Hủy vé | `BookingService.cancel` | chuyến → booking | chuyển vé sang `CANCELLED`, trả ghế đúng một lần và ghi audit nếu ADMIN hủy |
| Hết hạn giữ chỗ | `BookingService.expireHolds` (job) | chuyến (`SKIP LOCKED`) → booking | trả ghế |
| Đánh dấu hoàn tiền | `BookingService.markRefunded` | booking | audit `booking.refunded` |
| Tạo chuyến | `TripScheduling.create` (workflows); Core dùng `MANDATORY` | tuyến → xe → chuyến | audit |
| Sửa chuyến | `TripScheduling.update` | chuyến → tuyến → xe | tính lại sức chứa khi đổi xe; audit |
| Hủy chuyến | `TripScheduling.cancel` | chuyến → booking | `REFUND_PENDING`, job email, audit |
| Sửa hoặc ngừng tuyến, xe, nhà xe | service của Catalogue | dòng danh mục, rồi hỏi `CatalogueUsageGuard` | audit |
| Đăng ký, gửi lại OTP, quên mật khẩu | service của Identity | tài khoản | challenge + job email (thay thế job cũ) |
| Xác minh email, đặt lại mật khẩu | adapter / service của Identity | tài khoản → challenge | lần sai vẫn được commit; đặt lại: hash mới, `token_version + 1`, audit |
| Đăng nhập, đổi mật khẩu | giai đoạn 2 của `AuthService.login` / `UserService.changePassword` | tài khoản (`FOR NO KEY UPDATE`) | refresh token hoặc hash mới, audit |
| Làm mới phiên | `AuthService.refresh` | tài khoản (`lockOwner`) | Xoay token. Chỉ khi dùng lại token đã xoay, còn hạn và khớp phiên bản của tài khoản hợp lệ, hệ thống mới thu hồi mọi phiên và ghi audit cho việc dùng lại. |

Quy tắc chung:

- **Thứ tự khóa:** chuyến luôn được khóa trước booking. Job bỏ qua chuyến đang bị khóa để xử lý ở lượt sau. Kết nối DB đặt `lock_timeout` (mặc định 3 s), nên chờ khóa quá lâu trả `503`.
- Worker gửi email sau commit, dùng `SKIP LOCKED` và lease. Thay đổi nghiệp vụ và nhật ký tương ứng cùng commit hoặc cùng rollback.
- Chỉ `JdbcAuditRecorder.recordOutcome` được dùng `REQUIRES_NEW` khi không có transaction hoặc trong `afterCompletion` theo ADR-006.
- Worker email dùng hai luồng của `deliveryScheduler`. Job giải phóng ghế, vòng đời chuyến và dọn dữ liệu phiên dùng `taskScheduler` riêng. Hai nhóm vẫn dùng chung pool kết nối DB ứng dụng khi thao tác trên DB này.

## 3.7. Bảo mật và xử lý lỗi

### Xác thực và phân quyền

- **Truy cập và vai trò.** `GUEST` dùng các API công khai trước khi đăng nhập. Hai vai trò tài khoản là `USER` và `ADMIN`. Tài khoản `ADMIN` được cấp ngoài hệ thống bằng SQL; không có API đổi vai trò ([ADR-007](adr/ADR-007-manage-admin-privileges-externally.md)).
- **Quy tắc truy cập:** `SecurityConfig` khai báo quy tắc theo method và path. Quyền sở hữu booking được kiểm tra trong `BookingService`.
- **Access token:** JWT HS256, 15 phút, mang claim `ver`. `CurrentUserLoader` từ chối token khi `ver` khác `users.token_version`. Đăng xuất, đổi mật khẩu và đặt lại mật khẩu tăng `token_version`, nên mọi token cũ bị thu hồi ngay.
- **Refresh token** nằm trong cookie HttpOnly. DB lưu mã băm SHA-256 trong `refresh_tokens`. Các lần xoay token giữ nguyên hạn phiên tính từ lần đăng nhập, mặc định 7 ngày. [ADR-011](adr/ADR-011-secure-browser-sessions.md) mô tả điều kiện thu hồi phiên và cách dùng CSRF.
- **TOTP (RFC 6238) cho ADMIN:** API quản trị yêu cầu 2FA đã xác nhận. Bước thiết lập (`/2fa/setup`) chỉ lưu secret chờ xác nhận; bước xác nhận (`/2fa/enable`) mới thu hồi phiên cũ khi kích hoạt hoặc thay thiết bị. Khôi phục qua script vận hành có audit. Secret mã hóa AES-GCM, mỗi bước 30 giây chỉ dùng được một lần.
- **Mật khẩu và OTP:** `BCryptPasswordHasher` băm SHA-256 trước BCrypt (`$sha256-bcrypt$`). `HmacVerificationCodeProvider` lưu OTP dưới dạng HMAC digest.
- **Giới hạn tần suất:**
  - `AuthRateLimitFilter` đếm riêng theo từng cặp IP và endpoint cho `register`, `login`, `refresh`, `verify-email`, `resend-verification`, `forgot-password` và `reset-password`. Ba endpoint `verify-email`, `reset-password` và `refresh` cùng dùng cấu hình `verifyLimit`, mặc định mỗi endpoint cho phép 20 yêu cầu trong 60 giây từ một IP.
  - Giới hạn theo tài khoản mặc định là 5 lần trong 60 giây. Đăng nhập và đổi mật khẩu có bộ đếm riêng. Thiết lập và xác nhận 2FA dùng chung một bộ đếm cho mỗi tài khoản.
  - Bộ đếm nằm trong bộ nhớ (`local`, mặc định) hoặc Redis (`AUTH_RATE_LIMIT_BACKEND=redis`, dùng chung giữa các instance). Redis lỗi thì trả `503`.
  - Compose chỉ tin `X-Forwarded-For` từ IP của Nginx.
- **Nhật ký kiểm toán:** module `audit` ghi đăng nhập, đăng xuất, làm mới phiên, đổi và đặt lại mật khẩu, thay đổi 2FA, thao tác quản trị chuyến, hủy booking của ADMIN, hoàn tiền và sửa tuyến, xe, nhà xe ([ADR-006](adr/ADR-006-isolate-audit-schema.md)). Logger `security.audit` chỉ còn là log vận hành phụ.

### Xử lý lỗi

- Mọi lỗi nghiệp vụ kế thừa `platform.api.ApiException` và tự mang status, mã lỗi, thông điệp cho client, chi tiết và header (`ApiError`). `GlobalExceptionHandler` chỉ hiển thị chúng, không cần biết từng loại exception.
- Lỗi khóa hay hết connection trả `503 SERVICE_UNAVAILABLE` kèm `Retry-After`. Lỗi không lường trước trả thân lỗi chung, còn nguyên nhân chỉ ghi vào log máy chủ.
- `JsonAuthenticationEntryPoint`, `JsonAccessDeniedHandler` và `ApiExceptionBoundaryFilter` xử lý lỗi ở ranh giới Security và filter.
- Mọi log mang `[req=…]` lấy từ `X-Request-Id`.

```mermaid
flowchart TD
    A(["Client"]) --> B["HTTP filters / JWT"] --> C{"Xác thực và phân quyền hợp lệ?"}
    C -->|Không| I["401 / 403"] --> K(["Kết thúc"])
    C -->|Có| D["Controller"] --> E["Use case"] --> F{"Đáp ứng quy tắc nghiệp vụ?"}
    F -->|Có| G["Xử lý, commit"] --> H["HTTP response"] --> K
    F -->|Không| J["ApiException → lỗi 4xx/409/503 tương ứng"] --> K
```

## 3.8. Kiến trúc triển khai

### Database

- **Truy cập:** PostgreSQL qua Spring Data JPA và `JdbcTemplate`.
- **Migration:**
  - Flyway quản lý cả hai schema qua `db/migration` V1–V5.
  - `db/catalogue/R__demo_catalogue.sql` nạp dữ liệu danh mục và chuyến demo, chỉ ở profile `dev`.
  - `db/seed/R__dev_seed_data.sql` nạp tài khoản demo, chỉ ở profile `dev`.
- **Giờ Việt Nam:**
  - Các cột `TIMESTAMP` không múi giờ (giờ đi/đến, `booked_at`, `hold_expires_at`…) lưu giờ Việt Nam.
  - Bean `Clock` chạy theo UTC; `platform.api.TravelTime` quy đổi sang `Asia/Ho_Chi_Minh` cho mọi so sánh nghiệp vụ.
  - Mỗi connection Hikari đặt múi giờ Việt Nam và `lock_timeout`.

Thiết kế bảng, ràng buộc và index: [`04-database-design.md`](04-database-design.md).

### Môi trường chạy

```mermaid
flowchart LR
    U["Trình duyệt"] -->|":5173"| NG["frontend: Nginx<br/>UI tĩnh + proxy /api"]
    NG -->|"/api → backend:8085"| APP["backend: Spring Boot"]
    APP -->|JDBC| PG[("postgres:16")]
    APP -->|SMTP| MP["Mailpit"]
    APP -.->|"Quota xác thực khi dùng deploy/compose.scale.yaml"| CACHE[("Redis")]
    PROM["Prometheus<br/>(--profile metrics)"] -.->|"/actuator/prometheus :8081"| APP
    PROM -.-> EXP["postgres-exporter"] -.-> PG
    GRAF["Grafana<br/>(--profile dashboard)"] -.-> PROM
```

- **`compose.yaml`:**
  - `postgres` (chỉ mở `127.0.0.1:5435`);
  - `deploy/postgres/01-runtime.sh` tạo tài khoản `busbooking_app` khi khởi tạo volume lần đầu.
  - `backend` (API `127.0.0.1:8086`, Actuator `127.0.0.1:8087`);
  - `frontend` Nginx trên cổng `5173`;
  - `mailpit` (hộp thư `127.0.0.1:8026`).
- **Profile giám sát:** `--profile metrics` thêm Prometheus và postgres-exporter; `--profile dashboard` thêm Grafana. Cách bật/tắt ở [`deploy/observability/README.md`](../deploy/observability/README.md).
- **Nginx (`deploy/nginx/`):** phục vụ UI tĩnh, proxy `/api/` tới `backend:8085` cùng origin và thêm security header.
- **Overlay:**
  - `deploy/compose.scale.yaml` chạy nhiều backend (`--scale backend=N`) và chuyển giới hạn tần suất sang Redis;
  - `deploy/compose.tls.yaml` bật HTTPS tại Nginx.
- **Actuator:** cổng quản trị riêng `8081`, mặc định chỉ nghe loopback. Mở `health`, `metrics`, `prometheus`. Riêng `GET /readyz` trên cổng API trả trạng thái sẵn sàng của ứng dụng và DB để Render kiểm tra mà không cần truy vấn danh sách chuyến.
- **Dockerfile:** build Maven nhiều stage, chạy bằng user không phải root, `TZ=Asia/Ho_Chi_Minh`, heap bằng 75% giới hạn bộ nhớ container.
- **Triển khai cloud (`render.yaml`):** backend Docker và frontend tĩnh, không có bước build frontend. `frontend/config.js` để trống URL API; Render rewrite `/api/*` tới backend để trình duyệt gọi API cùng origin. PostgreSQL chạy ở dịch vụ bên ngoài.
- **Job nền** (hết hạn giữ chỗ, vòng đời chuyến, dọn key, gửi email) chạy trên mọi instance, không bầu leader. Tính an toàn dựa vào khóa dòng, `SKIP LOCKED` và lease.

## 3.9. Kiểm soát kiến trúc (Architecture Governance)

Các test sau chạy trong `mvn verify` của CI:

| Test | Kiểm tra |
|---|---|
| `ModularityTests` | Có đúng 8 module; `ApplicationModules.verify()`: không vòng, không truy cập `internal` của module khác, đúng danh sách phụ thuộc |
| `ArchitectureRulesTest` | Kiểm tra hợp đồng API, package gốc, phụ thuộc của Platform, ranh giới transaction và phân tách scheduler. Đối chiếu `@Table` và tham chiếu SQL tĩnh với module sở hữu bảng. |
| `FlywaySchemaIntegrationTest` | Kiểm tra [một lịch sử Flyway V1–V5](adr/ADR-010-use-module-owned-migrations.md) và đối chiếu danh sách bảng trên hai schema `public` và `audit` với module sở hữu. |
| `GateRejectsViolationsTest` | Fixture cố tình vi phạm phải bị bắt: import `internal` chéo module, dùng hợp đồng ghi khi chỉ được đọc, vòng phụ thuộc, code ở package gốc, `REQUIRES_NEW`, SQL đọc bảng module khác |
| `@ApplicationModuleTest` | Khởi động độc lập từng module trong cả 8 module và giả lập các hợp đồng bên ngoài khi cần. |
| `ApiSurfaceTest` | Danh sách method + path của API khớp `src/test/resources/api-surface.txt` |
| `ErrorContractTest` | Status, mã lỗi, thông điệp, chi tiết và header của mọi exception API không đổi |

Sau khi đóng gói, CI chạy `load-tests/scripts/bbtest/architecture.py` trên JAR thực tế. Bộ kiểm tải dùng cùng phép kiểm tra. Khi thay đổi hợp đồng công khai, cập nhật `ALLOWED_PACKAGES` cùng với các khai báo `package-info.java`. Bộ quét SQL tĩnh không đảm bảo phát hiện mọi câu truy vấn dựng động.

**Đọc tiếp** · [Mục lục](README.md) · [04 · Thiết kế cơ sở dữ liệu](04-database-design.md)
