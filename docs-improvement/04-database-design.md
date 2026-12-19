# 4. Thiết kế cơ sở dữ liệu

[Tổng quan](#41-tổng-quan) · [Sơ đồ quan hệ (ERD)](#42-sơ-đồ-quan-hệ-erd) · [Các bảng và trường chính](#43-các-bảng-và-trường-chính) · [Ràng buộc toàn vẹn](#44-ràng-buộc-toàn-vẹn) · [Index và tra cứu](#45-index-và-tra-cứu) · [Migration theo module](#46-migration-theo-module) · [Migration và vận hành schema](#47-migration-và-vận-hành-schema)

## 4.1. Tổng quan

BusBooking sử dụng **PostgreSQL** để quản lý tài khoản, phân quyền, xác thực email, đặt lại mật khẩu, phiên đăng nhập, nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe, đặt vé, hàng đợi email và nhật ký kiểm toán. **Flyway** quản lý thay đổi schema thông qua các migration SQL trong source code.

Một PostgreSQL có hai schema dùng chung lịch sử Flyway. [Quyền sở hữu bảng](03-system-architecture.md#335-quyền-sở-hữu-dữ-liệu-data-ownership) được xác định theo module. Ví dụ, LC-17 cập nhật tồn ghế và LC-18 ghi vé trong cùng giao dịch của `reservation`. LC-23 và LC-24 cùng dùng `notification_jobs` do `notification` quản lý. Xem [sơ đồ phân công](03-system-architecture.md#321-thành-phần-logic-logical-components).

- `public` có 13 bảng nghiệp vụ và một bảng phiên bản danh mục.
- `audit` chứa `audit_log` để truy vết các thao tác nhạy cảm.

Thiết kế tách các thực thể theo trách nhiệm để hạn chế trùng lặp dữ liệu. Schema dùng:

- khóa chính (PK), khóa ngoại (FK);
- ràng buộc duy nhất (UNIQUE), điều kiện kiểm tra (CHECK);
- một exclusion constraint.

Mỗi bảng thuộc đúng một module của backend, và chỉ module đó được truy vấn bảng bằng SQL (xem [03 §3.3.5](03-system-architecture.md#335-quyền-sở-hữu-dữ-liệu-data-ownership)).

| Bảng | Module | Vai trò |
|---|---|---|
| `roles` | identity | Hai vai trò tài khoản `USER` và `ADMIN`. `GUEST` chỉ là trạng thái truy cập. |
| `users` | identity | Tài khoản, quyền, trạng thái xác minh email, phiên bản token, TOTP của ADMIN |
| `email_verifications` | identity | Challenge OTP đang có hiệu lực; chỉ lưu mã băm/HMAC, không lưu OTP gốc |
| `password_resets` | identity | Challenge đặt lại mật khẩu đang có hiệu lực; chỉ lưu mã băm/HMAC |
| `refresh_tokens` | identity | Refresh token đã băm SHA-256, theo phiên đăng nhập |
| `bus_operators` | catalogue | Thông tin nhà xe |
| `locations` | catalogue | Địa điểm đi/đến |
| `vehicles` | catalogue | Phương tiện thuộc nhà xe |
| `routes` | catalogue | Tuyến đường giữa hai địa điểm |
| `catalogue_revision` | catalogue | Phiên bản hai bản sao danh mục dùng chung giữa các instance |
| `trips` | reservation | Lịch khởi hành cụ thể của một tuyến, kèm sức chứa và số ghế còn trống |
| `bookings` | reservation | Đơn đặt vé của `USER`, gồm giữ chỗ và hoàn tiền |
| `booking_idempotency` | reservation | Khóa `Idempotency-Key` của yêu cầu tạo booking, giữ 24 giờ |
| `notification_jobs` | notification | Hàng đợi email bền vững; người nhận và nội dung được mã hóa |
| `audit.audit_log` | audit | Lưu sự kiện kiểm toán, chỉ cho tài khoản ứng dụng riêng thêm và đọc |

> **Nguồn chính xác của schema:**
>
> - **Flyway** dùng `src/main/resources/db/migration/` (V1–V14) và `public.flyway_schema_history`.
> - **Dữ liệu demo:** hai repeatable migration, profile `test` không chạy cả hai:
>   - `src/main/resources/db/catalogue/R__demo_catalogue.sql`: địa điểm, nhà xe, tuyến, xe, chuyến; chỉ bật ở profile `dev`;
>   - `src/main/resources/db/seed/R__dev_seed_data.sql`: tài khoản và vé demo, chỉ profile `dev`, chạy sau danh mục.

## 4.2. Sơ đồ quan hệ (ERD)

Bản nguồn đầy đủ (Mermaid, PlantUML và DBML cho dbdiagram.io) nằm trong [`diagrams/erd/`](diagrams/erd/): [`README.md`](diagrams/erd/README.md), [`erd.mmd`](diagrams/erd/erd.mmd), [`erd.puml`](diagrams/erd/erd.puml), [`database.dbml`](diagrams/erd/database.dbml).

```mermaid
erDiagram
    ROLES ||--o{ USERS : grants
    USERS ||--o| EMAIL_VERIFICATIONS : verifies
    USERS ||--o| PASSWORD_RESETS : resets
    USERS ||--o{ REFRESH_TOKENS : sessions
    BUS_OPERATORS ||--o{ VEHICLES : owns
    LOCATIONS ||--o{ ROUTES : origin
    LOCATIONS ||--o{ ROUTES : destination
    ROUTES ||--o{ TRIPS : contains
    VEHICLES ||--o{ TRIPS : serves
    USERS ||--o{ BOOKINGS : makes
    TRIPS ||--o{ BOOKINGS : receives
    USERS ||--o{ BOOKING_IDEMPOTENCY : sends
    BOOKINGS |o--o{ BOOKING_IDEMPOTENCY : replays

    ROLES {
        bigint id PK
        varchar name UK
    }
    USERS {
        bigint id PK
        varchar full_name
        varchar email UK
        varchar password
        varchar phone
        bigint role_id FK
        varchar status
        boolean email_verified
        int token_version
        bytea totp_secret_encrypted
        boolean totp_enabled
        bigint totp_last_step
        bytea totp_pending_secret_encrypted
        timestamptz totp_pending_expires_at
        int totp_failed_attempts
        timestamptz totp_locked_until
        varchar totp_setup_code_hash
        timestamptz totp_setup_code_expires_at
        timestamptz created_at
        timestamptz updated_at
    }
    EMAIL_VERIFICATIONS {
        bigint user_id PK,FK
        varchar code_hash
        timestamptz expires_at
        timestamptz sent_at
        int failed_attempts
    }
    REFRESH_TOKENS {
        varchar token_hash PK
        bigint user_id FK
        int token_version
        timestamptz created_at
        timestamptz expires_at
        timestamptz revoked_at
    }
    PASSWORD_RESETS {
        bigint user_id PK,FK
        varchar code_hash
        timestamptz sent_at
        timestamptz expires_at
        int failed_attempts
    }
    BUS_OPERATORS {
        bigint id PK
        varchar name
        varchar address
        varchar phone
        varchar email
        varchar status
        timestamp created_at
    }
    LOCATIONS {
        bigint id PK
        varchar name
        varchar province
        varchar address
    }
    VEHICLES {
        bigint id PK
        bigint operator_id FK
        varchar license_plate UK
        varchar vehicle_type
        int seat_capacity
        varchar status
        timestamp created_at
    }
    ROUTES {
        bigint id PK
        bigint origin_id FK
        bigint destination_id FK
        int estimated_duration_minutes
        varchar status
    }
    CATALOGUE_REVISION {
        boolean singleton PK
        bigint trips
        bigint locations
    }

    TRIPS {
        bigint id PK
        bigint route_id FK
        bigint vehicle_id FK
        timestamp departure_time
        timestamp arrival_time
        decimal price
        int seat_capacity
        int available_seats
        varchar status
        timestamp created_at
    }
    BOOKINGS {
        bigint id PK
        bigint user_id FK
        bigint trip_id FK
        varchar booking_code UK
        varchar passenger_name
        varchar passenger_phone
        int quantity
        decimal unit_price
        decimal total_amount
        varchar status
        timestamp booked_at
        int cancellation_notice_minutes
        timestamp hold_expires_at
        timestamptz refunded_at
    }
    BOOKING_IDEMPOTENCY {
        bigint user_id PK,FK
        varchar request_key PK
        varchar request_hash
        bigint booking_id FK
        timestamptz expires_at
    }
    NOTIFICATION_JOBS {
        bigint id PK
        varchar kind
        varchar supersede_key
        bytea payload
        int attempts
        timestamptz created_at
        timestamptz next_attempt_at
        timestamptz lease_until
        timestamptz expires_at
        timestamptz failed_at
        timestamptz finished_at
    }
    AUDIT_LOG {
        bigint id PK
        uuid event_id UK
        timestamptz occurred_at
        timestamptz recorded_at
        varchar action
        varchar outcome
        bigint actor_id
        varchar subject_type
        varchar subject_id
        varchar request_id
        jsonb metadata
    }
```

Quan hệ `USERS` – `EMAIL_VERIFICATIONS` và `USERS` – `PASSWORD_RESETS` là **1 – 0..1**: mỗi tài khoản có nhiều nhất một challenge OTP và một challenge đặt lại mật khẩu đang được lưu. `booking_idempotency.booking_id` để trống trong lúc yêu cầu đang xử lý. Các quan hệ một–nhiều khác được thể hiện bằng khóa ngoại ở bảng phía nhiều. Các FK từ `email_verifications`, `password_resets`, `refresh_tokens`, `booking_idempotency` dùng `ON DELETE CASCADE`.

`catalogue_revision`, `notification_jobs` và `audit.audit_log` không có khóa ngoại. Nhật ký vẫn giữ ID tham chiếu khi đối tượng nghiệp vụ bị xóa.

## 4.3. Các bảng và trường chính

> **Quy ước thời gian:** cột `TIMESTAMP` (không múi giờ) lưu **giờ Việt Nam** (`Asia/Ho_Chi_Minh`) theo đúng giá trị ứng dụng làm việc; cột `TIMESTAMPTZ` lưu thời điểm tuyệt đối. Mỗi kết nối của ứng dụng đặt `SET TIME ZONE 'Asia/Ho_Chi_Minh'`.

### 4.3.1. Tài khoản và xác thực

**`roles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `name` | VARCHAR(30) | Vai trò duy nhất: `USER`, `ADMIN` (CHECK `ck_roles_name`, V1) |

**`users`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `full_name` | VARCHAR(100) | Họ tên |
| `email` | VARCHAR(100) | Email đăng nhập, duy nhất, lưu dạng chữ thường đã trim |
| `password` | VARCHAR(255) | `$sha256-bcrypt$`, BCrypt trên Base64 của SHA-256 mật khẩu UTF-8 |
| `phone` | VARCHAR(20) | Số điện thoại |
| `role_id` | BIGINT | FK → `roles.id`. Từ V11, tài khoản ứng dụng không có quyền `UPDATE` cột này và chỉ được thêm tài khoản `USER` (trigger `trg_users_guard_role`). Thay đổi trực tiếp bằng SQL được trigger `trg_users_audit_role_change` ghi vào `audit.audit_log` |
| `status` | VARCHAR(20) | Trạng thái tài khoản: `ACTIVE`, `INACTIVE` (mặc định `ACTIVE`) |
| `email_verified` | BOOLEAN | `NOT NULL DEFAULT FALSE`, độc lập với `status`. Chuyển thành `TRUE` khi xác minh OTP hoặc khi đặt lại mật khẩu thành công. Tài khoản chưa xác minh quá 7 ngày bị job định kỳ xóa |
| `token_version` | INT | `NOT NULL DEFAULT 0`, `>= 0`; tăng khi đăng xuất, đặt lại hoặc đổi mật khẩu; JWT mang phiên bản cũ bị từ chối (V1) |
| `totp_secret_encrypted` | BYTEA | Secret TOTP đang dùng của ADMIN, mã hóa AES-GCM (V1) |
| `totp_enabled` | BOOLEAN | `NOT NULL DEFAULT FALSE`; bật thì đăng nhập phải kèm mã TOTP (V1) |
| `totp_last_step` | BIGINT | Bước thời gian 30 giây của mã đã dùng gần nhất, chống dùng lại mã (V1) |
| `totp_pending_secret_encrypted`, `totp_pending_expires_at` | BYTEA, TIMESTAMPTZ | Secret mới đang chờ xác nhận khi thiết lập hoặc thay thiết bị; hai cột cùng có hoặc cùng `NULL` (V1) |
| `totp_failed_attempts` | INT | `NOT NULL DEFAULT 0`, `>= 0`. Số lần nhập sai mã TOTP liên tiếp khi đăng nhập; về 0 khi nhập đúng hoặc khi bắt đầu khóa (V11) |
| `totp_locked_until` | TIMESTAMPTZ | Sai 5 lần liên tiếp thì khóa đăng nhập bằng TOTP đến mốc này (1 giờ). Trong thời gian khóa, mã đúng cũng bị từ chối (V11) |
| `totp_setup_code_hash`, `totp_setup_code_expires_at` | VARCHAR(64), TIMESTAMPTZ | SHA-256 và hạn của mã thiết lập 2FA lần đầu do `deploy/admin-account.sql` cấp. Tài khoản ứng dụng chỉ đọc; trigger xóa hai cột khi 2FA được bật |
| `created_at`, `updated_at` | TIMESTAMPTZ | Mốc thời gian tạo/cập nhật; trigger `trg_users_updated_at` giữ nguyên `created_at` và cập nhật `updated_at` mỗi lần UPDATE |

**`email_verifications`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE` |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 digest, không lưu OTP thô |
| `expires_at` | TIMESTAMPTZ | Hạn OTP |
| `sent_at` | TIMESTAMPTZ | Thời gian gửi |
| `failed_attempts` | INT | Số lần xác thực sai |

Khi xác minh thành công, challenge được xóa và `users.email_verified` được chuyển thành `TRUE` trong cùng giao dịch. Khi gửi lại OTP, challenge được thay mới. Đặt lại mật khẩu thành công cũng xóa challenge đang chờ.

Job định kỳ (mặc định mỗi giờ, `auth.unverified-cleanup-interval-ms`) xóa tài khoản chưa xác minh tạo cách đây hơn 7 ngày, tối đa 500 dòng mỗi lượt với `FOR UPDATE SKIP LOCKED`. Challenge, mã đặt lại và refresh token của tài khoản bị xóa theo `ON DELETE CASCADE`. Mỗi lượt có xóa ghi sự kiện `auth.unverified_accounts_purged`.

Challenge mới có hiệu lực ngay khi được ghi, cùng transaction với job email `VERIFY_EMAIL` trong `notification_jobs`.

**`refresh_tokens`** (V1)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `token_hash` | VARCHAR(64) | PK, SHA-256 của refresh token; không lưu token thô |
| `user_id` | BIGINT | FK → `users.id`, `ON DELETE CASCADE` |
| `token_version` | INT | `users.token_version` lúc cấp; khác phiên bản hiện tại thì token vô hiệu |
| `created_at`, `expires_at` | TIMESTAMPTZ | Thời điểm cấp và hết hạn, `expires_at > created_at`. Hạn tính từ lúc đăng nhập: 7 ngày với `USER`, 12 giờ với `ADMIN`. Với `ADMIN`, `created_at` của token hiện hành là mốc tính 30 phút không hoạt động |
| `revoked_at` | TIMESTAMPTZ | Thời điểm token bị xoay hoặc thu hồi. Khi làm mới phiên, việc dùng lại token đã xoay chỉ dẫn đến [thu hồi mọi phiên](adr/ADR-011-secure-browser-sessions.md#hệ-quả-consequences) nếu token còn hạn, tài khoản hợp lệ và `token_version` khớp phiên bản hiện hành. |

Job định kỳ (mặc định mỗi 60 giây) xóa token đã hết hạn.


**`password_resets`** (V1)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE` |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 digest của mã đặt lại, không lưu mã thô |
| `sent_at` | TIMESTAMPTZ | Thời gian gửi |
| `expires_at` | TIMESTAMPTZ | Hạn mã, phải sau `sent_at` |
| `failed_attempts` | INT | Số lần nhập sai (`DEFAULT 0`) |

Mã được cấp cho tài khoản `ACTIVE`, kể cả khi chưa xác minh email. Khi đặt lại mật khẩu thành công, mật khẩu mới được lưu, `users.email_verified` chuyển thành `TRUE`, `users.token_version` tăng 1, mọi refresh token bị thu hồi, challenge đặt lại và challenge xác minh email bị xóa.

### 4.3.2. Nhà xe, địa điểm và phương tiện

**`bus_operators`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `name` | VARCHAR(150) | Tên nhà xe |
| `address` | VARCHAR(255) | Địa chỉ |
| `phone` | VARCHAR(20) | Điện thoại |
| `email` | VARCHAR(100) | Email liên hệ |
| `status` | VARCHAR(20) | Trạng thái: `ACTIVE`, `INACTIVE` |
| `created_at` | TIMESTAMP | Thời điểm tạo (giờ Việt Nam) |

**`locations`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `name` | VARCHAR(100) | Tên địa điểm |
| `province` | VARCHAR(100) | Tỉnh/thành phố |
| `address` | VARCHAR(255) | Địa chỉ |

**`vehicles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `operator_id` | BIGINT | FK → `bus_operators.id` |
| `license_plate` | VARCHAR(20) | Biển số duy nhất |
| `vehicle_type` | VARCHAR(50) | Loại phương tiện |
| `seat_capacity` | INT | Sức chứa của xe; được chép sang `trips.seat_capacity` khi gán xe cho chuyến |
| `status` | VARCHAR(20) | Trạng thái: `ACTIVE`, `INACTIVE`, `MAINTENANCE` |
| `created_at` | TIMESTAMP | Thời điểm tạo (giờ Việt Nam) |

**`catalogue_revision`**

| Cột | Kiểu | Ý nghĩa |
|---|---|---|
| `singleton` | BOOLEAN PK | Chỉ nhận `true`, giới hạn bảng ở một dòng |
| `trips` | BIGINT | Tăng khi ghi địa điểm, tuyến, xe hoặc nhà xe |
| `locations` | BIGINT | Tăng khi ghi địa điểm |

Tài khoản ứng dụng chỉ có quyền đọc bảng này. Trigger chạy với quyền chủ sở hữu, cập nhật phiên bản theo câu lệnh trong cùng giao dịch. Xem [ADR-008](adr/ADR-008-cache-catalogue-snapshots.md).

### 4.3.3. Tuyến, chuyến và đặt vé

**`routes`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `origin_id` | BIGINT | FK → `locations.id` |
| `destination_id` | BIGINT | FK → `locations.id` |
| `estimated_duration_minutes` | INT | Thời gian di chuyển dự kiến |
| `status` | VARCHAR(20) | Trạng thái tuyến: `ACTIVE`, `INACTIVE` |

**`trips`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `route_id` | BIGINT | FK → `routes.id` |
| `vehicle_id` | BIGINT | FK → `vehicles.id` |
| `departure_time`, `arrival_time` | TIMESTAMP | Thời gian đi/đến (giờ Việt Nam) |
| `price` | DECIMAL(12,2) | Giá vé hiện tại |
| `seat_capacity` | INT | Sức chứa của chuyến, chốt khi tạo chuyến hoặc đổi xe (V3) |
| `available_seats` | INT | Số ghế còn trống, `0 <= available_seats <= seat_capacity` |
| `status` | VARCHAR(30) | Trạng thái chuyến: `SCHEDULED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `created_at` | TIMESTAMP | Thời điểm tạo (giờ Việt Nam) |

`routes` thể hiện hành trình; `trips` thể hiện **một chuyến khởi hành cụ thể** trên hành trình đó. Chuyến tự lưu sức chứa nên sửa sức chứa của xe sau này không ảnh hưởng tồn ghế của chuyến đã tạo.

**`bookings`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `user_id` | BIGINT | FK → `users.id` |
| `trip_id` | BIGINT | FK → `trips.id` |
| `booking_code` | VARCHAR(30) | Mã đặt vé duy nhất |
| `passenger_name` | VARCHAR(100) | Tên hành khách |
| `passenger_phone` | VARCHAR(20) | Số điện thoại hành khách |
| `quantity` | INT | Số vé |
| `unit_price` | DECIMAL(12,2) | Đơn giá tại thời điểm đặt |
| `total_amount` | DECIMAL(22,2) | Tổng tiền tại thời điểm đặt |
| `status` | VARCHAR(30) | Trạng thái đặt vé: `HELD`, `CONFIRMED`, `EXPIRED`, `CANCELLED`, `REFUND_PENDING`, `REFUNDED` |
| `booked_at` | TIMESTAMP | Thời điểm đặt (giờ Việt Nam) |
| `cancellation_notice_minutes` | INT | Số phút phải báo trước khi USER hủy, chốt khi giữ vé. V6 đặt 30 cho vé cũ. |
| `hold_expires_at` | TIMESTAMP | Hạn giữ chỗ (giờ Việt Nam); bắt buộc khi `HELD`, đặt về `NULL` khi xác nhận, hết hạn hoặc hủy (V3) |
| `refunded_at` | TIMESTAMPTZ | Thời điểm `ADMIN` đánh dấu `REFUNDED` (V3) |

Giữ `unit_price` và `total_amount` trong booking để không làm thay đổi lịch sử thanh toán khi giá của chuyến thay đổi.

Vòng đời trạng thái booking: tạo mới là `HELD` (ghế đã trừ khỏi `trips.available_seats`) → `CONFIRMED` khi `USER` sở hữu vé hoặc `ADMIN` đã xác thực 2FA xác nhận trước `hold_expires_at`, hoặc `EXPIRED` khi job hết hạn giữ chỗ chạy (ghế được trả lại). `HELD`/`CONFIRMED` → `CANCELLED` khi hủy booking (ghế được trả lại). Khi hủy chuyến, `HELD` → `CANCELLED` và `CONFIRMED` → `REFUND_PENDING`. `ADMIN` chuyển `REFUND_PENDING` → `REFUNDED` sau khi hoàn tiền ngoài hệ thống.

**`booking_idempotency`** (V3)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | Một phần PK, FK → `users.id`, `ON DELETE CASCADE` |
| `request_key` | VARCHAR(128) | Giá trị header `Idempotency-Key`, một phần PK |
| `request_hash` | VARCHAR(64) | SHA-256 của nội dung yêu cầu (chuyến, hành khách, số vé) |
| `booking_id` | BIGINT | FK → `bookings.id`, `ON DELETE CASCADE`; `NULL` khi yêu cầu chưa hoàn tất |
| `expires_at` | TIMESTAMPTZ | Hạn của khóa (24 giờ sau khi tạo); job định kỳ xóa bản ghi hết hạn |

### 4.3.4. Hàng đợi email và nhật ký kiểm toán

**`notification_jobs`** (V4)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK, identity |
| `kind` | VARCHAR(40) | `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED`, `SECURITY_ALERT` (từ V12); là dữ liệu liên kết khi mã hóa payload |
| `supersede_key` | VARCHAR(100) | Ví dụ `verify-email:<userId>`; job mới cùng key kết thúc job cũ còn chờ |
| `payload` | BYTEA | Người nhận và nội dung email, mã hóa AES-GCM bằng `OTP_OUTBOX_SECRET`; đặt rỗng khi job kết thúc |
| `attempts` | INT | Số lần worker đã nhận việc. Các thư ngoài `TRIP_CANCELLED` có tối đa 8 lượt. Xem [chỉ số hết lượt thử](07-deployment-and-operations.md#giám-sát-tác-vụ-nền). |
| `created_at`, `next_attempt_at` | TIMESTAMPTZ | Thời điểm tạo và lần thử gửi sớm nhất tiếp theo (tối đa 15 phút giữa hai lần thử thư hủy chuyến, 2 phút với thư khác) |
| `lease_until` | TIMESTAMPTZ | Hạn giữ job của worker đang gửi (60 giây) |
| `expires_at` | TIMESTAMPTZ | Quá hạn thì không gửi nữa (ví dụ OTP đã hết hiệu lực) |
| `failed_at` | TIMESTAMPTZ | Thư hủy chuyến cần [đối soát](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến) do mất xác nhận hoặc hết thời gian thử lại. Giữ payload mã hóa. |
| `finished_at` | TIMESTAMPTZ | Thời điểm kết thúc (gửi xong, bị thay thế, hết hạn hoặc hết lượt thử); job kết thúc được xóa sau một ngày |

**`audit.audit_log`** (V5) lưu sự kiện theo [ADR-006](adr/ADR-006-isolate-audit-schema.md). Thay đổi nghiệp vụ và sự kiện tương ứng cùng commit. Một số lần từ chối được ghi bằng giao dịch riêng.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | Khóa chính do PostgreSQL sinh (`GENERATED ALWAYS AS IDENTITY`) |
| `event_id` | UUID | Mã sự kiện duy nhất |
| `occurred_at` | TIMESTAMPTZ | Thời điểm do bên ghi cung cấp, dùng để tính tuổi bản ghi |
| `recorded_at` | TIMESTAMPTZ | Mặc định `now()` của PostgreSQL tại đầu giao dịch, có thể sớm hơn `occurred_at` |
| `action` | VARCHAR(60) | Ví dụ `auth.login`, `trip.cancelled`, `booking.refunded` |
| `outcome` | VARCHAR(20) | `SUCCEEDED`, `DENIED`, `FAILED` |
| `actor_id` | BIGINT | ID tài khoản thực hiện, có thể `NULL` |
| `subject_type`, `subject_id` | VARCHAR(40), VARCHAR(64) | Loại và mã đối tượng, có thể `NULL` |
| `request_id` | VARCHAR(64) | Mã liên kết request HTTP, có thể `NULL` |
| `metadata` | JSONB | Thông tin bổ sung, mặc định `{}`. Không ghi email thô hoặc thông tin xác thực |

- Hai trigger `audit_log_no_change` và `audit_log_no_truncate` gọi hàm `audit.audit_log_append_only()`. Hàm chặn `UPDATE`, `TRUNCATE` và chỉ cho phép `DELETE` khi `occurred_at` đã quá 90 ngày. V5 dọn theo lô bằng hàm `audit.prune_expired()`, giới hạn 1.000 dòng mỗi lượt.
- Tài khoản ứng dụng tách riêng chỉ được `INSERT` và `SELECT` trên bảng này, kể cả với dữ liệu quá 90 ngày.
- Ba chỉ mục tra cứu theo `occurred_at`, theo `actor_id` khác `NULL` cùng thời điểm và theo cặp `subject_type`, `subject_id` cùng thời điểm.

## 4.4. Ràng buộc toàn vẹn

| Nhóm | Quy tắc đáng chú ý |
|---|---|
| Khóa chính/ngoại | Liên kết đúng các bảng như ERD; `email_verifications.user_id` và `password_resets.user_id` đồng thời là PK và FK; `booking_idempotency` có PK ghép `(user_id, request_key)` |
| Duy nhất | `roles.name`, `users.email`, `vehicles.license_plate`, `bookings.booking_code` |
| Vai trò (V1) | `ck_roles_name` chỉ cho phép `USER` và `ADMIN` |
| Nhà xe (V2) | Tên/địa chỉ được chuẩn hóa khoảng trắng, email chữ thường, số điện thoại theo mẫu `^0([35789][0-9]{8}\|2[0-9]{9})$`; tên (không phân biệt hoa/thường) và email phải duy nhất |
| Địa điểm (V2) | Các trường được chuẩn hóa khoảng trắng; bộ ba `(name, province, address)` duy nhất theo so sánh không phân biệt hoa/thường |
| Tuyến (V2) | Cặp có hướng `(origin_id, destination_id)` không được trùng; tuyến ngược chiều là bản ghi khác |
| Phương tiện (V2) | Biển số chuẩn hóa thành uppercase, bỏ khoảng trắng và phải duy nhất; loại xe được chuẩn hóa khoảng trắng |
| Lịch xe (V3) | Exclusion constraint `trips_vehicle_schedule_no_overlap`: hai chuyến không `CANCELLED` trên cùng xe không được có khoảng `[departure_time, arrival_time)` chồng nhau |
| Giữ chỗ (V3) | V3 yêu cầu `hold_expires_at` có giá trị đúng khi vé là `HELD`. `refunded_at` chỉ có và bắt buộc khi `REFUNDED`, sau lúc đặt theo giờ Việt Nam. Tổng tiền phải bằng đơn giá nhân số lượng. |
| Sức chứa chuyến (V3) | `ck_trips_seat_capacity`: `seat_capacity > 0 AND available_seats <= seat_capacity` |
| TOTP chờ xác nhận (V1) | `ck_users_totp_pending_pair`: secret chờ và hạn của nó cùng có hoặc cùng `NULL` |
| Khóa TOTP (V11) | `ck_users_totp_failed_attempts`: `totp_failed_attempts >= 0` |
| Vai trò tài khoản (V11) | Tài khoản ứng dụng chỉ có `UPDATE` theo cột trên `users`, không gồm `role_id`, `email`, `status`. Trigger `trg_users_guard_role` từ chối (SQLSTATE `42501`) việc thêm tài khoản khác `USER` hoặc đổi `role_id` khi người thực hiện không thuộc role chủ sở hữu bảng. Trigger `trg_users_audit_role_change` (SECURITY DEFINER) ghi `admin.role_changed` kèm `session_user` cho mọi thay đổi vai trò không đi qua `deploy/admin-account.sql` |
| Refresh token (V1) | `token_hash` không rỗng, `token_version >= 0`, `expires_at > created_at` |
| Hàng đợi email (V4) | `kind` thuộc bốn loại hợp lệ, `attempts >= 0` |
| Audit | `audit.audit_log.outcome` thuộc `SUCCEEDED`/`DENIED`/`FAILED`. Trigger luôn chặn `UPDATE` và `TRUNCATE`, chỉ cho phép xóa sự kiện quá 90 ngày. |
| Trạng thái | CHECK giới hạn giá trị `status` của `roles.name`, `users`, `bus_operators`, `vehicles`, `routes`, `trips`, `bookings` như mô tả ở mục 4.3 |
| Chuỗi không rỗng | Họ tên, mật khẩu, điện thoại của tài khoản; tên nhà xe; các trường địa điểm; biển số, loại xe; tên/điện thoại hành khách; `code_hash` của challenge |
| CHECK cơ bản | `seat_capacity > 0`, `estimated_duration_minutes > 0`, `price >= 0`, `available_seats >= 0`, `arrival_time > departure_time`, `quantity > 0`, `unit_price >= 0`, `total_amount >= 0`, `origin_id <> destination_id`, `token_version >= 0`, `failed_attempts >= 0` và `expires_at > sent_at` của `email_verifications`/`password_resets` |

Các quy tắc vượt phạm vi CHECK/FK do **tầng nghiệp vụ và transaction** xử lý (xem [03 §3.4.2](03-system-architecture.md#342-quản-lý-giao-dịch-transaction-management)), gồm: không bán vượt số ghế trống; không đặt vé cho chuyến không hợp lệ; hoàn ghế khi hủy booking hợp lệ hoặc khi giữ chỗ hết hạn; giới hạn thời gian và số lần nhập sai OTP/mã đặt lại mật khẩu; chỉ chủ sở hữu hoặc người có thẩm quyền được thao tác với booking.

## 4.5. Index và tra cứu

[Hướng dẫn EXPLAIN](../load-tests/sql/README.md) mô tả cách kiểm tra chỉ mục trên DB tạm dùng schema V8 và V9.

Các khóa `PRIMARY KEY`/`UNIQUE` tạo hoặc dựa trên index tương ứng trong PostgreSQL. Nhóm truy vấn đáng quan tâm khi đánh giá hiệu năng gồm:

| Truy vấn | Trường truy vấn liên quan |
|---|---|
| Đăng nhập | `users.email` |
| Tra cứu challenge | `email_verifications.user_id`, `password_resets.user_id` |
| Tìm tuyến | `routes.origin_id`, `routes.destination_id` |
| Tìm chuyến | `trips.route_id`, `trips.departure_time` |
| Lịch sử đặt vé | `bookings.user_id` |
| Danh sách booking của chuyến | `bookings.trip_id` |

Reservation tạo hai partial index cho chuyến `SCHEDULED` còn ghế theo `(departure_time, id)` và `(route_id, departure_time, id)`. Index `bookings(user_id, booked_at DESC, id DESC)` hỗ trợ phân trang lịch sử cá nhân.

Reservation tạo index `bookings(trip_id, status)` để quản trị tra cứu và đếm ghế đã bán theo chuyến. Hai partial index theo giờ đi của chuyến `SCHEDULED` và giờ đến của chuyến `IN_PROGRESS` hỗ trợ job chuyển trạng thái, kể cả khi chuyến đã hết ghế.

| Chỉ mục V9 | Mục đích |
|---|---|
| `idx_bookings_recent`, `idx_bookings_status_recent` | Sắp xếp theo thời điểm đặt và ID giảm dần, có hoặc không lọc trạng thái |
| `idx_trips_route_schedule`, `idx_trips_schedule` | Phân trang theo giờ đi và ID trên mọi trạng thái, có hoặc không lọc tuyến |
| `idx_trips_vehicle` | Kiểm tra xe đã có chuyến, kể cả chuyến đã hủy |

Khi xác nhận, hủy hoặc ghi nhận hoàn tiền, Reservation dùng `UPDATE ... RETURNING` để lấy dữ liệu vừa ghi trong cùng câu SQL. Khóa và kiểm tra nghiệp vụ diễn ra trước cập nhật.

Các index phục vụ job nền:

| Index | Phục vụ |
|---|---|
| `idx_booking_idempotency_expiry` (V3) | Xóa khóa idempotency hết hạn |
| `idx_bookings_hold_expiry` (partial, `status = 'HELD'`, V3) | Job hết hạn giữ chỗ |
| `idx_refresh_tokens_user_id`, `idx_refresh_tokens_expires_at` (V1) | Thu hồi phiên theo tài khoản, dọn token hết hạn |
| `idx_notification_jobs_claim_codes` và `idx_notification_jobs_claim_other` (partial, V10), `idx_notification_jobs_supersede` và `idx_notification_jobs_finished` (partial, V4) | Worker gửi email: claim job tới hạn, thay thế job cũ, dọn job đã kết thúc |
| `idx_notification_jobs_key_created` (partial, V13) | Kiểm tra đã xếp thư báo đăng ký cho cùng địa chỉ trong 24 giờ chưa, kể cả thư đã gửi |
| `idx_audit_log_occurred`, `idx_audit_log_actor`, `idx_audit_log_subject` (V5) | Tra cứu theo thời gian, tác nhân và đối tượng |

## 4.6. Migration theo module

[Flyway](adr/ADR-010-manage-data-ownership-and-schema.md) dựng trực tiếp 15 bảng trên hai schema. Mỗi migration thuộc một module sở hữu dữ liệu. `discovery`, `reporting`, `workflows` và `platform` không sở hữu bảng. V3 giữ nguyên tên `V3__core.sql` và checksum để tương thích với lịch sử Flyway. V3 tạo các bảng của `reservation` sau `identity` và `catalogue` vì khóa ngoại của chuyến và vé tham chiếu hai module này.

| Migration | Bảng |
|---|---|
| [V1 · Identity](../src/main/resources/db/migration/V1__identity.sql) | `roles`, `users`, `email_verifications`, `password_resets`, `refresh_tokens` |
| [V2 · Catalogue](../src/main/resources/db/migration/V2__catalogue.sql) | `locations`, `routes`, `bus_operators`, `vehicles` |
| [V3 · Reservation](../src/main/resources/db/migration/V3__core.sql) | `trips`, `bookings`, `booking_idempotency` |
| [V4 · Notification](../src/main/resources/db/migration/V4__notification.sql) | `notification_jobs` |
| [V5 · Audit](../src/main/resources/db/migration/V5__audit.sql) | `audit.audit_log` |
| [V6 · Reservation](../src/main/resources/db/migration/V6__booking_cancellation_policy.sql) | Chính sách hủy của từng vé |
| [V7 · Notification](../src/main/resources/db/migration/V7__trip_notice_recovery.sql) | `failed_at` đánh dấu thư hủy chuyến chờ xử lý thủ công. Hàm `public.retry_trip_notice(bigint)` xếp lại [một thư đã đối soát](07-deployment-and-operations.md#khôi-phục-thư-hủy-chuyến). |
| [V8 · Catalogue](../src/main/resources/db/migration/V8__catalogue_revision.sql) | `catalogue_revision` và bốn trigger cập nhật phiên bản trong giao dịch ghi danh mục |
| [V9 · Reservation](../src/main/resources/db/migration/V9__reservation_search_indexes.sql) | Năm chỉ mục hỗ trợ danh sách quản trị và kiểm tra tham chiếu |
| [V10 · Notification](../src/main/resources/db/migration/V10__notification_claim_index.sql) | Thay chỉ mục lấy việc đến hạn bằng hai chỉ mục theo nhóm ưu tiên |
| [V11 · Identity](../src/main/resources/db/migration/V11__identity_hardening.sql) | `totp_failed_attempts`, `totp_locked_until`; quyền `UPDATE` theo cột trên `users`; trigger chặn tự cấp ADMIN và trigger ghi audit khi đổi vai trò |
| [V12 · Notification](../src/main/resources/db/migration/V12__notification_security_alert.sql) | Mở rộng `ck_notification_jobs_kind` thêm `SECURITY_ALERT` (thư cảnh báo đổi mật khẩu, đặt lại mật khẩu, thiết lập và khóa TOTP) |
| [V13 · Notification](../src/main/resources/db/migration/V13__notification_notice_throttle.sql) | Index `(supersede_key, created_at)` để mỗi địa chỉ nhận tối đa một thư báo đăng ký mỗi 24 giờ |
| [V14 · Identity](../src/main/resources/db/migration/V14__admin_enrollment_code.sql) | Hai cột mã thiết lập 2FA, ràng buộc đi theo cặp và trigger tiêu thụ mã |

## 4.7. Migration và vận hành schema

Khởi tạo trên DB trống theo [hướng dẫn phân quyền và nạp dữ liệu mẫu](07-deployment-and-operations.md#khởi-tạo-và-phân-quyền-postgresql). [ADR-010](adr/ADR-010-manage-data-ownership-and-schema.md#thay-đổi-so-với-bản-gốc) so sánh hai lịch sử Flyway độc lập. Khi thay đổi entity hoặc DDL, đối chiếu [ERD](diagrams/erd/README.md) và [kiểm tra Java với schema](08-verification-and-validation.md#đối-chiếu-java-với-schema).

Kiểm tra lịch xe chồng lấn trước khi nhập dữ liệu từ hệ thống khác.

```sql
SELECT a.vehicle_id, a.id AS first_trip, b.id AS second_trip
FROM trips a
JOIN trips b ON a.vehicle_id = b.vehicle_id AND a.id < b.id
WHERE a.status <> 'CANCELLED' AND b.status <> 'CANCELLED'
  AND a.departure_time < b.arrival_time
  AND b.departure_time < a.arrival_time;
```

Để đối soát ghế của chuyến sắp đi, kiểm tra `available_seats + SUM(quantity)` của các booking `HELD` và `CONFIRMED` bằng sức chứa của chuyến.

```sql
SELECT t.id, t.available_seats,
       COALESCE(SUM(b.quantity), 0) AS taken_seats, t.seat_capacity
FROM trips t
LEFT JOIN bookings b ON b.trip_id = t.id AND b.status IN ('HELD', 'CONFIRMED')
WHERE t.status = 'SCHEDULED'
  AND t.departure_time > CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh'
GROUP BY t.id, t.seat_capacity
HAVING t.available_seats + COALESCE(SUM(b.quantity), 0) <> t.seat_capacity;
```

**Đọc tiếp** · [Mục lục](README.md) · [05 · Thiết kế API](05-api-design.md)
