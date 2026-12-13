# 3. Kiến trúc hệ thống

## 3.1. Tổng quan

BusBooking là backend đặt vé xe khách viết bằng **Java 21, Spring Boot 4**, cung cấp **REST/JSON** và lưu dữ liệu trên **PostgreSQL** với schema quản lý bằng **Flyway**. Hệ thống gồm:

- **Một ứng dụng backend duy nhất**, tổ chức theo kiến trúc **modular monolith**: tám module do Spring Modulith kiểm tra ranh giới ([ADR-001](phase-2/adr/ADR-001-modular-monolith.md)). Có thể chạy nhiều instance giống nhau sau Nginx.
- **PostgreSQL** lưu nghiệp vụ trong `public` và nhật ký chỉ ghi thêm trong `audit`.
- **Redis tùy chọn**, chỉ dùng cho giới hạn tần suất xác thực khi chạy nhiều instance.
- **Giao diện web tĩnh** (`frontend/`) dùng HTML, JavaScript và CSS, không cần bước build. Khi `window.BUSBOOKING_API` trong `frontend/config.js` để trống, trình duyệt gọi `/api` cùng origin. Nginx chuyển tiếp yêu cầu khi chạy Docker Compose. Trên Render, quy tắc rewrite chuyển `/api/*` tới backend.

Bộ sơ đồ nguồn (Mermaid/PlantUML) nằm ở [`phase-2/diagrams/`](phase-2/diagrams/).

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

## 3.2. Các module

Mỗi package con trực tiếp của `com.example.busbooking` là một module. Module chỉ công bố các package dưới `api/` (named interface). Mọi thứ trong `internal/` là riêng tư, module khác không được import.

| Module | Trách nhiệm | Hợp đồng công bố |
|---|---|---|
| `core` | Chuyến xe, lịch xe, tồn ghế (bộ đếm `trips.available_seats`), giữ chỗ, xác nhận, hủy, hoàn tiền, idempotency; job hết hạn giữ chỗ và vòng đời chuyến | `core::read` (`TripReadQueries`, `TripSnapshot`, `TripStatus`); `core::commands` (`TripCommands`, `SaveTripCommand`, `AssignedVehicle`, `TripCancellation`); `core::coordination` (`TripUsageQueries`), `core::reporting` (`BookingStatistics`) |
| `catalogue` | Địa điểm, tuyến, nhà xe, phương tiện; luật "đang được dùng thì không được sửa"; bản sao danh mục trong bộ nhớ | `catalogue::read` (`CatalogueQueries`, `CatalogueStatistics`, `RouteSummary`, `VehicleSummary`); `catalogue::coordination` (`TripResources`, SPI `CatalogueUsageGuard`) |
| `discovery` | Tìm chuyến công khai và xem chi tiết chuyến, ghép dữ liệu Core và Catalogue | `discovery::api` (`TripViews`, `TripView`) |
| `identity` | Tài khoản, đăng nhập, JWT và refresh token, TOTP cho ADMIN, OTP xác minh email và đặt lại mật khẩu, giới hạn tần suất, cấu hình Spring Security | `identity::api` (`IdentityQueries`) |
| `notification` | Hàng đợi email bền vững `notification_jobs`, worker gửi, mẫu email SMTP | `notification::api` (`NotificationCommands`, `NotificationRequest`, `NotificationKind`) |
| `audit` | Ghi trực tiếp sự kiện cùng giao dịch nghiệp vụ hoặc ghi riêng qua `recordOutcome`; tra cứu nhật ký và dọn sự kiện quá 90 ngày | `audit::api` (`AuditRecorder`, `AuditEvent`, `AuditOutcome`) |
| `workflows` | Use case cần nhiều module: tạo, sửa, hủy, liệt kê chuyến và tổng hợp số liệu Dashboard cho ADMIN; cung cấp dữ kiện sử dụng cho Catalogue | không công bố gì; không module nào được phụ thuộc vào nó |
| `platform` | Kernel kỹ thuật trung lập: `ApiException`/`ApiError` và xử lý lỗi HTTP, `Actor`, `PageQuery`, `TravelTime`, `PayloadCipher`, filter request ID, OpenAPI, `Clock`, bật scheduling | `platform::api` |

### Phụ thuộc được phép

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

Đồ thị phụ thuộc không có vòng. Có một chỗ phụ thuộc theo chiều ngược về mặt nghiệp vụ: Catalogue cần biết xe hay tuyến còn chuyến hay không. Chiều này đi qua SPI `CatalogueUsageGuard` do Catalogue định nghĩa và Workflows hiện thực ([ADR-003](phase-2/adr/ADR-003-catalogue-usage-guard.md)).

## 3.3. Sở hữu dữ liệu

| Bảng | Module sở hữu | Ghi chú |
|---|---|---|
| `trips`, `bookings`, `booking_idempotency` | core | `trips.seat_capacity` là sức chứa của chuyến, chốt khi gán xe ([ADR-004](phase-2/adr/ADR-004-trip-seat-capacity.md)) |
| `locations`, `routes`, `vehicles`, `bus_operators` | catalogue | Khóa ngoại từ `trips` vẫn giữ trong DB |
| `users`, `roles`, `email_verifications`, `password_resets`, `refresh_tokens` | identity | |
| `notification_jobs` | notification | Người nhận và dữ liệu được mã hóa AES-GCM |
| `audit.audit_log` | `audit` | Ghi sự kiện, tra cứu qua API quản trị và dọn lịch sử quá 90 ngày |

SQL của một module chỉ được nêu tên bảng của chính module đó. Dữ liệu của module khác được lấy qua hợp đồng và tham chiếu bằng ID. Luồng tìm chuyến ghép dữ liệu theo lô, không JOIN chéo module ([ADR-002](phase-2/adr/ADR-002-discovery-read-composition.md)).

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
    H->>H: BookingAdmission: giới hạn số yêu cầu đang xử lý theo chuyến và tổng, vượt thì 503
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
    BS-->>Client: 200 OK, CONFIRMED
```

- [Giữ ghế](phase-2/adr/ADR-012-booking-lifecycle.md) dùng một câu `UPDATE … RETURNING` có điều kiện, nên PostgreSQL là nơi duy nhất quyết định số ghế bán được.
  - Service kiểm tra lại giờ đi sau khi câu lệnh lấy được khóa.
  - Khi không giữ được ghế, service đọc dòng chuyến dưới khóa để phân biệt chuyến không tồn tại, không còn bán hay hết ghế.
- `BookingAdmission` kiểm soát số yêu cầu trước transaction. Mỗi JVM mặc định cho phép 8 yêu cầu giữ ghế đang xử lý, tối đa 4 trên một chuyến. Tối đa 128 yêu cầu có thể chờ. Bước chờ theo chuyến và bước chờ suất chung cùng dùng một hạn 500 ms, chưa chiếm kết nối DB của giao dịch đặt vé. Khi hàng đợi đầy hoặc quá hạn, API trả `503` kèm `Retry-After`. Xem [cách phân loại và đo tải](../load-tests/README.md#3-so-một-và-hai-backend-khi-tranh-ghế).
- Job `expireHolds` (mặc định 15 s, `booking.hold-expiry-interval-ms`) chuyển hold quá hạn sang `EXPIRED` và trả ghế trong một câu lệnh.
  - Job bỏ qua chuyến đang bị khóa (`SKIP LOCKED`) và an toàn khi chạy song song trên mọi instance.
  - Xác nhận một hold đã quá hạn bị từ chối (`HOLD_EXPIRED`) kể cả khi job chưa chạy.
  - Key idempotency quá 24 giờ được dọn mỗi 60 s.

### Tìm và xem chuyến: `GET /api/trips`, `GET /api/trips/{tripId}`

`TripDiscovery` lấy một trang chuyến từ Core (chỉ chuyến `SCHEDULED`, chưa khởi hành, còn ghế, sắp theo giờ đi), rồi bổ sung tên tuyến, địa điểm, loại xe và nhà xe từ Catalogue theo lô.

- Catalogue phục vụ phần thông tin hiển thị này từ một bản sao trong bộ nhớ, làm mới mỗi 30 s và bỏ ngay sau khi có thay đổi danh mục được commit ([ADR-008](phase-2/adr/ADR-008-catalogue-snapshot.md)).
- Ghế trống, giá và trạng thái luôn đọc từ DB. [ADR-002](phase-2/adr/ADR-002-discovery-read-composition.md#quyết-định) mô tả trường hợp cần đếm thêm tổng số chuyến để trả header phân trang.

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

Đăng nhập chia hai giai đoạn để không giữ connection trong lúc BCrypt chạy ([ADR-009](phase-2/adr/ADR-009-two-phase-login.md)):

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

Khi ADMIN hủy chuyến, `TripScheduling.cancel` (workflows) làm mọi việc trong **một transaction**:
- booking `HELD` → `CANCELLED`;
- booking `CONFIRMED` → `REFUND_PENDING`;
- trả ghế cho chuyến;
- ghi sự kiện audit `trip.cancelled`;
- enqueue một email `TRIP_CANCELLED` cho mỗi booking cần hoàn tiền, với email người nhận lấy qua `IdentityQueries`.

Email chỉ được gửi sau commit. Sau khi hoàn tiền ngoài hệ thống, ADMIN gọi `POST /api/admin/bookings/{id}/refund` để chuyển booking sang `REFUNDED`.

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
| Xác nhận, hủy booking | `BookingService.confirm` / `cancel` | chuyến → booking | trả ghế; audit khi ADMIN hủy |
| Hết hạn giữ chỗ | `BookingService.expireHolds` (job) | chuyến (`SKIP LOCKED`) → booking | trả ghế |
| Đánh dấu hoàn tiền | `BookingService.markRefunded` | booking | audit `booking.refunded` |
| Tạo chuyến | `TripScheduling.create` (workflows); Core dùng `MANDATORY` | tuyến → xe → chuyến | audit |
| Sửa chuyến | `TripScheduling.update` | chuyến → tuyến → xe | tính lại sức chứa khi đổi xe; audit |
| Hủy chuyến | `TripScheduling.cancel` | chuyến → booking | `REFUND_PENDING`, job email, audit |
| Sửa hoặc ngừng tuyến, xe, nhà xe | service của Catalogue | dòng danh mục, rồi hỏi `CatalogueUsageGuard` | audit |
| Đăng ký, gửi lại OTP, quên mật khẩu | service của Identity | tài khoản | challenge + job email (thay thế job cũ) |
| Xác minh email, đặt lại mật khẩu | adapter / service của Identity | tài khoản → challenge | lần sai vẫn được commit; đặt lại: hash mới, `token_version + 1`, audit |
| Đăng nhập, đổi mật khẩu | giai đoạn 2 của `AuthService.login` / `UserService.changePassword` | tài khoản (`FOR NO KEY UPDATE`) | refresh token hoặc hash mới, audit |
| Làm mới phiên | `AuthService.refresh` | tài khoản (`lockOwner`) | xoay vòng token; dùng lại token cũ thì thu hồi mọi phiên và ghi audit |

Quy tắc chung:

- **Thứ tự khóa:** chuyến luôn được khóa trước booking. Job bỏ qua chuyến đang bị khóa để xử lý ở lượt sau. Kết nối DB đặt `lock_timeout` (mặc định 3 s), nên chờ khóa quá lâu trả `503`.
- Worker gửi email sau commit, dùng `SKIP LOCKED` và lease. Thay đổi nghiệp vụ và nhật ký tương ứng cùng commit hoặc cùng rollback.
- Chỉ `JdbcAuditRecorder.recordOutcome` được dùng `REQUIRES_NEW` khi không có transaction hoặc trong `afterCompletion` theo ADR-006.
- Worker email dùng hai luồng của `deliveryScheduler`. Job giải phóng ghế, vòng đời chuyến và dọn dữ liệu phiên dùng `taskScheduler` riêng. Hai nhóm vẫn dùng chung pool kết nối DB ứng dụng khi thao tác trên DB này.

## 3.7. Bảo mật và xử lý lỗi

### Xác thực và phân quyền

- **Truy cập và vai trò.** `GUEST` dùng các API công khai trước khi đăng nhập. Hai vai trò tài khoản là `USER` và `ADMIN`. Tài khoản `ADMIN` được cấp ngoài hệ thống bằng SQL; không có API đổi vai trò ([ADR-007](phase-2/adr/ADR-007-super-admin-demotion.md)).
- **Quy tắc truy cập:** `SecurityConfig` khai báo quy tắc theo method và path. Quyền sở hữu booking được kiểm tra trong `BookingService`.
- **Access token:** JWT HS256, 15 phút, mang claim `ver`. `CurrentUserLoader` từ chối token khi `ver` khác `users.token_version`. Đăng xuất, đổi mật khẩu và đặt lại mật khẩu tăng `token_version`, nên mọi token cũ bị thu hồi ngay.
- **Refresh token:** chuỗi ngẫu nhiên 7 ngày, lưu dạng SHA-256 trong `refresh_tokens`, gửi qua cookie HttpOnly. Mỗi lần làm mới, token được xoay vòng. Xem [ADR-011](phase-2/adr/ADR-011-browser-sessions.md) về hạn phiên, CSRF và điều kiện thu hồi mọi phiên khi dùng lại token cũ.
- **TOTP (RFC 6238) cho ADMIN:** API quản trị yêu cầu 2FA đã xác nhận. Bước thiết lập (`/2fa/setup`) chỉ lưu secret chờ xác nhận; bước xác nhận (`/2fa/enable`) mới thu hồi phiên cũ khi kích hoạt hoặc thay thiết bị. Khôi phục qua script vận hành có audit. Secret mã hóa AES-GCM, mỗi bước 30 giây chỉ dùng được một lần.
- **Mật khẩu và OTP:** `BCryptPasswordHasher` băm SHA-256 trước BCrypt (`$sha256-bcrypt$`). `HmacVerificationCodeProvider` lưu OTP dưới dạng HMAC digest.
- **Giới hạn tần suất:**
  - `AuthRateLimitFilter` đếm riêng theo từng cặp IP và endpoint cho `register`, `login`, `refresh`, `verify-email`, `resend-verification`, `forgot-password` và `reset-password`. Ba endpoint `verify-email`, `reset-password` và `refresh` cùng dùng cấu hình `verifyLimit`, mặc định mỗi endpoint cho phép 20 yêu cầu trong 60 giây từ một IP.
  - `AuthController` và `UserController` giới hạn thêm theo tài khoản cho đăng nhập, đổi mật khẩu và thiết lập hoặc xác nhận 2FA.
  - Bộ đếm nằm trong bộ nhớ (`local`, mặc định) hoặc Redis (`AUTH_RATE_LIMIT_BACKEND=redis`, dùng chung giữa các instance). Redis lỗi thì trả `503`.
  - Compose chỉ tin `X-Forwarded-For` từ IP của Nginx.
- **Nhật ký kiểm toán:** module `audit` ghi đăng nhập, đăng xuất, làm mới phiên, đổi và đặt lại mật khẩu, thay đổi 2FA, thao tác quản trị chuyến, hủy booking của ADMIN, hoàn tiền và sửa tuyến, xe, nhà xe ([ADR-006](phase-2/adr/ADR-006-audit-schema.md)). Logger `security.audit` chỉ còn là log vận hành phụ.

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

## 3.8. Dữ liệu và triển khai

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

Thiết kế bảng, ràng buộc và index: [`02-database-design.md`](02-database-design.md).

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

## 3.9. Kiểm tra kiến trúc tự động

Các test sau chạy trong `mvn verify` của CI:

| Test | Kiểm tra |
|---|---|
| `ModularityTests` | Có đúng 8 module; `ApplicationModules.verify()`: không vòng, không truy cập `internal` của module khác, đúng danh sách phụ thuộc |
| `ArchitectureRulesTest` | Kiểm tra hợp đồng API, package gốc, phụ thuộc của Platform, ranh giới transaction và phân tách scheduler. Đối chiếu `@Table` và tham chiếu SQL tĩnh với module sở hữu bảng. |
| `FlywaySchemaIntegrationTest` | Đối chiếu danh sách bảng với schema thật sau khi chạy cả hai nhóm migration. |
| `GateRejectsViolationsTest` | Fixture cố tình vi phạm phải bị bắt: import `internal` chéo module, dùng hợp đồng ghi khi chỉ được đọc, vòng phụ thuộc, code ở package gốc, `REQUIRES_NEW`, SQL đọc bảng module khác |
| `@ApplicationModuleTest` | Khởi động độc lập từng module trong cả 8 module và giả lập các hợp đồng bên ngoài khi cần. |
| `ApiSurfaceTest` | Danh sách method + path của API khớp `src/test/resources/api-surface.txt` |
| `ErrorContractTest` | Status, mã lỗi, thông điệp, chi tiết và header của mọi exception API không đổi |

Sau khi đóng gói, CI chạy `load-tests/scripts/bbtest/architecture.py` trên JAR thực tế. Bộ kiểm tải dùng cùng phép kiểm tra. Khi thay đổi hợp đồng công khai, cập nhật `ALLOWED_PACKAGES` cùng với các khai báo `package-info.java`. Bộ quét SQL tĩnh không đảm bảo phát hiện mọi câu truy vấn dựng động.
