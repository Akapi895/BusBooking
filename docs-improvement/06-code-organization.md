# 6. Tổ chức mã nguồn

- [6.1. Tổng quan](#61-tổng-quan)
- [6.2. Cấu trúc thư mục](#62-cấu-trúc-thư-mục)
- [6.3. Từng module](#63-từng-module)
- [6.4. Đường đi của yêu cầu giữ ghế](#64-đường-đi-của-yêu-cầu-giữ-ghế)
- [6.5. Ánh xạ từ cấu trúc phân lớp trước đây](#65-ánh-xạ-từ-cấu-trúc-phân-lớp-trước-đây)
- [6.6. Kiểm thử](#66-kiểm-thử)
- [6.7. Gỡ lỗi backend bằng IDE](#67-gỡ-lỗi-backend-bằng-ide)

## 6.1. Tổng quan

BusBooking là một ứng dụng Java 21 / Spring Boot 4 duy nhất, tổ chức thành **chín module** theo nghiệp vụ. Spring Modulith kiểm tra ranh giới giữa các module (xem [03 §3.3.2](03-system-architecture.md#332-ranh-giới-module-module-boundaries) và [ADR-001](adr/ADR-001-adopt-modular-monolith.md#kiểm-soát-ranh-giới)). Bên trong mỗi module, mã nguồn vẫn theo phân lớp kết hợp ports và adapters.

Quy ước chung:

- **`<module>/package-info.java`:** khai báo `@ApplicationModule(allowedDependencies = …)`, là danh sách đóng các hợp đồng module được dùng.
- **`<module>/api/...`:** hợp đồng công bố (named interface). Mỗi package con có `package-info.java` với `@NamedInterface`. Hợp đồng nghiệp vụ dùng interface, record và enum. Riêng `platform::api` có thể công bố lớp tiện ích kỹ thuật dùng chung. Mọi API đều phải ẩn entity, repository và kiểu `internal`.
- **`<module>/internal/...`:** chi tiết hiện thực. Module khác không được import.
- **Lỗi nghiệp vụ:** kế thừa `platform.api.ApiException` (thường qua `BusinessException`) và tự mang status và mã lỗi HTTP.
- **Bean cấu hình:** khai báo trong `internal/config` hoặc class `*Config` của module. Use case không mang annotation Spring tùy tiện; một số service được tạo bằng `@Bean` để test dựng trực tiếp được.

## 6.2. Cấu trúc thư mục

```text
src/
├── main/
│   ├── java/com/example/busbooking/
│   │   ├── BusBookingApplication.java      # chỉ class khởi động ở package gốc; chế độ chỉ migrate (APP_MIGRATE_ONLY)
│   │   ├── reservation/
│   │   │   ├── api/{read, commands, coordination, reporting}
│   │   │   └── internal/
│   │   │       ├── booking/                # Booking, BookingService, BookingHolds, BookingAdmission, port, exception
│   │   │       ├── trip/                   # Trip, TripService, TripQueryService, TripRepository
│   │   │       ├── persistence/            # entity, Spring Data, adapter (giữ ghế bằng JdbcTemplate)
│   │   │       ├── inventory/              # SeatInventory, SeatCommitments
│   │   │       ├── scheduling/             # ReservationJobs
│   │   │       └── web/                    # BookingController, AdminBookingController, DTO
│   │   ├── catalogue/
│   │   │   ├── api/{read, coordination}
│   │   │   └── internal/{application, domain, port, persistence, web}
│   │   ├── discovery/
│   │   │   ├── api/                        # TripViews, TripView
│   │   │   └── internal/{application, web} # TripDiscovery, TripController
│   │   ├── identity/
│   │   │   ├── api/                        # IdentityQueries
│   │   │   └── internal/{application, config, domain, port, persistence, security, security/ratelimit, web}
│   │   ├── notification/
│   │   │   ├── api/                        # NotificationCommands, NotificationRequest, NotificationKind
│   │   │   └── internal/                   # hàng đợi, worker, sender SMTP
│   │   ├── audit/
│   │   │   ├── api/                        # AuditRecorder, AuditEvent, AuditOutcome
│   │   │   └── internal/                   # JdbcAuditRecorder, MigrationPreflight, AdminAuditController, AuditLogQuery, AuditRetentionJob
│   │   ├── reporting/
│   │   │   └── internal/{application, web} # DashboardQuery, AdminDashboardController
│   │   ├── workflows/
│   │   │   └── internal/{trip, catalogue, web} # TripScheduling, TripBackedUsageGuard, AdminTripController
│   │   └── platform/
│   │       ├── api/                        # ApiException, ApiError, Actor, PageQuery, TravelTime, PayloadCipher, filter
│   │       └── internal/{config, http}     # OpenAPI, Clock, scheduling, GlobalExceptionHandler
│   └── resources/
│       ├── application.properties, application-dev.properties, common-passwords.txt
│       └── db/
│           ├── migration/                  # Flyway V1–V5 (public + audit)
│           ├── catalogue/                  # R__demo_catalogue.sql (danh mục và chuyến demo, chỉ profile dev)
│           └── seed/                       # R__dev_seed_data.sql (tài khoản demo, chỉ profile dev)
└── test/java/com/example/busbooking/
    ├── api/            # HTTP, bề mặt API, hợp đồng lỗi
    ├── architecture/   # test kiến trúc và fixture vi phạm
    ├── audit/          # audit end-to-end
    ├── business/       # unit test use case
    ├── catalogue/      # khởi động riêng module Catalogue
    ├── data/           # persistence
    ├── discovery/      # khởi động riêng module Discovery
    ├── integration/    # tích hợp PostgreSQL thật, đồng thời
    ├── notification/   # hàng đợi và sender
    └── security/       # JWT, BCrypt, HMAC, rate limit
```

**Lưu ý về tên:**
- Port `OperatorRepository` của Catalogue do `BusOperatorRepositoryAdapter` hiện thực, kèm interface Spring Data `SpringDataBusOperatorRepository`.
- `workflows` quản lý chuyến qua `AdminTripController`. `reporting` cung cấp Dashboard qua `AdminDashboardController`.

## 6.3. Từng module

### Tra cứu theo Logical Component

[Chương 3](03-system-architecture.md#321-thành-phần-logic-logical-components) mô tả 27 trách nhiệm. Bảng này chỉ ra nơi bắt đầu đọc mã. Các hàng dùng chung lớp phản ánh cấu trúc hiện tại. Ví dụ, hai phạm vi tra cứu LC-19 và LC-20 đều dùng `BookingService`.

| Mã | Thành phần | Điểm vào hoặc lớp xử lý |
|---|---|---|
| LC-01 | Account Registration | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) |
| LC-02 | Account Verification | [`EmailVerificationService`](../src/main/java/com/example/busbooking/identity/internal/application/EmailVerificationService.java) |
| LC-03 | Account Profile | [`UserService`](../src/main/java/com/example/busbooking/identity/internal/application/UserService.java) |
| LC-04 | Authentication | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java), [`UserService`](../src/main/java/com/example/busbooking/identity/internal/application/UserService.java) |
| LC-05 | Authenticator Enrollment | [`TotpService`](../src/main/java/com/example/busbooking/identity/internal/application/TotpService.java) |
| LC-06 | Authorization | [`SecurityConfig`](../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java), [`JwtAuthenticationFilter`](../src/main/java/com/example/busbooking/identity/internal/security/JwtAuthenticationFilter.java) |
| LC-07 | Session Management | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java), [`JwtService`](../src/main/java/com/example/busbooking/identity/internal/security/JwtService.java) |
| LC-08 | Password Recovery | [`PasswordResetService`](../src/main/java/com/example/busbooking/identity/internal/application/PasswordResetService.java) |
| LC-09 | Location Lookup | [`LocationController`](../src/main/java/com/example/busbooking/catalogue/internal/web/LocationController.java), [`LocationService`](../src/main/java/com/example/busbooking/catalogue/internal/application/LocationService.java) |
| LC-10 | Trip Discovery | [`TripDiscovery`](../src/main/java/com/example/busbooking/discovery/internal/application/TripDiscovery.java) |
| LC-11 | Fleet Administration | [`OperatorService`](../src/main/java/com/example/busbooking/catalogue/internal/application/OperatorService.java), [`VehicleService`](../src/main/java/com/example/busbooking/catalogue/internal/application/VehicleService.java) |
| LC-12 | Route Network Administration | [`LocationService`](../src/main/java/com/example/busbooking/catalogue/internal/application/LocationService.java), [`RouteService`](../src/main/java/com/example/busbooking/catalogue/internal/application/RouteService.java) |
| LC-13 | Trip Scheduling | [`TripScheduling`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java), [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) |
| LC-14 | Trip Cancellation | [`TripScheduling`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java), [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) |
| LC-15 | Trip Lifecycle | [`ReservationJobs`](../src/main/java/com/example/busbooking/reservation/internal/scheduling/ReservationJobs.java), [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) |
| LC-16 | Booking Admission Control | [`BookingAdmission`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingAdmission.java), [`BookingHolds`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingHolds.java) |
| LC-17 | Seat Inventory | [`SeatInventory`](../src/main/java/com/example/busbooking/reservation/internal/inventory/SeatInventory.java), [`SeatCommitments`](../src/main/java/com/example/busbooking/reservation/internal/inventory/SeatCommitments.java), [`TripRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/TripRepositoryAdapter.java), [`BookingRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/BookingRepositoryAdapter.java) |
| LC-18 | Booking Hold Lifecycle | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`ReservationJobs`](../src/main/java/com/example/busbooking/reservation/internal/scheduling/ReservationJobs.java) |
| LC-19 | Personal Booking Inquiry | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`BookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingController.java) |
| LC-20 | Administrative Booking Inquiry | [`AdminBookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/AdminBookingController.java), [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) |
| LC-21 | Booking Cancellation | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) |
| LC-22 | Refund Tracking | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`AdminBookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/AdminBookingController.java) |
| LC-23 | OTP Email Delivery | [`NotificationJobs`](../src/main/java/com/example/busbooking/notification/internal/NotificationJobs.java), [`SmtpEmailVerificationSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpEmailVerificationSender.java), [`SmtpPasswordResetSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpPasswordResetSender.java) |
| LC-24 | Event Email Delivery | [`NotificationDeliveryWorker`](../src/main/java/com/example/busbooking/notification/internal/NotificationDeliveryWorker.java), [`SmtpTripCancellationSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpTripCancellationSender.java) |
| LC-25 | Audit Logging | [`JdbcAuditRecorder`](../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java), [`AuditRetentionJob`](../src/main/java/com/example/busbooking/audit/internal/AuditRetentionJob.java) |
| LC-26 | Audit Inquiry | [`AdminAuditController`](../src/main/java/com/example/busbooking/audit/internal/AdminAuditController.java), [`AuditLogQuery`](../src/main/java/com/example/busbooking/audit/internal/AuditLogQuery.java) |
| LC-27 | Dashboard Reporting | [`AdminDashboardController`](../src/main/java/com/example/busbooking/reporting/internal/web/AdminDashboardController.java), [`DashboardQuery`](../src/main/java/com/example/busbooking/reporting/internal/application/DashboardQuery.java) |

`platform` cung cấp [`TravelTime`](../src/main/java/com/example/busbooking/platform/api/TravelTime.java) cho BR-20 và [`PayloadCipher`](../src/main/java/com/example/busbooking/platform/api/PayloadCipher.java) cho dữ liệu cần mã hóa và [`JobMonitor`](../src/main/java/com/example/busbooking/platform/api/JobMonitor.java) để theo dõi tác vụ nền. Xem [hợp đồng được phép sử dụng](03-system-architecture.md#333-phụ-thuộc-giữa-các-module-module-dependencies).

### Reservation

| Package | Nội dung chính |
|---|---|
| `api.read` | `TripReadQueries` (tìm chuyến còn bán, xem một chuyến, danh sách cho quản trị), `TripSnapshot`, `TripStatus` |
| `api.commands` | `TripCommands` (tạo, sửa, hủy chuyến), `SaveTripCommand`, `AssignedVehicle`, `TripCancellation` |
| `api.coordination` | `TripUsageQueries`: xe hoặc tuyến có còn chuyến hay không |
| `api.reporting` | `BookingStatistics` cung cấp số chuyến và vé theo trạng thái cho Dashboard. `JdbcBookingStatistics` trong `internal.persistence` thực hiện truy vấn. |
| `internal.booking` | `BookingService` (giữ, xác nhận, hủy, hoàn tiền, hết hạn, idempotency), `BookingHolds` + `BookingAdmission` (hàng đợi đầy hoặc hết hạn chờ gây `BookingBusyException` → 503), `PassengerDetailsPolicy`, port `BookingRepository`, `BookingIdempotencyRepository` |
| `internal.trip` | `TripService` (hiện thực `TripCommands`, job vòng đời), `TripQueryService` (hiện thực hai hợp đồng đọc), port `TripRepository` |
| `internal.inventory` | `SeatInventory` cho phép giữ, khóa và trả ghế. `SeatCommitments` cung cấp số ghế đã cam kết và xử lý vé khi hủy chuyến. ArchUnit chặn phụ thuộc trực tiếp giữa `internal.trip` và `internal.booking`. |
| `internal.persistence` | `TripRepositoryAdapter` (giữ ghế bằng `UPDATE … RETURNING` qua `JdbcTemplate`), `BookingRepositoryAdapter`, `BookingIdempotencyRepositoryAdapter`, entity và mapper |
| `internal.scheduling` | `ReservationJobs`: chỉ là trigger, mọi quyết định nằm ở use case |
| `internal.web` | `BookingController`, `AdminBookingController`, DTO booking |

### Catalogue

- **`application`:**
  - `LocationService`, `OperatorService`, `RouteService`, `VehicleService`: CRUD và luật "đang được dùng";
  - `CatalogueReadService` hiện thực `CatalogueQueries` để đọc theo lô.
  - `CatalogueSnapshot` quản lý hai bản sao độc lập cho danh sách địa điểm và thông tin tuyến, xe. Chỉ mục theo điểm đi, điểm đến và cặp điểm được dựng lại cùng dữ liệu tuyến. `JdbcCatalogueRevisions` đọc phiên bản chung từ PostgreSQL. `LocalSnapshot` xử lý TTL, đồng bộ khi nạp lại và ghi chỉ số Micrometer.
  - các command `Save*Command`.
- **`domain`:** `Location`, `Operator`, `Route`, `Vehicle`, enum trạng thái, exception (`Duplicate*`, `*InUseException`, `VehicleIdentityLockedException`…).
- **`port` / `persistence` / `web`:** repository port và adapter JPA; `LocationController` công khai; các `Admin*Controller` cùng DTO.
- `internal.persistence.TripResourceLocks` hiện thực `TripResources`, chỉ đọc ID, trạng thái và sức chứa cần thiết khi khóa tuyến và xe.
- `api.read.CatalogueStatistics` cung cấp số lượng địa điểm, nhà xe, tuyến và phương tiện. `internal.persistence.JdbcCatalogueStatistics` thực hiện truy vấn.

### Discovery

- `TripDiscovery` hiện thực `TripViews` để ghép `TripSnapshot` của Reservation với `RouteSummary` và `VehicleSummary` của Catalogue theo lô.
- `BookingTripViews` thuộc `reservation::read`. `TripDiscovery` ánh xạ trực tiếp sang `BookingTripSummary` cho lịch sử vé, bỏ qua bước tạo `TripView`.
- `PublicReadWarmup` gọi API đọc công khai qua loopback trước khi Spring Boot báo sẵn sàng.
- `TripController` phục vụ `GET /api/trips` và `GET /api/trips/{tripId}`. Danh sách với `compact=true` dùng `TripListItem` sau khi chia sẻ kết quả truy vấn.

### Identity

| Package | Nội dung chính |
|---|---|
| `application` | `AuthService` (đăng ký, đăng nhập hai giai đoạn, làm mới phiên với hạn riêng cho ADMIN, đăng xuất, job dọn refresh token và tài khoản chưa xác minh quá 7 ngày), `EmailVerificationService`, `PasswordResetService`, `UserService` (hồ sơ, đổi mật khẩu), `TotpService`, `IdentityQueryService` (hiện thực `IdentityQueries`), `AuthInputPolicy`, `AccountRef` (tham chiếu email đã băm cho audit) |
| `domain` | `User`, `Role`, `RoleName` (`USER`, `ADMIN`), `UserStatus`, exception xác thực |
| `port` | `UserRepository`, `RoleRepository`, `RefreshTokenRepository`, `EmailVerificationRepository`, `PasswordResetRepository`, `TotpRepository`, `PasswordHasher`, `TokenProvider`, `TotpProvider`, `VerificationCodeProvider` |
| `persistence` | Adapter JPA cho tài khoản và vai trò; adapter `JdbcTemplate` cho OTP, đặt lại mật khẩu, refresh token, TOTP |
| `security` | `SecurityConfig`, `JwtAuthenticationFilter`, `JwtService`, `CurrentUserLoader`, `BCryptPasswordHasher`, `HmacVerificationCodeProvider`, `Rfc6238TotpProvider`, `AuthSessionCookies`, handler lỗi JSON, `JsonCorsProcessor` |
| `security.ratelimit` | `AuthRateLimitFilter`, `AuthRequestRateLimiter` (bộ nhớ), `RedisAuthRateLimiter`, `LoginThrottledException` |
| `web`, `config` | `AuthController`, `UserController`, DTO, `AuthField` và validator. `RateLimitedResponses` mô tả mã lỗi giới hạn tần suất. `SessionOpenApiConfig` mô tả cookie và CSRF theo cấu hình phiên. Các cấu hình khác gồm `AuthConfig`, `UserConfig` và `EmailVerificationConfig`. |

### Notification

- `NotificationCommands` có hai hiện thực, chọn theo `auth.email-outbox.enabled`:
  - `OutboxNotifications` (mặc định) ghi `notification_jobs` qua `NotificationJobs`, gom thông báo hủy chuyến theo lô trong cùng giao dịch.
  - `DirectNotifications` (profile test): gửi ngay sau commit.
- `NotificationDeliveryWorker` claim job và gọi `NotificationDispatcher`.
- `NotificationDispatcher` chọn sender SMTP theo loại: `SmtpEmailVerificationSender`, `SmtpPasswordResetSender`, `SmtpTripCancellationSender`.
- `PayloadCodec` mã hóa người nhận và dữ liệu bằng `PayloadCipher`.

### Audit

- `JdbcAuditRecorder` hiện thực `AuditRecorder` và ghi thẳng vào `audit.audit_log` bằng `JdbcTemplate`.
- `record` yêu cầu giao dịch đang mở. `recordOutcome` dùng giao dịch riêng, ghi ngay khi không có đồng bộ giao dịch hoặc qua `afterCompletion` sau commit hay rollback. Xem [ADR-006](adr/ADR-006-isolate-audit-schema.md) để phân biệt các trường hợp `DENIED`.
- `AdminAuditController` gọi `AuditLogQuery` để phân trang và lọc sự kiện. `AuditRetentionJob` gọi hàm `audit.prune_expired()` của V5.
- `MigrationPreflight` kiểm tra kết nối và quyền cho Flyway và runtime trên cùng một PostgreSQL. Sau migration, kiểm tra thêm role ứng dụng không có `UPDATE` trên `users.role_id`.

### Workflows

| Lớp | Trách nhiệm |
|---|---|
| [`AdminTripController`](../src/main/java/com/example/busbooking/workflows/internal/web/AdminTripController.java) | Nhận yêu cầu tại `/api/admin/trips`. Đọc danh sách qua `TripReadQueries`, chuyển lệnh ghi cho `TripScheduling` và dùng `TripViews` để bổ sung thông tin tuyến, xe cho phản hồi. |
| [`TripRequest`](../src/main/java/com/example/busbooking/workflows/internal/web/TripRequest.java) | Chuyển dữ liệu tạo hoặc sửa chuyến thành `SaveTripCommand`. |
| [`TripScheduling`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) | Mở giao dịch cho từng lệnh tạo, sửa hoặc hủy chuyến. Khi sửa, `TripCommands.update` khóa chuyến một lần rồi gọi hàm phân công để khóa tuyến và xe. Khi hủy, ghi nhật ký và xếp thư theo lô. |
| [`TripBackedUsageGuard`](../src/main/java/com/example/busbooking/workflows/internal/catalogue/TripBackedUsageGuard.java) | Hiện thực `CatalogueUsageGuard` bằng cách gọi `TripUsageQueries`. `catalogue` quyết định có cho phép sửa danh mục hay không. |

Xem [thứ tự khóa và ranh giới điều phối](adr/ADR-003-enforce-catalogue-usage-rules.md#quyết-định-decision).

### Reporting

- `AdminDashboardController` nhận `GET /api/admin/dashboard/summary` và gọi `DashboardQuery.summary()`.
- `DashboardQuery` gọi `CatalogueStatistics.totals()` và `BookingStatistics.byStatus()` trong giao dịch chỉ đọc `REPEATABLE_READ`. Mỗi module tự đếm trên các bảng mình quản lý.

### Platform

- **`api`:**
  - `ApiException`, `ApiError`, `BusinessException`, `ForbiddenOperationException`, `ResourceNotFoundException`;
  - `ErrorResponse`, `ApiErrorWriter`, `ApiExceptionBoundaryFilter`, `RequestCorrelationFilter`;
  - `Actor`, `PageQuery`, `TravelTime`, `PayloadCipher`, `MessageResponse`.
- **`internal`:** `GlobalExceptionHandler`, `ApiErrorController`, `OpenApiConfig`, `TimeConfig` (bean `Clock` UTC), `SchedulingConfig` (chỉ bật `@EnableScheduling` khi không chạy chế độ chỉ migrate).

## 6.4. Đường đi của yêu cầu giữ ghế

```mermaid
flowchart TD
    A["reservation.internal.web.BookingController"] --> B["reservation.internal.booking.BookingHolds"]
    B --> AD["LC-16 · BookingAdmission"]
    B -->|Đã nhận yêu cầu| C["LC-17, LC-18 · BookingService"]
    C -->|"gọi interface"| D["reservation.internal.booking.BookingRepository"]
    C -->|"gọi interface"| T["reservation.internal.inventory.SeatInventory"]
    E["reservation.internal.persistence.BookingRepositoryAdapter"] -.->|implements| D
    F["reservation.internal.persistence.TripRepositoryAdapter"] -.->|implements| T
    E --> G["SpringDataBookingRepository + BookingPersistenceMapper"]
    F -->|"JdbcTemplate: UPDATE … RETURNING"| DB[("PostgreSQL")]
    G --> DB
```

`BookingController` nhận `POST /api/bookings` và chuyển yêu cầu cho `BookingHolds`. Lớp này xin chỗ qua `BookingAdmission` trước khi mở giao dịch. Khi chưa có suất, yêu cầu có thể chờ trong [giới hạn của instance](05-api-design.md#534-booking). Nếu hàng đợi đầy hoặc hết hạn chờ, API trả `503` kèm `Retry-After`.

Trong giao dịch, `BookingService.create` kiểm tra yêu cầu, giữ khóa chống trùng nếu có, cập nhật tồn ghế và lưu vé qua các repository. Đối chiếu [thứ tự khóa](03-system-architecture.md#343-kiểm-soát-đồng-thời-concurrency-control) với [hợp đồng HTTP](05-api-design.md#534-booking) khi sửa luồng này.

## 6.5. Ánh xạ từ cấu trúc phân lớp trước đây

Trước khi tách module, code được chia theo lớp kỹ thuật. Bảng sau giúp tìm lại vị trí mới:

| Trước đây | Nay |
|---|---|
| `api/controller`, `api/dto`, `api/mapper` | `<module>/internal/web` của module sở hữu tài nguyên (chuyến quản trị ở `workflows/internal/web`) |
| `business/service`, `business/command`, `business/result` | `<module>/internal/application` (Reservation: `internal/booking`, `internal/trip`) |
| `business/port/*` | `<module>/internal/port` hoặc các hợp đồng nội bộ trong `reservation/internal/{booking,trip,inventory}` |
| `domain/model`, `domain/enums`, `domain/exception` | `<module>/internal/domain`; kiểu dùng chung giữa module nằm trong `api/` |
| `data/adapter`, `data/entity`, `data/mapper`, `data/repository` | `<module>/internal/persistence` |
| `security`, `security/ratelimit` | `identity/internal/security` |
| `notification` | `notification/internal` |
| `config`, `exception` | `platform/internal` hoặc `<module>/internal/config`; lỗi chung ở `platform/api` |

Sơ đồ module (PlantUML và module canvas) được sinh lại vào `target/spring-modulith-docs` mỗi lần chạy `ModularityTests`.

## 6.6. Kiểm thử

| Nhóm | Ví dụ class |
|---|---|
| Kiến trúc | `ModularityTests`, `ArchitectureRulesTest`, `GateRejectsViolationsTest`, `ReservationModuleTest`, `ReportingModuleTest`, `CatalogueModuleTest`, `DiscoveryModuleTest` |
| Hợp đồng HTTP | `ApiSurfaceTest`, `OpenApiConsoleContractTest`, `ErrorContractTest`, `AuthHttpIntegrationTest`, `BookingControllerTest`, `BookingAdmissionTest`, `AuthRateLimitHttpTest`, `ProfileAndRolesIntegrationTest`, `ActuatorIntegrationTest` |
| Use case (unit) | `BookingServiceTest`, `AdminBookingServiceTest`, `TripServiceTest`, `AdminTripServiceTest`, `AuthServiceTest`, `TotpServiceTest`, `UserServiceTest`, các `*ServiceTest` của Catalogue, `CatalogueSnapshotTest` |
| Persistence | `AuthPersistenceIntegrationTest`, `TripRepositoryAdapterTest` |
| Tích hợp và đồng thời | `TripBookingIntegrationTest` (tranh ghế cuối, hủy song song, hết hạn chạy trên nhiều instance cùng lúc xác nhận), `LoginConcurrencyIntegrationTest`, `ReservationCatalogWorkflowIntegrationTest`, `AdminManagementIntegrationTest`, `PasswordResetIntegrationTest`, `AdminSessionHardeningIntegrationTest` (khóa TOTP, hạn phiên ADMIN), `AuthServiceIntegrationTest`, `JwtAuthIntegrationTest`, `FlywaySchemaIntegrationTest` |
| Audit và Notification | `AuditTrailIntegrationTest`, `AuditFailureRollsBackChangeIntegrationTest`, `NotificationQueueIntegrationTest`, `SmtpTripCancellationSenderTest`, `SmtpEmailVerificationSenderTest` |
| Security | `JwtServiceTest`, `JwtAuthenticationFilterTest`, `CurrentUserLoaderTest`, `BCryptPasswordHasherTest`, `HmacVerificationCodeProviderTest`, `AuthRequestRateLimiterTest`, `RedisRateLimitIntegrationTest` |

- **Điều kiện chạy:**
  - Test tích hợp cần một PostgreSQL 16 riêng cho test (xem [mục 8.7](08-verification-and-validation.md#chạy-lại-các-kiểm-tra-tự-động)).
  - `RedisRateLimitIntegrationTest` chỉ chạy khi có Redis loopback (`TEST_REDIS_PORT`).
  - Các `*SmokeIT` không nằm trong lần chạy mặc định.
- Xem [đối chiếu Java với schema và các lỗi PostgreSQL](08-verification-and-validation.md#đối-chiếu-java-với-schema). Bộ công cụ [kiểm tải](../load-tests/README.md) chạy riêng ngoài Maven.

## 6.7. Gỡ lỗi backend bằng IDE

Mở dự án Maven trong IDE và chọn JDK 21. Để chạy đầy đủ giao diện qua Nginx, xem [Local Deployment](07-deployment-and-operations.md#73-local-deployment).

1. Chuẩn bị PostgreSQL và Mailpit trên Windows.

   - Cấu hình `.env` theo [hướng dẫn Docker Compose](07-deployment-and-operations.md#docker-compose).
   - Dừng backend trong Compose để tránh chạy hai tiến trình xử lý tác vụ.
   - Chạy Mailpit riêng để IDE truy cập SMTP trên cổng `1025`.

   ```powershell
   docker compose stop backend
   docker compose up -d postgres
   docker run -d --name busbooking-auth-mailpit `
     -p 127.0.0.1:1025:1025 -p 127.0.0.1:8025:8025 axllent/mailpit:v1.21
   ```

   Nếu container Mailpit riêng đã tồn tại, dùng `docker start busbooking-auth-mailpit`.

2. Khai báo biến môi trường trong cấu hình chạy của IDE theo [.env.example](../.env.example).

   - **Mật khẩu PostgreSQL** — `DB_PASSWORD`, `DB_MIGRATION_PASSWORD`.
   - **Khóa bí mật** — Dùng lại `JWT_SECRET`, `EMAIL_OTP_SECRET`, `OTP_OUTBOX_SECRET` của môi trường tương ứng.

   ```dotenv
   SPRING_PROFILES_ACTIVE=dev
   DB_URL=jdbc:postgresql://localhost:5435/busbooking_dev_fresh
   DB_USERNAME=busbooking_app
   DB_MIGRATION_USERNAME=busbooking_user
   SMTP_HOST=127.0.0.1
   SMTP_PORT=1025
   SMTP_AUTH=false
   SMTP_STARTTLS=false
   ```

3. Cấu hình trình gỡ lỗi.

   | Thuộc tính | Giá trị |
   |---|---|
   | Main class | `com.example.busbooking.BusBookingApplication` |
   | VM options | `-Duser.timezone=Asia/Ho_Chi_Minh` |

4. Đặt breakpoint trong phương thức cần kiểm tra và chọn **Debug**.
5. Gọi API tương ứng, ví dụ `GET http://localhost:8085/api/locations` để kiểm tra luồng tra cứu địa điểm.

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 07 · Triển khai và vận hành](07-deployment-and-operations.md)
