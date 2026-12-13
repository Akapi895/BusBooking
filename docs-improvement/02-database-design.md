# 2. Thiết kế Database

## 2.1. Tổng quan

BusBooking sử dụng **PostgreSQL** để quản lý tài khoản, phân quyền, xác thực email, đặt lại mật khẩu, phiên đăng nhập, nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe, đặt vé, hàng đợi email và nhật ký kiểm toán. **Flyway** quản lý thay đổi schema thông qua các migration SQL trong source code.

Hệ thống dùng hai database:

- **DB chính:** dữ liệu nghiệp vụ.
- **DB audit riêng:** chỉ chứa `audit_log`, chỉ ghi thêm (xem [2.3.4](#234-hàng-đợi-email-và-nhật-ký-kiểm-toán)).

Thiết kế tách các thực thể theo trách nhiệm để hạn chế trùng lặp dữ liệu. Schema dùng:

- khóa chính (PK), khóa ngoại (FK);
- ràng buộc duy nhất (UNIQUE), điều kiện kiểm tra (CHECK);
- một exclusion constraint.

Mỗi bảng thuộc đúng một module của backend, và chỉ module đó được truy vấn bảng bằng SQL (xem [03 §3.3](03-system-architecture.md#33-sở-hữu-dữ-liệu)).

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
| `trips` | core | Lịch khởi hành cụ thể của một tuyến, kèm sức chứa và số ghế còn trống |
| `bookings` | core | Đơn đặt vé của `USER`, gồm giữ chỗ và hoàn tiền |
| `booking_idempotency` | core | Khóa `Idempotency-Key` của yêu cầu tạo booking, giữ 24 giờ |
| `notification_jobs` | notification | Hàng đợi email bền vững; người nhận và nội dung được mã hóa |
| `audit_events` | audit | Sự kiện kiểm toán chờ chuyển sang DB audit |
| `verification_outbox` | không ai | Hàng đợi OTP cũ, **không còn được đọc hay ghi**; chờ migration dọn |
| `audit_log` (DB audit) | audit | Nhật ký kiểm toán chính thức, chỉ ghi thêm |

> **Nguồn chính xác của schema:**
>
> - **DB chính:** các file Flyway trong `src/main/resources/db/migration/` (V1–V35 liên tục, cấu hình bằng `spring.flyway.locations`).
> - **DB audit:** `src/main/resources/db/audit/` (V1), lịch sử Flyway ở bảng riêng `flyway_audit_history`.
> - **Dữ liệu demo:** hai repeatable migration, profile `test` không chạy cả hai:
>   - `src/main/resources/db/catalogue/R__demo_catalogue.sql`: địa điểm, nhà xe, tuyến, xe, chuyến; bật ở profile `dev` và cấu hình deploy cloud qua `spring.flyway.locations`;
>   - `src/main/resources/db/seed/R__dev_seed_data.sql`: tài khoản và vé demo, chỉ profile `dev`, chạy sau danh mục.

## 2.2. Sơ đồ quan hệ (ERD)

Bản nguồn đầy đủ (Mermaid, PlantUML và DBML cho dbdiagram.io) nằm trong [`phase-2/diagrams/erd/`](phase-2/diagrams/erd/): [`README.md`](phase-2/diagrams/erd/README.md), [`erd.mmd`](phase-2/diagrams/erd/erd.mmd), [`erd.puml`](phase-2/diagrams/erd/erd.puml), [`database.dbml`](phase-2/diagrams/erd/database.dbml).

```mermaid
erDiagram
    ROLES ||--o{ USERS : grants
    USERS ||--o| EMAIL_VERIFICATIONS : verifies
    USERS ||--o| PASSWORD_RESETS : resets
    USERS ||--o{ REFRESH_TOKENS : sessions
    USERS ||--o{ VERIFICATION_OUTBOX : unused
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
    VERIFICATION_OUTBOX {
        bigint id PK
        bigint user_id FK "bảng không còn dùng"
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
        timestamp hold_expires_at
        timestamptz refunded_at
        timestamptz notice_due_at "không còn dùng"
        int notice_attempts "không còn dùng"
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
        timestamptz next_attempt_at
        timestamptz lease_until
        timestamptz expires_at
        timestamptz finished_at
    }
    AUDIT_EVENTS {
        bigint id PK
        uuid event_id UK
        timestamptz occurred_at
        varchar action
        varchar outcome
        bigint actor_id
        varchar subject_type
        varchar subject_id
        text metadata
        timestamptz next_attempt_at
    }
```

Quan hệ `USERS` – `EMAIL_VERIFICATIONS` và `USERS` – `PASSWORD_RESETS` là **1 – 0..1**: mỗi tài khoản có nhiều nhất một challenge OTP và một challenge đặt lại mật khẩu đang được lưu. `booking_idempotency.booking_id` để trống trong lúc yêu cầu đang xử lý. Các quan hệ một–nhiều khác được thể hiện bằng khóa ngoại ở bảng phía nhiều. Các FK từ `email_verifications`, `password_resets`, `refresh_tokens`, `booking_idempotency` (và bảng cũ `verification_outbox`) dùng `ON DELETE CASCADE`.

`notification_jobs` và `audit_events` không có khóa ngoại: dữ liệu trong đó là bản ghi độc lập do module khác gửi vào. `audit_events.actor_id` chỉ là ID tham chiếu.

## 2.3. Các bảng và trường chính

> **Quy ước thời gian (V27):** cột `TIMESTAMP` (không múi giờ) lưu **giờ Việt Nam** (`Asia/Ho_Chi_Minh`) theo đúng giá trị ứng dụng làm việc; cột `TIMESTAMPTZ` lưu thời điểm tuyệt đối. Mỗi kết nối của ứng dụng đặt `SET TIME ZONE 'Asia/Ho_Chi_Minh'`, và V27 đặt múi giờ mặc định của database thành `Asia/Ho_Chi_Minh` nếu tài khoản migration là chủ database.

### 2.3.1. Tài khoản và xác thực

**`roles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `name` | VARCHAR(30) | Vai trò duy nhất: `USER`, `ADMIN` (CHECK `ck_roles_name`, V31) |

**`users`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK |
| `full_name` | VARCHAR(100) | Họ tên |
| `email` | VARCHAR(100) | Email đăng nhập, duy nhất, lưu dạng chữ thường đã trim |
| `password` | VARCHAR(255) | Hash mật khẩu |
| `phone` | VARCHAR(20) | Số điện thoại |
| `role_id` | BIGINT | FK → `roles.id` |
| `status` | VARCHAR(20) | Trạng thái tài khoản: `ACTIVE`, `INACTIVE` (mặc định `ACTIVE`) |
| `email_verified` | BOOLEAN | `NOT NULL DEFAULT FALSE`, độc lập với `status` |
| `token_version` | INT | `NOT NULL DEFAULT 0`, `>= 0`; tăng khi đăng xuất, đặt lại hoặc đổi mật khẩu; JWT mang phiên bản cũ bị từ chối (V23) |
| `totp_secret_encrypted` | BYTEA | Secret TOTP đang dùng của ADMIN, mã hóa AES-GCM (V29) |
| `totp_enabled` | BOOLEAN | `NOT NULL DEFAULT FALSE`; bật thì đăng nhập phải kèm mã TOTP (V29) |
| `totp_last_step` | BIGINT | Bước thời gian 30 giây của mã đã dùng gần nhất, chống dùng lại mã (V29) |
| `totp_pending_secret_encrypted`, `totp_pending_expires_at` | BYTEA, TIMESTAMPTZ | Secret mới đang chờ xác nhận khi thiết lập hoặc thay thiết bị; hai cột cùng có hoặc cùng `NULL` (V30) |
| `created_at`, `updated_at` | TIMESTAMPTZ | Mốc thời gian tạo/cập nhật; trigger `trg_users_updated_at` giữ nguyên `created_at` và cập nhật `updated_at` mỗi lần UPDATE |

**`email_verifications`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE` |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 digest, không lưu OTP thô |
| `expires_at` | TIMESTAMPTZ | Hạn OTP |
| `sent_at` | TIMESTAMPTZ | Thời gian gửi |
| `failed_attempts` | INT | Số lần xác thực sai |

Khi xác minh thành công, challenge được xóa và `users.email_verified` được chuyển thành `TRUE` trong cùng giao dịch. Khi gửi lại OTP, challenge được thay mới.

Challenge mới có hiệu lực ngay khi được ghi, cùng transaction với job email `VERIFY_EMAIL` trong `notification_jobs`.

**`refresh_tokens`** (V28)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `token_hash` | VARCHAR(64) | PK, SHA-256 của refresh token; không lưu token thô |
| `user_id` | BIGINT | FK → `users.id`, `ON DELETE CASCADE` |
| `token_version` | INT | `users.token_version` lúc cấp; khác phiên bản hiện tại thì token vô hiệu |
| `created_at`, `expires_at` | TIMESTAMPTZ | Thời điểm cấp và hết hạn (mặc định 7 ngày), `expires_at > created_at` |
| `revoked_at` | TIMESTAMPTZ | Thời điểm token bị xoay vòng hoặc thu hồi; dùng lại token đã thu hồi sẽ thu hồi mọi phiên của tài khoản |

Job định kỳ (mặc định mỗi 60 giây) xóa token đã hết hạn.

**`verification_outbox`** (V19, không còn dùng): hàng đợi OTP trước khi có `notification_jobs`. Ứng dụng không còn đọc hay ghi bảng này; một migration sau sẽ xóa nó.

**`password_resets`** (V24)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE` |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 digest của mã đặt lại, không lưu mã thô |
| `sent_at` | TIMESTAMPTZ | Thời gian gửi |
| `expires_at` | TIMESTAMPTZ | Hạn mã, phải sau `sent_at` |
| `failed_attempts` | INT | Số lần nhập sai (`DEFAULT 0`) |

Khi đặt lại mật khẩu thành công, mật khẩu mới được lưu, `users.token_version` tăng 1, mọi refresh token bị thu hồi và challenge bị xóa.

### 2.3.2. Nhà xe, địa điểm và phương tiện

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

### 2.3.3. Tuyến, chuyến và đặt vé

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
| `seat_capacity` | INT | Sức chứa của chuyến, chốt khi tạo chuyến hoặc đổi xe (V32) |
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
| `total_amount` | DECIMAL(22,2) | Tổng tiền tại thời điểm đặt, mở rộng ở V21 |
| `status` | VARCHAR(30) | Trạng thái đặt vé: `HELD`, `CONFIRMED`, `EXPIRED`, `CANCELLED`, `REFUND_PENDING`, `REFUNDED` |
| `booked_at` | TIMESTAMP | Thời điểm đặt (giờ Việt Nam) |
| `hold_expires_at` | TIMESTAMP | Hạn giữ chỗ (giờ Việt Nam); bắt buộc khi `HELD`, đặt về `NULL` khi xác nhận, hết hạn hoặc hủy (V26) |
| `refunded_at` | TIMESTAMPTZ | Thời điểm `ADMIN` đánh dấu `REFUNDED` (V25) |
| `notice_due_at`, `notice_attempts` | TIMESTAMPTZ, INT | Hàng đợi email hủy chuyến cũ (V25). **Không còn dùng**: email hủy chuyến nay là job `TRIP_CANCELLED` trong `notification_jobs` |

Giữ `unit_price` và `total_amount` trong booking để không làm thay đổi lịch sử thanh toán khi giá của chuyến thay đổi.

Vòng đời trạng thái booking: tạo mới là `HELD` (ghế đã trừ khỏi `trips.available_seats`) → `CONFIRMED` khi `USER` sở hữu vé hoặc `ADMIN` đã xác thực 2FA xác nhận trước `hold_expires_at`, hoặc `EXPIRED` khi job hết hạn giữ chỗ chạy (ghế được trả lại). `HELD`/`CONFIRMED` → `CANCELLED` khi hủy booking (ghế được trả lại). Khi hủy chuyến, `HELD` → `CANCELLED` và `CONFIRMED` → `REFUND_PENDING`. `ADMIN` chuyển `REFUND_PENDING` → `REFUNDED` sau khi hoàn tiền ngoài hệ thống.

**`booking_idempotency`** (V17)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | Một phần PK, FK → `users.id`, `ON DELETE CASCADE` |
| `request_key` | VARCHAR(128) | Giá trị header `Idempotency-Key`, một phần PK |
| `request_hash` | VARCHAR(64) | SHA-256 của nội dung yêu cầu (chuyến, hành khách, số vé) |
| `booking_id` | BIGINT | FK → `bookings.id`, `ON DELETE CASCADE`; `NULL` khi yêu cầu chưa hoàn tất |
| `expires_at` | TIMESTAMPTZ | Hạn của khóa (24 giờ sau khi tạo); job định kỳ xóa bản ghi hết hạn |

### 2.3.4. Hàng đợi email và nhật ký kiểm toán

**`notification_jobs`** (V33)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | BIGINT | PK, identity |
| `kind` | VARCHAR(40) | `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED`; là dữ liệu liên kết khi mã hóa payload |
| `supersede_key` | VARCHAR(100) | Ví dụ `verify-email:<userId>`; job mới cùng key kết thúc job cũ còn chờ |
| `payload` | BYTEA | Người nhận và nội dung email, mã hóa AES-GCM bằng `OTP_OUTBOX_SECRET`; đặt rỗng khi job kết thúc |
| `attempts` | INT | Số lần đã claim, tối đa 8 |
| `created_at`, `next_attempt_at` | TIMESTAMPTZ | Thời điểm tạo và lần thử gửi sớm nhất tiếp theo (backoff 5 s → 120 s) |
| `lease_until` | TIMESTAMPTZ | Hạn giữ job của worker đang gửi (60 giây) |
| `expires_at` | TIMESTAMPTZ | Quá hạn thì không gửi nữa (ví dụ OTP đã hết hiệu lực) |
| `finished_at` | TIMESTAMPTZ | Thời điểm kết thúc (gửi xong, bị thay thế, hết hạn hoặc hết lượt thử); job kết thúc được xóa sau một ngày |

**`audit_events`** (V34, DB chính): sự kiện kiểm toán được ghi trong cùng transaction với thay đổi nó mô tả, chờ worker chuyển sang DB audit.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `event_id` | UUID | Duy nhất; dùng để chống trùng khi chuyển lại |
| `occurred_at` | TIMESTAMPTZ | Thời điểm xảy ra |
| `action` | VARCHAR(60) | Ví dụ `auth.login`, `trip.cancelled`, `booking.refunded` |
| `outcome` | VARCHAR(20) | `SUCCEEDED`, `DENIED`, `FAILED` |
| `actor_id`, `subject_type`, `subject_id`, `request_id` | | Ai làm, trên đối tượng nào, thuộc request nào |
| `metadata` | TEXT | JSON ngắn; không chứa email hay dữ liệu cá nhân thô |
| `attempts`, `next_attempt_at`, `lease_until` | | Trạng thái chuyển; gửi lỗi thì thử lại, chờ tối đa 5 phút giữa hai lần |

Sự kiện được xóa khỏi `audit_events` sau khi DB audit nhận.

**`audit_log`** (DB audit, `db/audit/V1`): cùng các trường sự kiện, thêm `recorded_at`, `metadata` kiểu JSONB, `event_id` duy nhất.

- Trigger `audit_log_append_only` chặn `UPDATE`, `TRUNCATE` và mọi `DELETE` trừ bản ghi cũ hơn 90 ngày.
- Quyền `UPDATE`, `DELETE`, `TRUNCATE` bị thu hồi khỏi `PUBLIC`. Tài khoản ứng dụng (`AUDIT_DB_USERNAME`) chỉ có `INSERT` và `SELECT`.
- Index theo thời điểm, theo `actor_id` và theo đối tượng.

## 2.4. Ràng buộc toàn vẹn

| Nhóm | Quy tắc đáng chú ý |
|---|---|
| Khóa chính/ngoại | Liên kết đúng các bảng như ERD; `email_verifications.user_id` và `password_resets.user_id` đồng thời là PK và FK; `booking_idempotency` có PK ghép `(user_id, request_key)` |
| Duy nhất | `roles.name`, `users.email`, `vehicles.license_plate`, `bookings.booking_code` |
| Vai trò (V31) | `ck_roles_name` chỉ cho phép `USER` và `ADMIN` |
| Nhà xe (V13) | Tên/địa chỉ được chuẩn hóa khoảng trắng, email chữ thường, số điện thoại theo mẫu `^0([35789][0-9]{8}\|2[0-9]{9})$`; tên (không phân biệt hoa/thường) và email phải duy nhất |
| Địa điểm (V12) | Các trường được chuẩn hóa khoảng trắng; bộ ba `(name, province, address)` duy nhất theo so sánh không phân biệt hoa/thường |
| Tuyến (V14) | Cặp có hướng `(origin_id, destination_id)` không được trùng; tuyến ngược chiều là bản ghi khác |
| Phương tiện (V15) | Biển số chuẩn hóa thành uppercase, bỏ khoảng trắng và phải duy nhất; loại xe được chuẩn hóa khoảng trắng |
| Lịch xe (V18) | Exclusion constraint `trips_vehicle_schedule_no_overlap`: hai chuyến không `CANCELLED` trên cùng xe không được có khoảng `[departure_time, arrival_time)` chồng nhau |
| Giữ chỗ (V26) | `ck_bookings_hold_expiry`: booking `HELD` phải có `hold_expires_at` |
| Sức chứa chuyến (V32) | `ck_trips_seat_capacity`: `seat_capacity > 0 AND available_seats <= seat_capacity` |
| TOTP chờ xác nhận (V30) | `ck_users_totp_pending_pair`: secret chờ và hạn của nó cùng có hoặc cùng `NULL` |
| Refresh token (V28) | `token_hash` không rỗng, `token_version >= 0`, `expires_at > created_at` |
| Hàng đợi email (V33) | `kind` thuộc bốn loại hợp lệ, `attempts >= 0` |
| Audit | `audit_events.outcome` thuộc `SUCCEEDED`/`DENIED`/`FAILED`; `audit_log` chỉ ghi thêm (trigger) |
| Trạng thái | CHECK giới hạn giá trị `status` của `roles.name`, `users`, `bus_operators`, `vehicles`, `routes`, `trips`, `bookings` như mô tả ở mục 2.3 |
| Chuỗi không rỗng | Họ tên, mật khẩu, điện thoại của tài khoản; tên nhà xe; các trường địa điểm; biển số, loại xe; tên/điện thoại hành khách; `code_hash` của challenge |
| CHECK cơ bản | `seat_capacity > 0`, `estimated_duration_minutes > 0`, `price >= 0`, `available_seats >= 0`, `arrival_time > departure_time`, `quantity > 0`, `unit_price >= 0`, `total_amount >= 0`, `origin_id <> destination_id`, `token_version >= 0`, `failed_attempts >= 0` và `expires_at > sent_at` của `email_verifications`/`password_resets` |

Các quy tắc vượt phạm vi CHECK/FK do **tầng nghiệp vụ và transaction** xử lý (xem [03 §3.6](03-system-architecture.md#36-ranh-giới-transaction-và-thứ-tự-khóa)), gồm: không bán vượt số ghế trống; không đặt vé cho chuyến không hợp lệ; hoàn ghế khi hủy booking hợp lệ hoặc khi giữ chỗ hết hạn; giới hạn thời gian và số lần nhập sai OTP/mã đặt lại mật khẩu; chỉ chủ sở hữu hoặc người có thẩm quyền được thao tác với booking.

## 2.5. Index và tra cứu

Các khóa `PRIMARY KEY`/`UNIQUE` tạo hoặc dựa trên index tương ứng trong PostgreSQL. Nhóm truy vấn đáng quan tâm khi đánh giá hiệu năng gồm:

| Truy vấn | Trường truy vấn liên quan |
|---|---|
| Đăng nhập | `users.email` |
| Tra cứu challenge | `email_verifications.user_id`, `password_resets.user_id` |
| Tìm tuyến | `routes.origin_id`, `routes.destination_id` |
| Tìm chuyến | `trips.route_id`, `trips.departure_time` |
| Lịch sử đặt vé | `bookings.user_id` |
| Danh sách booking của chuyến | `bookings.trip_id` |

V20 thêm hai partial index cho chuyến `SCHEDULED` còn ghế theo `(departure_time, id)` và `(route_id, departure_time, id)`. Index `bookings(user_id, booked_at DESC, id DESC)` hỗ trợ phân trang lịch sử cá nhân.

V22 thêm index `bookings(trip_id, status)` để quản trị tra cứu và đếm ghế đã bán theo chuyến. Hai partial index theo giờ đi của chuyến `SCHEDULED` và giờ đến của chuyến `IN_PROGRESS` hỗ trợ job chuyển trạng thái, kể cả khi chuyến đã hết ghế.

Các index phục vụ job nền:

| Index | Phục vụ |
|---|---|
| `idx_booking_idempotency_expiry` (V17) | Xóa khóa idempotency hết hạn |
| `idx_bookings_hold_expiry` (partial, `status = 'HELD'`, V26) | Job hết hạn giữ chỗ |
| `idx_refresh_tokens_user_id`, `idx_refresh_tokens_expires_at` (V28) | Thu hồi phiên theo tài khoản, dọn token hết hạn |
| `idx_notification_jobs_due`, `idx_notification_jobs_supersede`, `idx_notification_jobs_finished` (partial, V33) | Worker gửi email: claim job tới hạn, thay thế job cũ, dọn job đã kết thúc |
| `idx_audit_events_due` (V34) | Worker chuyển sự kiện audit |

Các index của bảng cũ (`idx_verification_outbox_*` của V19, `idx_bookings_notice_due` của V25) vẫn tồn tại nhưng không còn được dùng.

## 2.6. Migration Phase 2 (V17–V35)

Xem [hồ sơ đối chiếu PostgreSQL](phase-2/db/README.md) để kiểm tra schema, ánh xạ Java và kế hoạch truy vấn.

| Phiên bản | Thay đổi |
|---|---|
| V17 | `booking_idempotency` giữ hash yêu cầu và ID booking theo cặp `(user_id, request_key)`. Bản ghi hết hạn sau 24 giờ. |
| V18 | Exclusion constraint GiST với `btree_gist` chặn hai khoảng giờ chồng nhau trên cùng xe. Khoảng giờ gồm thời điểm đi và loại thời điểm đến. Chuyến `CANCELLED` không tham gia ràng buộc. |
| V19 | `verification_outbox` giữ nội dung OTP đã mã hóa, số lần gửi và thời điểm có thể thử lại. Worker xóa nội dung mã hóa khi hoàn tất hoặc hết hạn. |
| V20 | Thêm index tìm chuyến còn ghế và phân trang lịch sử. |
| V21 | Mở rộng `bookings.total_amount` thành `NUMERIC(22,2)`. |
| V22 | Thêm index booking theo chuyến và partial index tìm chuyến tới mốc chuyển trạng thái. |
| V23 | Thêm `users.token_version` (`DEFAULT 0`, `>= 0`) để thu hồi JWT khi đăng xuất/đổi mật khẩu. |
| V24 | Tạo `password_resets`, cùng cấu trúc với `email_verifications`, cho chức năng quên/đặt lại mật khẩu. |
| V25 | Thêm trạng thái booking `REFUND_PENDING`, `REFUNDED` và các cột `refunded_at`, `notice_due_at`, `notice_attempts` cùng partial index `idx_bookings_notice_due` cho hoàn tiền khi hủy chuyến. |
| V26 | Thêm trạng thái booking `HELD`, `EXPIRED`, cột `hold_expires_at`, CHECK `ck_bookings_hold_expiry` và partial index `idx_bookings_hold_expiry` cho giữ chỗ trước khi xác nhận. |
| V27 | Cộng 7 giờ cho dữ liệu cũ của các cột `TIMESTAMP` (`trips.departure_time/arrival_time`, `bookings.booked_at/hold_expires_at`, `bus_operators.created_at`, `vehicles.created_at`) để chúng lưu giờ Việt Nam thay vì UTC; đặt múi giờ mặc định của database thành `Asia/Ho_Chi_Minh` (bỏ qua nếu không phải chủ database). |
| V28 | Tạo `refresh_tokens` cho phiên đăng nhập có refresh token xoay vòng. |
| V29 | Thêm cột TOTP vào `users` (`totp_secret_encrypted`, `totp_enabled`, `totp_last_step`) cho 2FA của ADMIN. |
| V30 | Tách secret TOTP đang chờ xác nhận ra cột riêng (`totp_pending_*`), xóa secret dở dang của tài khoản chưa bật 2FA. |
| V31 | Bỏ vai trò `SUPER_ADMIN`: tài khoản cũ chuyển thành `ADMIN`, tăng `token_version`, xóa refresh token cũ, bỏ index một-super-admin của V11, siết `ck_roles_name` ([ADR-007](phase-2/adr/ADR-007-super-admin-demotion.md)). |
| V32 | Thêm `trips.seat_capacity` (điền từ xe, không nhỏ hơn số ghế đã bán) và `ck_trips_seat_capacity` ([ADR-004](phase-2/adr/ADR-004-trip-seat-capacity.md)). |
| V33 | Tạo `notification_jobs` thay cho `verification_outbox` và cột `bookings.notice_*` ([ADR-005](phase-2/adr/ADR-005-notification-jobs.md)). Trước khi nâng cấp phải xả hết hàng đợi cũ. |
| V34 | Tạo `audit_events` (staging trong DB chính) ([ADR-006](phase-2/adr/ADR-006-audit-separate-database.md)). |
| V35 | Thu hồi phiên cũ của `ADMIN` và tạo trigger tăng `token_version` khi thay đổi trạng thái hoặc khóa TOTP đang dùng. |
| audit V1 | DB audit: tạo `audit_log`, trigger chỉ ghi thêm, thu hồi quyền sửa/xóa. |

Trước khi áp dụng V18 vào DB có dữ liệu cũ, kiểm tra lịch trùng bằng truy vấn dưới đây. Migration sẽ dừng với ID của một cặp chuyến xung đột nếu còn dữ liệu cần xử lý. Tài khoản migration cần quyền tạo extension `btree_gist` hoặc extension phải được quản trị DB cài trước.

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

## 2.7. Migration và vận hành schema

Schema được quản lý bởi **Flyway** khi ứng dụng khởi động, với 35 file V1–V35 cho DB chính (V17–V35 xem mục 2.6) và một file cho DB audit. Các mốc thay đổi đáng chú ý đã đối chiếu migration là:

| Migration | Nội dung đối chiếu từ migration SQL |
|---|---|
| V1–V8 | Tạo `roles` (kèm dữ liệu `USER`, `ADMIN`), `users` (kèm trigger cập nhật `updated_at`), `bus_operators`, `locations`, `vehicles`, `routes`, `trips`, `bookings` |
| V9, V10 | V9 tạo `email_verifications`; V10 chỉ thêm `users.email_verified BOOLEAN NOT NULL DEFAULT FALSE` |
| V11 | Thêm vai trò `SUPER_ADMIN` và giới hạn tối đa một tài khoản giữ vai trò này (đã bỏ ở V31) |
| V12 | Chuẩn hóa và ràng buộc duy nhất dữ liệu địa điểm |
| V13 | Chuẩn hóa và kiểm soát trùng nhà xe |
| V14 | Ràng buộc duy nhất tuyến theo cặp điểm đi/đến có hướng |
| V15, V16 | V15 chuẩn hóa/kiểm soát biển số và thêm hai index tăng tốc; V16 bỏ bốn index tăng tốc của V14/V15, giữ toàn bộ ràng buộc toàn vẹn |

Không sửa nội dung migration đã áp dụng trên database đang sử dụng. Nếu cần thay đổi schema, tạo migration mới và kiểm tra tương thích với dữ liệu cũ.
