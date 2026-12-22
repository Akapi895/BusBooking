# 6. Tổ chức mã nguồn (Code Organization)

- [6.1. Tổng quan](#61-tổng-quan-overview)
- [6.2. Cấu trúc dự án](#62-cấu-trúc-dự-án-project-structure)
- [6.3. Quy ước tổ chức mã nguồn](#63-quy-ước-tổ-chức-mã-nguồn-code-organization-conventions)
- [6.4. Ánh xạ thành phần logic](#64-ánh-xạ-thành-phần-logic-logical-component-mapping)
- [6.5. Luồng thực thi](#65-luồng-thực-thi-execution-flow)
- [6.6. Tổ chức kiểm thử](#66-tổ-chức-kiểm-thử-test-organization)

## 6.1. Tổng quan (Overview)

Backend BusBooking sử dụng [Java 21 và Spring Boot 4](../pom.xml). [`BusBookingApplication`](../src/main/java/com/example/busbooking/BusBookingApplication.java) khởi động 9 module trong cùng một ứng dụng.

| Điểm xuất phát | Cách tìm mã nguồn |
|---|---|
| Yêu cầu chức năng hoặc quy tắc nghiệp vụ | Tìm mã LC trong [ma trận FR và BR](03-system-architecture.md#322-ánh-xạ-yêu-cầu-requirements-mapping), sau đó tra [lớp triển khai](#64-ánh-xạ-thành-phần-logic-logical-component-mapping). |
| Một API | Tra phương thức và đường dẫn ở [chương 05](05-api-design.md#52-danh-sách-các-api-đã-triển-khai), rồi đi từ controller đến lớp xử lý và adapter. |
| Thay đổi liên quan nhiều module | Kiểm tra [chiều phụ thuộc](03-system-architecture.md#sơ-đồ-phụ-thuộc-module-module-dependency-diagram) và các [hợp đồng công khai](#63-quy-ước-tổ-chức-mã-nguồn-code-organization-conventions) trước khi sửa. |

## 6.2. Cấu trúc dự án (Project Structure)

```text
BusBooking/
├── src/
│   ├── main/
│   │   ├── java/com/example/busbooking/
│   │   │   ├── BusBookingApplication.java
│   │   │   ├── identity/
│   │   │   ├── catalogue/
│   │   │   ├── discovery/
│   │   │   ├── reservation/
│   │   │   ├── notification/
│   │   │   ├── audit/
│   │   │   ├── reporting/
│   │   │   ├── workflows/
│   │   │   └── platform/
│   │   └── resources/
│   │       ├── application.properties
│   │       ├── application-dev.properties
│   │       ├── common-passwords.txt
│   │       ├── logback-spring.xml
│   │       └── db/{migration,catalogue,seed}/
│   └── test/
│       ├── java/com/example/busbooking/
│       └── resources/
├── frontend/
├── deploy/
├── load-tests/
├── pom.xml
├── Dockerfile
├── compose.yaml
└── render.yaml
```

| Đường dẫn | Nội dung |
|---|---|
| [`src/main/java/com/example/busbooking/`](../src/main/java/com/example/busbooking/) | Package gốc của ứng dụng. Mỗi thư mục con cấp một là một application module. |
| [`src/main/resources/db/`](../src/main/resources/db/) | `migration/` chứa Flyway V1–V5. Profile `dev` nạp thêm danh mục, chuyến và tài khoản mẫu từ `catalogue/` và `seed/`. |
| [`src/test/`](../src/test/) | Mã kiểm thử Java, cấu hình profile `test` và danh sách API dùng để đối chiếu. |
| [`pom.xml`](../pom.xml) | Phiên bản Java, Spring Boot, thư viện và plugin Maven. |
| [`Dockerfile`](../Dockerfile), [`compose.yaml`](../compose.yaml), [`render.yaml`](../render.yaml) | Đóng gói backend, cấu hình Docker Compose và Render. |
| [`frontend/`](../frontend/) | Giao diện web, mã gọi API và kiểm thử trình duyệt. |
| [`deploy/`](../deploy/) | Cấu hình Nginx, các tệp Compose bổ sung và script vận hành. |
| [`load-tests/`](../load-tests/README.md) | Bộ kiểm tải và đối soát dữ liệu chạy độc lập với Maven. |

## 6.3. Quy ước tổ chức mã nguồn (Code Organization Conventions)

### Ranh giới package

| Vị trí trong module | Quy ước | Ví dụ |
|---|---|---|
| `package-info.java` | `@ApplicationModule` khai báo các hợp đồng được phép sử dụng qua `allowedDependencies`. | [`reservation`](../src/main/java/com/example/busbooking/reservation/package-info.java) chỉ được phụ thuộc vào `audit::api` và `platform::api`. |
| `api/` hoặc `api/<tên>/` | `@NamedInterface` công bố hợp đồng Java cho module khác. Kiểu trả về không để lộ entity, repository hoặc lớp nội bộ. | [`reservation::read`](../src/main/java/com/example/busbooking/reservation/api/read/package-info.java) công bố [`TripReadQueries`](../src/main/java/com/example/busbooking/reservation/api/read/TripReadQueries.java). |
| `internal/` | Chứa mã triển khai riêng. Module khác không được import lớp trong package này. | [`TripQueryService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripQueryService.java) triển khai hợp đồng đọc của `reservation`. |
| `internal/web/` | Vị trí thông thường của controller HTTP và lớp chuyển đổi DTO. | [`BookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingController.java) gọi [`BookingHolds`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingHolds.java) và dùng [`BookingDtoMapper`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingDtoMapper.java) để tạo phản hồi. |

Hai controller nằm ngoài `internal/web/`. [`AdminAuditController`](../src/main/java/com/example/busbooking/audit/internal/AdminAuditController.java) thuộc `audit/internal/` và [`ApiErrorController`](../src/main/java/com/example/busbooking/platform/internal/http/ApiErrorController.java) thuộc `platform/internal/http/`.

### Cấu trúc nội bộ module (Internal Module Structure)

| Module | Cách tổ chức | Package trong `internal/` |
|---|---|---|
| `identity` | Phân lớp theo trách nhiệm kỹ thuật | `web/`, `application/`, `domain/`, `port/`, `persistence/`, `security/`, `config/` |
| `catalogue` | Phân lớp theo trách nhiệm kỹ thuật | `web/`, `application/`, `domain/`, `port/`, `persistence/` |
| `reservation` | Phân chia theo nghiệp vụ và kỹ thuật | `booking/`, `trip/`, `inventory/`, `scheduling/`, `persistence/`, `web/` |
| `discovery` | Phân lớp theo trách nhiệm kỹ thuật | `web/`, `application/` |
| `reporting` | Phân lớp theo trách nhiệm kỹ thuật | `web/`, `application/` |
| `workflows` | Phân chia theo nghiệp vụ | `trip/`, `catalogue/`, `web/` |
| `notification` | Tổ chức phẳng | Các lớp trực tiếp trong `internal/` |
| `audit` | Tổ chức phẳng | Các lớp trực tiếp trong `internal/` |
| `platform` | Phân chia theo chức năng kỹ thuật | `config/`, `http/` |

## 6.4. Ánh xạ thành phần logic (Logical Component Mapping)

Cột **Module chủ trì** theo [mục 3.3.1](03-system-architecture.md#331-phân-chia-trách-nhiệm). Một lớp có thể xử lý nhiều thành phần logic. Với LC-13 và LC-14, `workflows` điều phối qua `TripScheduling`, còn `reservation` thực thi quy tắc trên chuyến và vé.

| Mã | Logical Component | Module chủ trì | Điểm vào hoặc lớp xử lý |
|---|---|---|---|
| `LC-01` | Account Registration | `identity` | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java) |
| `LC-02` | Account Verification | `identity` | [`EmailVerificationService`](../src/main/java/com/example/busbooking/identity/internal/application/EmailVerificationService.java) |
| `LC-03` | Account Profile | `identity` | [`UserService`](../src/main/java/com/example/busbooking/identity/internal/application/UserService.java) |
| `LC-04` | Authentication | `identity` | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java), [`UserService`](../src/main/java/com/example/busbooking/identity/internal/application/UserService.java) |
| `LC-05` | Authenticator Enrollment | `identity` | [`TotpService`](../src/main/java/com/example/busbooking/identity/internal/application/TotpService.java) |
| `LC-06` | Authorization | `identity` | [`SecurityConfig`](../src/main/java/com/example/busbooking/identity/internal/security/SecurityConfig.java), [`JwtAuthenticationFilter`](../src/main/java/com/example/busbooking/identity/internal/security/JwtAuthenticationFilter.java) |
| `LC-07` | Session Management | `identity` | [`AuthService`](../src/main/java/com/example/busbooking/identity/internal/application/AuthService.java), [`JwtService`](../src/main/java/com/example/busbooking/identity/internal/security/JwtService.java) |
| `LC-08` | Password Recovery | `identity` | [`PasswordResetService`](../src/main/java/com/example/busbooking/identity/internal/application/PasswordResetService.java) |
| `LC-09` | Location Lookup | `catalogue` | [`LocationController`](../src/main/java/com/example/busbooking/catalogue/internal/web/LocationController.java), [`LocationService`](../src/main/java/com/example/busbooking/catalogue/internal/application/LocationService.java) |
| `LC-10` | Trip Discovery | `discovery` | [`TripDiscovery`](../src/main/java/com/example/busbooking/discovery/internal/application/TripDiscovery.java) |
| `LC-11` | Fleet Administration | `catalogue` | [`OperatorService`](../src/main/java/com/example/busbooking/catalogue/internal/application/OperatorService.java), [`VehicleService`](../src/main/java/com/example/busbooking/catalogue/internal/application/VehicleService.java) |
| `LC-12` | Route Network Administration | `catalogue` | [`LocationService`](../src/main/java/com/example/busbooking/catalogue/internal/application/LocationService.java), [`RouteService`](../src/main/java/com/example/busbooking/catalogue/internal/application/RouteService.java) |
| `LC-13` | Trip Scheduling | `reservation` | [`TripScheduling`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) → [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) · `create` và `update` |
| `LC-14` | Trip Cancellation | `reservation` | [`TripScheduling`](../src/main/java/com/example/busbooking/workflows/internal/trip/TripScheduling.java) → [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) · `cancel` |
| `LC-15` | Trip Lifecycle | `reservation` | [`ReservationJobs`](../src/main/java/com/example/busbooking/reservation/internal/scheduling/ReservationJobs.java), [`TripService`](../src/main/java/com/example/busbooking/reservation/internal/trip/TripService.java) |
| `LC-16` | Booking Admission Control | `reservation` | [`BookingAdmission`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingAdmission.java), [`BookingHolds`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingHolds.java) |
| `LC-17` | Seat Inventory | `reservation` | [`SeatInventory`](../src/main/java/com/example/busbooking/reservation/internal/inventory/SeatInventory.java), [`SeatCommitments`](../src/main/java/com/example/busbooking/reservation/internal/inventory/SeatCommitments.java), [`TripRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/TripRepositoryAdapter.java), [`BookingRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/BookingRepositoryAdapter.java) |
| `LC-18` | Booking Hold Lifecycle | `reservation` | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`ReservationJobs`](../src/main/java/com/example/busbooking/reservation/internal/scheduling/ReservationJobs.java) |
| `LC-19` | Personal Booking Inquiry | `reservation` | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`BookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingController.java) |
| `LC-20` | Administrative Booking Inquiry | `reservation` | [`AdminBookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/AdminBookingController.java), [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) |
| `LC-21` | Booking Cancellation | `reservation` | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) |
| `LC-22` | Refund Tracking | `reservation` | [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java), [`AdminBookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/AdminBookingController.java) |
| `LC-23` | OTP Email Delivery | `notification` | [`SmtpEmailVerificationSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpEmailVerificationSender.java), [`SmtpPasswordResetSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpPasswordResetSender.java) |
| `LC-24` | Event Email Delivery | `notification` | [`SmtpEmailVerificationSender.sendDuplicateNotice`](../src/main/java/com/example/busbooking/notification/internal/SmtpEmailVerificationSender.java), [`SmtpSecurityAlertSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpSecurityAlertSender.java), [`SmtpTripCancellationSender`](../src/main/java/com/example/busbooking/notification/internal/SmtpTripCancellationSender.java) |
| `LC-25` | Audit Logging | `audit` | [`JdbcAuditRecorder`](../src/main/java/com/example/busbooking/audit/internal/JdbcAuditRecorder.java), [`AuditRetentionJob`](../src/main/java/com/example/busbooking/audit/internal/AuditRetentionJob.java) |
| `LC-26` | Audit Inquiry | `audit` | [`AdminAuditController`](../src/main/java/com/example/busbooking/audit/internal/AdminAuditController.java), [`AuditLogQuery`](../src/main/java/com/example/busbooking/audit/internal/AuditLogQuery.java) |
| `LC-27` | Dashboard Reporting | `reporting` | [`AdminDashboardController`](../src/main/java/com/example/busbooking/reporting/internal/web/AdminDashboardController.java), [`DashboardQuery`](../src/main/java/com/example/busbooking/reporting/internal/application/DashboardQuery.java) |

**Luồng gửi thư chung của LC-23 và LC-24**

1. [`OutboxNotifications`](../src/main/java/com/example/busbooking/notification/internal/OutboxNotifications.java) ghi tác vụ vào hàng đợi qua [`NotificationJobs`](../src/main/java/com/example/busbooking/notification/internal/NotificationJobs.java) trong giao dịch nghiệp vụ.
2. Sau commit, [`NotificationDeliveryWorker`](../src/main/java/com/example/busbooking/notification/internal/NotificationDeliveryWorker.java) nhận tác vụ. [`NotificationDispatcher`](../src/main/java/com/example/busbooking/notification/internal/NotificationDispatcher.java) chọn lớp gửi SMTP theo loại thư.

## 6.5. Luồng thực thi (Execution Flow)

### Giữ ghế qua `POST /api/bookings`

Sơ đồ bắt đầu khi yêu cầu của `USER` đã qua xác thực và phân quyền. `BookingHolds` kiểm tra giới hạn xử lý đồng thời trước khi `BookingService.create` mở giao dịch. Trong lúc xếp hàng, yêu cầu chưa giữ kết nối DB cho giao dịch đặt vé.

```mermaid
---
config:
  flowchart:
    nodeSpacing: 24
    rankSpacing: 30
    padding: 8
---
flowchart TD
    A["BookingController.create"] --> B["BookingHolds.hold"]
    B --> C{"LC-16 · BookingAdmission.run<br/>Tiếp nhận?"}
    C -->|"Quá tải hoặc hết hạn chờ"| X["503 · Retry-After"]
    C -->|"Có"| D
    subgraph TX["Giao dịch của BookingService.create · LC-18"]
        D["Kiểm tra dữ liệu và tồn ghế sơ bộ"] --> K{"Có khóa chống trùng<br/>còn hiệu lực?"}
        D -->|"Vé mới, thiếu ghế"| F["Rollback"]
        K -->|"Trùng yêu cầu"| R["Đọc vé theo bookingId đã lưu"]
        K -->|"Khác nội dung"| F
        K -->|"Không"| S["SeatInventory.reserveSeats · LC-17<br/>UPDATE trips … RETURNING"]
        S -->|"Đã trừ ghế"| T{"Đến giờ<br/>khởi hành?"}
        S -->|"0 dòng"| Q{"reserveAfterRechecking<br/>Còn bán và đủ ghế?"}
        Q -->|"Không"| F
        Q -->|"Có"| U["reserveSeats · Thử lại một lần"]
        U -->|"0 dòng"| F
        U -->|"Đã trừ ghế"| T
        T -->|"Có"| F
        T -->|"Chưa"| H["BookingRepository.insertHold<br/>Kiểm tra hạn mức và ghi vé HELD"]
        H -->|"Lỗi hoặc vượt hạn mức"| F
        H -->|"Ghi thành công"| M["Commit"]
        R --> M
    end
    M --> V["BookingDtoMapper.toResponse<br/>201 · Vé mới hoặc vé đã lưu"]
```

| Điểm cần kiểm tra | Mã nguồn | Hành vi |
|---|---|---|
| Khóa chống trùng | [`BookingIdempotencyRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/BookingIdempotencyRepositoryAdapter.java) | Nếu có `Idempotency-Key`, `reserve` đăng ký khóa theo tài khoản hoặc tìm vé đã ghi. Dùng lại khóa còn hiệu lực với nội dung khác trả `409`. |
| Trừ ghế | [`TripRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/TripRepositoryAdapter.java) | `reserveSeats` dùng `JdbcTemplate` cập nhật có điều kiện. Nếu không cập nhật được dòng nào, [`BookingService`](../src/main/java/com/example/busbooking/reservation/internal/booking/BookingService.java) đọc lại trạng thái và chỉ thử trừ ghế thêm một lần nếu chuyến còn bán và đủ ghế. Sau khi trừ ghế thành công, hệ thống kiểm tra lại giờ khởi hành để tránh bán vé nếu chuyến đã đến giờ đi trong lúc chờ khóa. |
| Ghi vé | [`BookingRepositoryAdapter`](../src/main/java/com/example/busbooking/reservation/internal/persistence/BookingRepositoryAdapter.java) | `insertHold` dùng `NamedParameterJdbcTemplate` kiểm tra hạn mức, ghi vé và liên kết khóa nếu có trong một câu SQL. Nếu giao dịch thất bại, PostgreSQL hoàn tác cả phần trừ ghế. |
| Trả kết quả | [`BookingController`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingController.java) | Sau khi giao dịch hoàn tất, controller dùng [`BookingDtoMapper`](../src/main/java/com/example/busbooking/reservation/internal/web/BookingDtoMapper.java) tạo `BookingResponse`. Yêu cầu lặp hợp lệ nhận trạng thái hiện tại của cùng vé. |

- [Sơ đồ tuần tự từ trình duyệt đến PostgreSQL](diagrams/sequence/README.md)
- [Hợp đồng HTTP và mã lỗi khi đặt vé](05-api-design.md#534-booking)
- [Kiểm tra chờ khóa DB và mất phản hồi sau khi ghi](../load-tests/ACCEPTANCE.md#kiểm-tra-hợp-đồng-và-lỗi-giả-lập)

## 6.6. Tổ chức kiểm thử (Test Organization)

Các package dưới đây thuộc [`src/test/java/com/example/busbooking/`](../src/test/java/com/example/busbooking/).

### Kiểm thử module (Module Testing)

| Module | Lớp kiểm thử | Hành vi được kiểm tra |
|---|---|---|
| `identity` | [`IdentityModuleTest`](../src/test/java/com/example/busbooking/identity/IdentityModuleTest.java) | Đăng ký tài khoản và yêu cầu xác minh email. |
| `catalogue` | [`CatalogueModuleTest`](../src/test/java/com/example/busbooking/catalogue/CatalogueModuleTest.java) | Kiểm tra điều kiện đổi sức chứa xe và ghi nhật ký. |
| `discovery` | [`DiscoveryModuleTest`](../src/test/java/com/example/busbooking/discovery/DiscoveryModuleTest.java) | Ghép chuyến theo ID và giới hạn số lần gọi hợp đồng đọc. |
| `reservation` | [`ReservationModuleTest`](../src/test/java/com/example/busbooking/reservation/ReservationModuleTest.java) | Yêu cầu giao dịch khi hủy chuyến và xử lý chuyến không tồn tại. |
| `notification` | [`NotificationModuleTest`](../src/test/java/com/example/busbooking/notification/NotificationModuleTest.java) | Chỉ giữ tác vụ xác minh email mới nhất ở trạng thái chờ. |
| `audit` | [`AuditModuleTest`](../src/test/java/com/example/busbooking/audit/AuditModuleTest.java) | Giữ nhật ký từ chối khi giao dịch nghiệp vụ bị hoàn tác. |
| `reporting` | [`ReportingModuleTest`](../src/test/java/com/example/busbooking/reporting/ReportingModuleTest.java) | Đếm riêng chuyến và vé có cùng tên trạng thái. |
| `workflows` | [`WorkflowsModuleTest`](../src/test/java/com/example/busbooking/workflows/WorkflowsModuleTest.java) | Hủy chuyến có nhiều vé chờ hoàn tiền, xử lý thiếu tuyến hoặc thông tin liên hệ. |
| `platform` | [`PlatformModuleTest`](../src/test/java/com/example/busbooking/platform/PlatformModuleTest.java) | Duy trì tác vụ bảo trì khi các luồng gửi thư đều bận. |

### Các nhóm kiểm thử khác

| Khi thay đổi | Package kiểm thử | Lớp cần xem |
|---|---|---|
| Phụ thuộc và hợp đồng giữa module | `architecture` | [`ModularityTests`](../src/test/java/com/example/busbooking/architecture/ModularityTests.java), [`ArchitectureRulesTest`](../src/test/java/com/example/busbooking/architecture/ArchitectureRulesTest.java), [`GateRejectsViolationsTest`](../src/test/java/com/example/busbooking/architecture/GateRejectsViolationsTest.java) |
| Hợp đồng HTTP và OpenAPI | `api` | [`BookingControllerTest`](../src/test/java/com/example/busbooking/api/BookingControllerTest.java), [`OpenApiConsoleContractTest`](../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) |
| Quy tắc nghiệp vụ và kiểm soát tải | `business`, `api` | [`BookingServiceTest`](../src/test/java/com/example/busbooking/business/BookingServiceTest.java), [`BookingAdmissionTest`](../src/test/java/com/example/busbooking/api/BookingAdmissionTest.java) |
| Phân quyền và giới hạn tần suất | `security` | [`JwtAuthenticationFilterTest`](../src/test/java/com/example/busbooking/security/JwtAuthenticationFilterTest.java), [`RedisRateLimitIntegrationTest`](../src/test/java/com/example/busbooking/security/ratelimit/RedisRateLimitIntegrationTest.java) |
| Truy vấn, giao dịch và tranh chấp ghế | `data`, `integration` | [`TripRepositoryAdapterTest`](../src/test/java/com/example/busbooking/data/TripRepositoryAdapterTest.java), [`TripBookingIntegrationTest`](../src/test/java/com/example/busbooking/integration/TripBookingIntegrationTest.java) |

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 07 · Triển khai và vận hành](07-deployment-and-operations.md)
