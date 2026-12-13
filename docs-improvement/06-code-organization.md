# 6. Tổ chức mã nguồn

[Tổng quan](#61-tổng-quan) · [Cấu trúc thư mục](#62-cấu-trúc-thư-mục) · [Từng module](#63-từng-module) · [Đường đi của yêu cầu giữ ghế](#64-đường-đi-của-yêu-cầu-giữ-ghế) · [Đối chiếu Phase 1](#65-ánh-xạ-từ-cấu-trúc-phân-lớp-trước-đây) · [Kiểm thử](#66-kiểm-thử)

## 6.1. Tổng quan

BusBooking là một ứng dụng Java 21 / Spring Boot 4 duy nhất, tổ chức thành **tám module** theo nghiệp vụ. Spring Modulith kiểm tra ranh giới giữa các module (xem [03 §3.2.2](03-system-architecture.md#322-trách-nhiệm-và-hợp-đồng-của-module-responsibilities) và [ADR-001](adr/ADR-001-adopt-modular-monolith.md#kiểm-soát-ranh-giới)). Bên trong mỗi module, mã nguồn vẫn theo phân lớp kết hợp ports và adapters.

Quy ước chung:

- **`<module>/package-info.java`:** khai báo `@ApplicationModule(allowedDependencies = …)`, là danh sách đóng các hợp đồng module được dùng.
- **`<module>/api/...`:** hợp đồng công bố (named interface). Mỗi package con có `package-info.java` với `@NamedInterface`. Hợp đồng chỉ chứa interface, record và enum, không lộ entity, repository hay kiểu `internal`.
- **`<module>/internal/...`:** chi tiết hiện thực. Module khác không được import.
- **Lỗi nghiệp vụ:** kế thừa `platform.api.ApiException` (thường qua `BusinessException`) và tự mang status và mã lỗi HTTP.
- **Bean cấu hình:** khai báo trong `internal/config` hoặc class `*Config` của module. Use case không mang annotation Spring tùy tiện; một số service được tạo bằng `@Bean` để test dựng trực tiếp được.

## 6.2. Cấu trúc thư mục

```text
src/
├── main/
│   ├── java/com/example/busbooking/
│   │   ├── BusBookingApplication.java      # chỉ class khởi động ở package gốc
│   │   ├── core/
│   │   │   ├── api/{read, commands, coordination, reporting}
│   │   │   └── internal/
│   │   │       ├── booking/                # Booking, BookingService, BookingHolds, BookingAdmission, port, exception
│   │   │       ├── trip/                   # Trip, TripService, TripQueryService, TripRepository
│   │   │       ├── persistence/            # entity, Spring Data, adapter (giữ ghế bằng JdbcTemplate)
│   │   │       ├── scheduling/             # CoreJobs: trigger các job nền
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
│   │   ├── workflows/
│   │   │   └── internal/{trip, catalogue, web} # TripScheduling, TripBackedUsageGuard, AdminTripController, AdminDashboardController
│   │   └── platform/
│   │       ├── api/                        # ApiException, ApiError, Actor, PageQuery, TravelTime, PayloadCipher, filter
│   │       └── internal/{config, http}     # OpenAPI, Clock, scheduling, GlobalExceptionHandler
│   └── resources/
│       ├── application.properties, application-dev.properties, application-test.properties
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
- Các controller quản trị được chia theo tài nguyên. `workflows` chứa `AdminTripController` và `AdminDashboardController` vì quản lý chuyến và tổng hợp Dashboard cần phối hợp nhiều module.

## 6.3. Từng module

### Core

| Package | Nội dung chính |
|---|---|
| `api.read` | `TripReadQueries` (tìm chuyến còn bán, xem một chuyến, danh sách cho quản trị), `TripSnapshot`, `TripStatus` |
| `api.commands` | `TripCommands` (tạo, sửa, hủy, khóa chuyến), `SaveTripCommand`, `AssignedVehicle`, `TripCancellation` |
| `api.coordination` | `TripUsageQueries`: xe hoặc tuyến có còn chuyến hay không |
| `api.reporting` | `BookingStatistics` cung cấp số chuyến và vé theo trạng thái cho Dashboard. `JdbcBookingStatistics` trong `internal.persistence` thực hiện truy vấn. |
| `internal.booking` | `BookingService` (giữ, xác nhận, hủy, hoàn tiền, hết hạn, idempotency), `BookingHolds` + `BookingAdmission` (hàng đợi đầy hoặc hết hạn chờ gây `BookingBusyException` → 503), `PassengerDetailsPolicy`, port `BookingRepository`, `BookingIdempotencyRepository` |
| `internal.trip` | `TripService` (hiện thực `TripCommands`, job vòng đời), `TripQueryService` (hiện thực hai hợp đồng đọc), port `TripRepository` |
| `internal.persistence` | `TripRepositoryAdapter` (giữ ghế bằng `UPDATE … RETURNING` qua `JdbcTemplate`), `BookingRepositoryAdapter`, `BookingIdempotencyRepositoryAdapter`, entity và mapper |
| `internal.scheduling` | `CoreJobs`: chỉ là trigger, mọi quyết định nằm ở use case |
| `internal.web` | `BookingController`, `AdminBookingController`, DTO booking |

### Catalogue

- **`application`:**
  - `LocationService`, `OperatorService`, `RouteService`, `VehicleService`: CRUD và luật "đang được dùng";
  - `CatalogueReadService`: hiện thực `CatalogueQueries` và `TripResources`;
  - `CatalogueSnapshot`: bản sao hiển thị trong bộ nhớ;
  - các command `Save*Command`.
- **`domain`:** `Location`, `Operator`, `Route`, `Vehicle`, enum trạng thái, exception (`Duplicate*`, `*InUseException`, `VehicleIdentityLockedException`…).
- **`port` / `persistence` / `web`:** repository port và adapter JPA; `LocationController` công khai; các `Admin*Controller` cùng DTO.
- `api.read.CatalogueStatistics` cung cấp số lượng địa điểm, nhà xe, tuyến và phương tiện. `internal.persistence.JdbcCatalogueStatistics` thực hiện truy vấn.

### Discovery

`TripDiscovery` hiện thực `TripViews`: ghép `TripSnapshot` của Core với `RouteSummary`/`VehicleSummary` của Catalogue theo lô. `TripController` phục vụ `GET /api/trips` và `GET /api/trips/{tripId}`.

### Identity

| Package | Nội dung chính |
|---|---|
| `application` | `AuthService` (đăng ký, đăng nhập hai giai đoạn, làm mới phiên, đăng xuất, job dọn refresh token), `EmailVerificationService`, `PasswordResetService`, `UserService` (hồ sơ, đổi mật khẩu), `TotpService`, `IdentityQueryService` (hiện thực `IdentityQueries`), `AuthInputPolicy`, `AccountRef` (tham chiếu email đã băm cho audit) |
| `domain` | `User`, `Role`, `RoleName` (`USER`, `ADMIN`), `UserStatus`, exception xác thực |
| `port` | `UserRepository`, `RoleRepository`, `RefreshTokenRepository`, `EmailVerificationRepository`, `PasswordResetRepository`, `TotpRepository`, `PasswordHasher`, `TokenProvider`, `TotpProvider`, `VerificationCodeProvider` |
| `persistence` | Adapter JPA cho tài khoản và vai trò; adapter `JdbcTemplate` cho OTP, đặt lại mật khẩu, refresh token, TOTP |
| `security` | `SecurityConfig`, `JwtAuthenticationFilter`, `JwtService`, `CurrentUserLoader`, `BCryptPasswordHasher`, `HmacVerificationCodeProvider`, `Rfc6238TotpProvider`, `AuthSessionCookies`, handler lỗi JSON, `JsonCorsProcessor` |
| `security.ratelimit` | `AuthRateLimitFilter`, `AuthRequestRateLimiter` (bộ nhớ), `RedisAuthRateLimiter`, `LoginThrottledException` |
| `web`, `config` | `AuthController`, `UserController`, DTO, `AuthField` và validator. `RateLimitedResponses` mô tả mã lỗi giới hạn tần suất. `SessionOpenApiConfig` mô tả cookie và CSRF theo cấu hình phiên. Các cấu hình khác gồm `AuthConfig`, `UserConfig` và `EmailVerificationConfig`. |

### Notification

- `NotificationCommands` có hai hiện thực, chọn theo `auth.email-outbox.enabled`:
  - `OutboxNotifications` (mặc định): ghi `notification_jobs` qua `NotificationJobs`;
  - `DirectNotifications` (profile test): gửi ngay sau commit.
- `NotificationDeliveryWorker` claim job và gọi `NotificationDispatcher`.
- `NotificationDispatcher` chọn sender SMTP theo loại: `SmtpEmailVerificationSender`, `SmtpPasswordResetSender`, `SmtpTripCancellationSender`.
- `PayloadCodec` mã hóa người nhận và dữ liệu bằng `PayloadCipher`.

### Audit

- `JdbcAuditRecorder` hiện thực `AuditRecorder` và ghi thẳng vào `audit.audit_log` bằng `JdbcTemplate`.
- `record` yêu cầu giao dịch đang mở. `recordOutcome` dùng giao dịch riêng, ghi ngay khi không có đồng bộ giao dịch hoặc qua `afterCompletion` sau commit hay rollback. Xem [ADR-006](adr/ADR-006-isolate-audit-schema.md) để phân biệt các trường hợp `DENIED`.
- `AdminAuditController` gọi `AuditLogQuery` để phân trang và lọc sự kiện. `AuditRetentionJob` gọi hàm `audit.prune_expired()` của V5.
- `MigrationPreflight` kiểm tra kết nối và quyền cho Flyway và runtime trên cùng một PostgreSQL.

### Workflows

- `TripScheduling`: tạo, sửa, hủy chuyến trong một transaction, khóa tài nguyên Catalogue qua `TripResources`, enqueue email hủy chuyến.
- `TripBackedUsageGuard`: hiện thực SPI `CatalogueUsageGuard` bằng `TripUsageQueries`.
- `AdminDashboardController` ghép kết quả từ `catalogue::read` (`CatalogueStatistics`) và `core::reporting` (`BookingStatistics`) tại `GET /api/admin/dashboard/summary`. Mỗi module chỉ đếm trên các bảng mình quản lý.
- `AdminTripController` phân trang `GET /api/admin/trips` tại DB trước khi bổ sung thông tin tuyến và phương tiện.

### Platform

- **`api`:**
  - `ApiException`, `ApiError`, `BusinessException`, `ForbiddenOperationException`, `ResourceNotFoundException`;
  - `ErrorResponse`, `ApiErrorWriter`, `ApiExceptionBoundaryFilter`, `RequestCorrelationFilter`;
  - `Actor`, `PageQuery`, `TravelTime`, `PayloadCipher`, `MessageResponse`.
- **`internal`:** `GlobalExceptionHandler`, `ApiErrorController`, `OpenApiConfig`, `TimeConfig` (bean `Clock` UTC), `SchedulingConfig`.

## 6.4. Đường đi của yêu cầu giữ ghế

```mermaid
flowchart TD
    A["core.internal.web.BookingController"] --> B["core.internal.booking.BookingHolds"]
    B --> C["core.internal.booking.BookingService"]
    C -->|"gọi interface"| D["core.internal.booking.BookingRepository"]
    C -->|"gọi interface"| T["core.internal.trip.TripRepository"]
    E["core.internal.persistence.BookingRepositoryAdapter"] -.->|implements| D
    F["core.internal.persistence.TripRepositoryAdapter"] -.->|implements| T
    E --> G["SpringDataBookingRepository + BookingPersistenceMapper"]
    F -->|"JdbcTemplate: UPDATE … RETURNING"| DB[("PostgreSQL")]
    G --> DB
```

`BookingController` nhận `POST /api/bookings` và chuyển yêu cầu cho `BookingHolds`. Lớp này xin chỗ qua `BookingAdmission` trước khi mở giao dịch. Khi chưa có suất, yêu cầu có thể chờ trong [giới hạn của instance](05-api-design.md#534-booking). Nếu hàng đợi đầy hoặc hết hạn chờ, API trả `503` kèm `Retry-After`.

Trong giao dịch, `BookingService.create` kiểm tra yêu cầu, giữ khóa chống trùng nếu có, cập nhật tồn ghế và lưu vé qua các repository. Đối chiếu [thứ tự khóa](03-system-architecture.md#36-ranh-giới-transaction-và-thứ-tự-khóa) với [hợp đồng HTTP](05-api-design.md#534-booking) khi sửa luồng này.

## 6.5. Ánh xạ từ cấu trúc phân lớp trước đây

Trước khi tách module, code được chia theo lớp kỹ thuật. Bảng sau giúp tìm lại vị trí mới:

| Trước đây | Nay |
|---|---|
| `api/controller`, `api/dto`, `api/mapper` | `<module>/internal/web` của module sở hữu tài nguyên (chuyến quản trị ở `workflows/internal/web`) |
| `business/service`, `business/command`, `business/result` | `<module>/internal/application` (Core: `internal/booking`, `internal/trip`) |
| `business/port/*` | `<module>/internal/port` (Core: cùng package với use case) |
| `domain/model`, `domain/enums`, `domain/exception` | `<module>/internal/domain`; kiểu dùng chung giữa module nằm trong `api/` |
| `data/adapter`, `data/entity`, `data/mapper`, `data/repository` | `<module>/internal/persistence` |
| `security`, `security/ratelimit` | `identity/internal/security` |
| `notification` | `notification/internal` |
| `config`, `exception` | `platform/internal` hoặc `<module>/internal/config`; lỗi chung ở `platform/api` |

Sơ đồ module (PlantUML và module canvas) được sinh lại vào `target/spring-modulith-docs` mỗi lần chạy `ModularityTests`.

## 6.6. Kiểm thử

| Nhóm | Ví dụ class |
|---|---|
| Kiến trúc | `ModularityTests`, `ArchitectureRulesTest`, `GateRejectsViolationsTest`, `CatalogueModuleTest`, `DiscoveryModuleTest` |
| Hợp đồng HTTP | `ApiSurfaceTest`, `OpenApiConsoleContractTest`, `ErrorContractTest`, `AuthHttpIntegrationTest`, `BookingControllerTest`, `BookingAdmissionTest`, `AuthRateLimitHttpTest`, `ProfileAndRolesIntegrationTest`, `ActuatorIntegrationTest` |
| Use case (unit) | `BookingServiceTest`, `AdminBookingServiceTest`, `TripServiceTest`, `AdminTripServiceTest`, `AuthServiceTest`, `TotpServiceTest`, `UserServiceTest`, các `*ServiceTest` của Catalogue, `CatalogueSnapshotTest` |
| Persistence | `AuthPersistenceIntegrationTest`, `TripRepositoryAdapterTest` |
| Tích hợp và đồng thời | `TripBookingIntegrationTest` (tranh ghế cuối, hủy song song, hết hạn chạy trên nhiều instance cùng lúc xác nhận), `LoginConcurrencyIntegrationTest`, `CoreCatalogWorkflowIntegrationTest`, `AdminManagementIntegrationTest`, `PasswordResetIntegrationTest`, `AuthServiceIntegrationTest`, `JwtAuthIntegrationTest`, `FlywaySchemaIntegrationTest` |
| Audit và Notification | `AuditTrailIntegrationTest`, `AuditFailureRollsBackChangeIntegrationTest`, `NotificationQueueIntegrationTest`, `SmtpTripCancellationSenderTest`, `SmtpEmailVerificationSenderTest` |
| Security | `JwtServiceTest`, `JwtAuthenticationFilterTest`, `CurrentUserLoaderTest`, `BCryptPasswordHasherTest`, `HmacVerificationCodeProviderTest`, `AuthRequestRateLimiterTest`, `RedisRateLimitIntegrationTest` |

- **Điều kiện chạy:**
  - Test tích hợp cần một PostgreSQL 16 riêng cho test (xem [chương 07](07-deployment-and-operations.md)).
  - `RedisRateLimitIntegrationTest` chỉ chạy khi có Redis loopback (`TEST_REDIS_PORT`).
  - Các `*SmokeIT` không nằm trong lần chạy mặc định.
- Xem [đối chiếu Java với schema và các lỗi PostgreSQL](08-verification-and-validation.md#đối-chiếu-java-với-schema). Bộ công cụ [kiểm tải](../load-tests/README.md) chạy riêng ngoài Maven.

**Đọc tiếp** · [Mục lục](README.md) · [07 · Triển khai và vận hành](07-deployment-and-operations.md)
