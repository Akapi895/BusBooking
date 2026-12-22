# 4. Thiết kế cơ sở dữ liệu

- [4.1. Tổng quan](#41-tổng-quan)
- [4.2. Sơ đồ quan hệ (ERD)](#42-sơ-đồ-quan-hệ-erd)
- [4.3. Các bảng và trường chính](#43-các-bảng-và-trường-chính)
- [4.4. Ràng buộc toàn vẹn](#44-ràng-buộc-toàn-vẹn)
- [4.5. Index và tra cứu](#45-index-và-tra-cứu)
- [4.6. Kiểm tra dữ liệu](#46-kiểm-tra-dữ-liệu)

## 4.1. Tổng quan

BusBooking dùng một cơ sở dữ liệu PostgreSQL với 15 bảng trên hai schema:

- `public`: 13 bảng nghiệp vụ và bảng `catalogue_revision`.
- `audit`: bảng `audit_log`, lưu thao tác nhạy cảm.

Flyway tạo schema bằng các migration V1–V5 và lưu lịch sử trong `public.flyway_schema_history`. Mỗi bảng thuộc đúng một module. Chỉ module đó được truy vấn bảng bằng SQL.

Các module dùng chung giao dịch. Ví dụ, `reservation` trừ ghế (LC-17) và ghi vé (LC-18) trong cùng một giao dịch.

| Bảng                   | Module       | Lưu gì                                                                                |
| ----------------------- | ------------ | --------------------------------------------------------------------------------------- |
| `roles`               | identity     | Vai trò `USER` và `ADMIN`. `GUEST` không lưu trong bảng này                 |
| `users`               | identity     | Tài khoản, vai trò, trạng thái xác minh email, phiên bản token, TOTP của ADMIN |
| `email_verifications` | identity     | OTP xác minh email đang chờ, chỉ lưu HMAC                                          |
| `password_resets`     | identity     | Mã đặt lại mật khẩu đang chờ, chỉ lưu HMAC                                    |
| `refresh_tokens`      | identity     | Refresh token theo phiên đăng nhập, chỉ lưu SHA-256                               |
| `bus_operators`       | catalogue    | Nhà xe                                                                                 |
| `locations`           | catalogue    | Địa điểm đi và đến                                                              |
| `vehicles`            | catalogue    | Xe thuộc nhà xe                                                                       |
| `routes`              | catalogue    | Tuyến giữa hai địa điểm                                                           |
| `catalogue_revision`  | catalogue    | Số phiên bản của danh mục, giúp mọi instance biết khi nào cần nạp lại cache |
| `trips`               | reservation  | Chuyến khởi hành cụ thể, kèm sức chứa và số ghế trống                       |
| `bookings`            | reservation  | Vé của `USER`, từ lúc giữ chỗ đến lúc hoàn tiền                            |
| `booking_idempotency` | reservation  | Khóa `Idempotency-Key` của yêu cầu đặt vé, giữ 24 giờ                        |
| `notification_jobs`   | notification | Hàng đợi email. Người nhận và nội dung được mã hóa                         |
| `audit.audit_log`     | audit        | Sự kiện kiểm toán. Tài khoản ứng dụng chỉ được thêm và đọc              |

**Nguồn của schema và dữ liệu**

| Nội dung                                                  | Vị trí                                                  | Profile chạy |
| ---------------------------------------------------------- | --------------------------------------------------------- | ------------- |
| Schema                                                     | `src/main/resources/db/migration/` (V1–V5)             | Mọi profile  |
| Danh mục demo: địa điểm, nhà xe, tuyến, xe, chuyến | `src/main/resources/db/catalogue/R__demo_catalogue.sql` | `dev`       |
| Tài khoản và vé demo, chạy sau danh mục              | `src/main/resources/db/seed/R__dev_seed_data.sql`       | `dev`       |

## 4.2. Sơ đồ quan hệ (ERD)

Bản nguồn của sơ đồ (Mermaid, PlantUML, DBML) nằm trong [`diagrams/erd/`](diagrams/erd/README.md).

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

**Ghi chú về quan hệ**

- Mỗi tài khoản có tối đa một OTP xác minh email và một mã đặt lại mật khẩu đang chờ (quan hệ 1 – 0..1).
- Khi xóa tài khoản, các dòng trong `email_verifications`, `password_resets`, `refresh_tokens` và `booking_idempotency` bị xóa theo (`ON DELETE CASCADE`).
- `booking_idempotency.booking_id` là `NULL` khi yêu cầu đặt vé còn đang xử lý.
- `catalogue_revision`, `notification_jobs` và `audit.audit_log` không có khóa ngoại. Nhờ vậy, nhật ký vẫn giữ ID của đối tượng sau khi đối tượng đó bị xóa.

## 4.3. Các bảng và trường chính

**Quy ước thời gian.** Cột `TIMESTAMP` lưu giờ Việt Nam đúng như giá trị ứng dụng dùng. Cột `TIMESTAMPTZ` lưu một thời điểm tuyệt đối. Mọi kết nối của ứng dụng chạy `SET TIME ZONE 'Asia/Ho_Chi_Minh'` khi mở.

### 4.3.1. Tài khoản và xác thực

**`roles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `name` | VARCHAR(30) | Tên vai trò, duy nhất, chỉ nhận `USER` hoặc `ADMIN` |

**`users`**

| Trường                                                       | Kiểu                     | Ý nghĩa                                                                                                                                                                         |
| -------------------------------------------------------------- | ------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `full_name`, `phone`                                       | VARCHAR(100), VARCHAR(20) | Họ tên và số điện thoại, không được rỗng                                                                                                                              |
| `email`                                                      | VARCHAR(100)              | Email đăng nhập, duy nhất, lưu chữ thường và đã bỏ khoảng trắng hai đầu                                                                                           |
| `password`                                                   | VARCHAR(255)              | Mật khẩu băm dạng `$sha256-bcrypt$`: lấy SHA-256 của mật khẩu (UTF-8), mã hóa Base64, rồi băm bằng BCrypt                                                          |
| `role_id`                                                    | BIGINT                    | FK → `roles.id`. Tài khoản ứng dụng không được sửa |
| `status`                                                     | VARCHAR(20)               | `ACTIVE` (mặc định) hoặc `INACTIVE`                                                                                                                                       |
| `email_verified`                                             | BOOLEAN                   | Mặc định `FALSE`, không phụ thuộc `status`. Thành `TRUE` khi nhập đúng OTP hoặc khi đặt lại mật khẩu thành công                                           |
| `token_version`                                              | INT                       | Mặc định `0`. Tăng khi đăng xuất, đổi hoặc đặt lại mật khẩu, bật hoặc thay TOTP. JWT mang phiên bản cũ bị từ chối                                        |
| `totp_enabled`                                               | BOOLEAN                   | `TRUE` thì đăng nhập phải kèm mã TOTP                                                                                                                                    |
| `totp_secret_encrypted`                                      | BYTEA                     | Secret TOTP đang dùng, mã hóa AES-GCM                                                                                                                                         |
| `totp_last_step`                                             | BIGINT                    | Bước 30 giây của mã TOTP dùng gần nhất, chống dùng lại mã                                                                                                             |
| `totp_pending_secret_encrypted`, `totp_pending_expires_at` | BYTEA, TIMESTAMPTZ        | Secret mới đang chờ xác nhận khi thiết lập hoặc thay thiết bị. Hai cột cùng có giá trị hoặc cùng `NULL`                                                        |
| `totp_failed_attempts`, `totp_locked_until`                | INT, TIMESTAMPTZ          | Nhập sai TOTP 5 lần liên tiếp thì bị khóa 1 giờ. Trong thời gian khóa, mã đúng cũng bị từ chối. Bộ đếm về 0 khi nhập đúng hoặc khi bắt đầu khóa      |
| `totp_setup_code_hash`, `totp_setup_code_expires_at`       | VARCHAR(64), TIMESTAMPTZ  | SHA-256 và hạn của mã thiết lập 2FA lần đầu, do `deploy/admin-account.sql` cấp. Tài khoản ứng dụng chỉ được đọc. Trigger xóa hai cột khi 2FA được bật |
| `created_at`, `updated_at`                                 | TIMESTAMPTZ               | Trigger `trg_users_updated_at` giữ nguyên `created_at` và cập nhật `updated_at` ở mỗi lần UPDATE                                                                    |

**`email_verifications`**: OTP xác minh email đang chờ, mỗi tài khoản tối đa một dòng.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE` |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 của OTP. Không lưu mã gốc |
| `sent_at` | TIMESTAMPTZ | Lúc cấp mã. Gửi lại thì mã mới thay mã cũ |
| `expires_at` | TIMESTAMPTZ | Hạn của mã, phải sau `sent_at` |
| `failed_attempts` | INT | Số lần nhập sai, mặc định `0` |

**`password_resets`**: mã đặt lại mật khẩu đang chờ, mỗi tài khoản tối đa một dòng.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK, FK → `users.id`, `ON DELETE CASCADE`. Chỉ cấp mã cho tài khoản `ACTIVE`, kể cả khi chưa xác minh email |
| `code_hash` | VARCHAR(64) | HMAC-SHA256 của mã. Không lưu mã gốc |
| `sent_at` | TIMESTAMPTZ | Lúc cấp mã. Gửi lại thì mã mới thay mã cũ |
| `expires_at` | TIMESTAMPTZ | Hạn của mã, phải sau `sent_at` |
| `failed_attempts` | INT | Số lần nhập sai, mặc định `0` |

Khi nhập đúng mã, các thay đổi sau được ghi trong cùng một giao dịch:

| Luồng | Thay đổi |
|---|---|
| Xác minh email | Đặt `users.email_verified = TRUE`, xóa OTP |
| Đặt lại mật khẩu | Lưu mật khẩu mới, đặt `email_verified = TRUE`, tăng `token_version`, thu hồi mọi refresh token, xóa cả hai loại mã đang chờ |

**`refresh_tokens`**

| Trường                       | Kiểu       | Ý nghĩa                                                                                                                                                                                                       |
| ------------------------------ | ----------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `token_hash`                 | VARCHAR(64) | PK, SHA-256 của refresh token. Không lưu token gốc                                                                                                                                                          |
| `user_id`                    | BIGINT      | FK → `users.id`, `ON DELETE CASCADE`                                                                                                                                                                       |
| `token_version`              | INT         | `users.token_version` lúc cấp. Khác phiên bản hiện tại thì token mất hiệu lực                                                                                                                      |
| `created_at`, `expires_at` | TIMESTAMPTZ | Lúc cấp và lúc hết hạn. Hạn tính từ khi đăng nhập: 7 ngày với `USER`, 12 giờ với `ADMIN`. Với `ADMIN`, `created_at` của token hiện hành là mốc tính 30 phút không hoạt động |
| `revoked_at`                 | TIMESTAMPTZ | Lúc token bị xoay hoặc thu hồi. Dùng lại token đã xoay dẫn đến thu hồi mọi phiên                                                   |

### 4.3.2. Nhà xe, địa điểm và phương tiện

**`bus_operators`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `name` | VARCHAR(150) | Tên nhà xe, duy nhất (không phân biệt hoa thường) |
| `address` | VARCHAR(255) | Địa chỉ |
| `phone` | VARCHAR(20) | Số điện thoại Việt Nam |
| `email` | VARCHAR(100) | Email liên hệ, duy nhất, lưu chữ thường |
| `status` | VARCHAR(20) | `ACTIVE` hoặc `INACTIVE` |
| `created_at` | TIMESTAMP | Lúc tạo |

**`locations`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `name` | VARCHAR(100) | Tên địa điểm |
| `province` | VARCHAR(100) | Tỉnh hoặc thành phố |
| `address` | VARCHAR(255) | Địa chỉ. Bộ ba `(name, province, address)` không được trùng |

**`vehicles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `operator_id` | BIGINT | FK → `bus_operators.id`, nhà xe sở hữu |
| `license_plate` | VARCHAR(20) | Biển số, duy nhất, chữ hoa, không có khoảng trắng |
| `vehicle_type` | VARCHAR(50) | Loại xe |
| `seat_capacity` | INT | Số ghế hiện có của xe. Được chép sang `trips.seat_capacity` khi gán xe cho chuyến |
| `status` | VARCHAR(20) | `ACTIVE`, `INACTIVE` hoặc `MAINTENANCE` |
| `created_at` | TIMESTAMP | Lúc tạo |

**`catalogue_revision`**: chỉ có một dòng. Trigger tăng bộ đếm trong cùng giao dịch với thay đổi danh mục, còn tài khoản ứng dụng chỉ được đọc.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `singleton` | BOOLEAN | PK, luôn là `TRUE` để bảng chỉ có một dòng |
| `trips` | BIGINT | Tăng khi địa điểm, tuyến, xe hoặc nhà xe thay đổi |
| `locations` | BIGINT | Chỉ tăng khi địa điểm thay đổi |

### 4.3.3. Tuyến, chuyến và đặt vé

**`routes`**: hành trình giữa hai địa điểm.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `origin_id` | BIGINT | FK → `locations.id`, điểm đi |
| `destination_id` | BIGINT | FK → `locations.id`, điểm đến, phải khác điểm đi |
| `estimated_duration_minutes` | INT | Thời gian chạy dự kiến (phút), lớn hơn 0 |
| `status` | VARCHAR(20) | `ACTIVE` hoặc `INACTIVE` |

**`trips`**: một lần khởi hành cụ thể trên một tuyến.

| Trường                             | Kiểu         | Ý nghĩa                                                                                                                         |
| ------------------------------------ | ------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| `route_id`, `vehicle_id`         | BIGINT        | FK → `routes.id`, `vehicles.id`                                                                                              |
| `departure_time`, `arrival_time` | TIMESTAMP     | Giờ đi và giờ đến                                                                                                           |
| `price`                            | DECIMAL(12,2) | Giá vé hiện tại                                                                                                               |
| `seat_capacity`                    | INT           | Sức chứa của chuyến, chốt khi tạo chuyến hoặc đổi xe. Sửa sức chứa xe sau đó không ảnh hưởng chuyến đã tạo |
| `available_seats`                  | INT           | Số ghế trống, từ `0` đến `seat_capacity`                                                                                |
| `status`                           | VARCHAR(30)   | `SCHEDULED`, `IN_PROGRESS`, `COMPLETED` hoặc `CANCELLED`                                                                 |
| `created_at`                       | TIMESTAMP     | Lúc tạo                                                                                                                         |

**`bookings`**

| Trường                                | Kiểu                        | Ý nghĩa                                                                                                                    |
| --------------------------------------- | ---------------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| `user_id`, `trip_id`                | BIGINT                       | FK → `users.id`, `trips.id`                                                                                             |
| `booking_code`                        | VARCHAR(30)                  | Mã vé, duy nhất                                                                                                           |
| `passenger_name`, `passenger_phone` | VARCHAR(100), VARCHAR(20)    | Thông tin hành khách                                                                                                      |
| `quantity`                            | INT                          | Số ghế, lớn hơn 0                                                                                                        |
| `unit_price`, `total_amount`        | DECIMAL(12,2), DECIMAL(22,2) | Giá chốt lúc đặt, để đổi giá chuyến sau này không làm sai lịch sử. `total_amount = unit_price × quantity` |
| `status`                              | VARCHAR(30)                  | `HELD`, `CONFIRMED`, `EXPIRED`, `CANCELLED`, `REFUND_PENDING` hoặc `REFUNDED`                                   |
| `booked_at`                           | TIMESTAMP                    | Lúc đặt                                                                                                                   |
| `hold_expires_at`                     | TIMESTAMP                    | Hạn giữ chỗ. Chỉ có giá trị khi `HELD`                                                                              |
| `cancellation_notice_minutes`         | INT                          | Số phút `USER` phải hủy trước giờ đi, chốt lúc giữ chỗ (mặc định 30)                                        |
| `refunded_at`                         | TIMESTAMPTZ                  | Lúc `ADMIN` ghi nhận đã hoàn tiền. Chỉ có giá trị khi `REFUNDED`                                               |

Vòng đời vé:

| Từ                     | Sang               | Khi nào                                                                              | Ghế                                     |
| ----------------------- | ------------------ | ------------------------------------------------------------------------------------- | ---------------------------------------- |
| (mới)                  | `HELD`           | Đặt vé                                                                             | Trừ khỏi `trips.available_seats`     |
| `HELD`                | `CONFIRMED`      | Chủ vé, hoặc `ADMIN` đã xác thực 2FA, xác nhận trước `hold_expires_at` | Không đổi                             |
| `HELD`                | `EXPIRED`        | Job hết hạn giữ chỗ chạy                                                         | Trả lại                                |
| `HELD`, `CONFIRMED` | `CANCELLED`      | Hủy vé                                                                              | Trả lại                                |
| `HELD`                | `CANCELLED`      | Hủy chuyến                                                                          | Trả lại, chuyến chuyển `CANCELLED` |
| `CONFIRMED`           | `REFUND_PENDING` | Hủy chuyến                                                                          | Trả lại, chuyến chuyển `CANCELLED` |
| `REFUND_PENDING`      | `REFUNDED`       | `ADMIN` ghi nhận đã hoàn tiền ngoài hệ thống                                | Không đổi                             |

**`booking_idempotency`**

| Trường                     | Kiểu                | Ý nghĩa                                                                               |
| ---------------------------- | -------------------- | --------------------------------------------------------------------------------------- |
| `user_id`, `request_key` | BIGINT, VARCHAR(128) | PK ghép. `request_key` là giá trị header `Idempotency-Key`                      |
| `request_hash`             | VARCHAR(64)          | SHA-256 của nội dung yêu cầu (chuyến, hành khách, số vé)                       |
| `booking_id`               | BIGINT               | FK → `bookings.id`, `ON DELETE CASCADE`. `NULL` khi yêu cầu chưa xử lý xong |
| `expires_at`               | TIMESTAMPTZ          | 24 giờ sau khi tạo                               |

### 4.3.4. Hàng đợi email và nhật ký kiểm toán

**`notification_jobs`**

| Trường                            | Kiểu        | Ý nghĩa                                                                                                                                                                                  |
| ----------------------------------- | ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `kind`                            | VARCHAR(40)  | `VERIFY_EMAIL`, `PASSWORD_RESET`, `REGISTRATION_NOTICE`, `TRIP_CANCELLED` hoặc `SECURITY_ALERT`. Được dùng làm dữ liệu liên kết (AAD) khi mã hóa `payload`         |
| `supersede_key`                   | VARCHAR(100) | Ví dụ `verify-email:<userId>`. Khi thêm job mới cùng key, các job cũ đang chờ được đánh dấu kết thúc                                                                    |
| `payload`                         | BYTEA        | Người nhận và nội dung, mã hóa AES-GCM bằng `OTP_OUTBOX_SECRET`. Được xóa trắng khi job kết thúc                                                                          |
| `attempts`                        | INT          | Số lần worker đã nhận job. Mọi loại trừ `TRIP_CANCELLED` có tối đa 8 lần                     |
| `created_at`, `next_attempt_at` | TIMESTAMPTZ  | Lúc tạo và lần gửi sớm nhất tiếp theo. Khoảng chờ giữa hai lần thử tối đa 15 phút với thư hủy chuyến, 2 phút với thư khác                                          |
| `lease_until`                     | TIMESTAMPTZ  | Hạn giữ job của worker đang gửi (60 giây)                                                                                                                                            |
| `expires_at`                      | TIMESTAMPTZ  | Quá mốc này thì không gửi nữa, ví dụ OTP đã hết hạn                                                                                                                           |
| `failed_at`                       | TIMESTAMPTZ  | Chỉ dùng cho thư hủy chuyến cần đối soát (mất xác nhận gửi hoặc hết thời gian thử). Vẫn giữ `payload` |
| `finished_at`                     | TIMESTAMPTZ  | Lúc job kết thúc: đã gửi, bị thay thế, hết hạn hoặc hết lượt thử                                                                    |

**`audit.audit_log`** lưu sự kiện. Phần lớn sự kiện được ghi trong cùng giao dịch với thay đổi nghiệp vụ. Một số lần bị từ chối được ghi bằng giao dịch riêng.

| Trường                         | Kiểu                    | Ý nghĩa                                                                               |
| -------------------------------- | ------------------------ | --------------------------------------------------------------------------------------- |
| `id`                           | BIGINT                   | `GENERATED ALWAYS AS IDENTITY`, chỉ PostgreSQL được sinh giá trị                |
| `event_id`                     | UUID                     | Mã sự kiện, duy nhất                                                                |
| `occurred_at`                  | TIMESTAMPTZ              | Thời điểm do bên ghi cung cấp. Dùng để tính tuổi bản ghi                     |
| `recorded_at`                  | TIMESTAMPTZ              | `now()` lúc bắt đầu giao dịch, nên có thể sớm hơn `occurred_at`           |
| `action`                       | VARCHAR(60)              | Ví dụ `auth.login`, `trip.cancelled`, `booking.refunded`                        |
| `outcome`                      | VARCHAR(20)              | `SUCCEEDED`, `DENIED` hoặc `FAILED`                                              |
| `actor_id`                     | BIGINT                   | Tài khoản thực hiện, có thể `NULL`                                              |
| `subject_type`, `subject_id` | VARCHAR(40), VARCHAR(64) | Loại và mã đối tượng bị tác động, có thể `NULL`                          |
| `request_id`                   | VARCHAR(64)              | Mã request HTTP (`X-Request-Id`), có thể `NULL`                                  |
| `metadata`                     | JSONB                    | Thông tin thêm, mặc định `{}`. Không chứa email gốc hay thông tin xác thực |

Quyền thao tác trên `audit_log`:

| Thao tác | Quy tắc |
|---|---|
| `SELECT`, `INSERT` | Tài khoản ứng dụng được phép |
| `UPDATE`, `TRUNCATE` | Trigger luôn chặn, kể cả với chủ sở hữu bảng |
| `DELETE` | Trigger chỉ cho xóa dòng có `occurred_at` quá 90 ngày. Tài khoản ứng dụng không có quyền này, chỉ được gọi hàm `audit.prune_expired()` |

### 4.3.5. Dọn dữ liệu định kỳ

Các job dưới đây chạy trong chính ứng dụng Spring Boot (`@Scheduled`), không phải job của PostgreSQL.

| Bảng | Dữ liệu bị xóa | Chu kỳ | Mỗi lượt tối đa | Lớp chạy job |
|---|---|---|---|---|
| `refresh_tokens` | Token hết hạn | 60 giây | 1.000 dòng | `AuthService` |
| `users` | Tài khoản chưa xác minh email, tạo quá 7 ngày | 1 giờ | 500 dòng | `AuthService` |
| `booking_idempotency` | Khóa hết hạn (24 giờ) | 60 giây | 1.000 dòng | `ReservationJobs` |
| `notification_jobs` | Job đã kết thúc quá 1 ngày | 60 giây | Không giới hạn | `NotificationDeliveryWorker` |
| `audit.audit_log` | Sự kiện quá 90 ngày | 5 phút | 1.000 dòng | `AuditRetentionJob` |

## 4.4. Ràng buộc toàn vẹn

| Nhóm                                      | Quy tắc                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| ------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Khóa                                      | FK như ERD. `email_verifications.user_id`, `password_resets.user_id` vừa là PK vừa là FK. `booking_idempotency` có PK ghép `(user_id, request_key)`                                                                                                                                                                                                                                                                                                                                 |
| Duy nhất                                  | `roles.name`, `users.email`, `bus_operators.email`, `vehicles.license_plate`, `bookings.booking_code`, cặp có hướng `routes(origin_id, destination_id)` (tuyến chiều ngược lại là một dòng khác)                                                                                                                                                                                                                                                                          |
| Duy nhất, không phân biệt hoa thường | `bus_operators.name`; bộ ba `locations(name, province, address)`                                                                                                                                                                                                                                                                                                                                                                                                                              |
| Chuẩn hóa chuỗi                         | Tên, địa chỉ của nhà xe và địa điểm, loại xe: không có khoảng trắng thừa. Email (`users`, `bus_operators`): chữ thường. Biển số: chữ hoa, không có khoảng trắng. Điện thoại nhà xe khớp `^0([35789][0-9]{8}\|2[0-9]{9})$`                                                                                                                                                                                                                                     |
| Không rỗng                               | Họ tên, mật khẩu, điện thoại của tài khoản; tên nhà xe; các trường của địa điểm; biển số và loại xe; tên và điện thoại hành khách; `code_hash`; `token_hash`                                                                                                                                                                                                                                                                                                    |
| Giá trị trạng thái                     | CHECK giới hạn `roles.name` và cột `status` của `users`, `bus_operators`, `vehicles`, `routes`, `trips`, `bookings` theo danh sách giá trị cho phép                                                                                                                                                                                                                                                                                                                                    |
| Số và thời gian                         | `seat_capacity > 0`, `0 <= available_seats <= seat_capacity`, `price >= 0`, `estimated_duration_minutes > 0`, `arrival_time > departure_time`, `origin_id <> destination_id`, `quantity > 0`, `unit_price >= 0`, `total_amount >= 0`, các bộ đếm (`token_version`, `failed_attempts`, `totp_failed_attempts`, `attempts`) `>= 0`, `expires_at` sau `sent_at` hoặc `created_at`                                                                              |
| Cặp cột đi cùng nhau                   | `totp_pending_*` và `totp_setup_code_*` cùng có giá trị hoặc cùng `NULL`                                                                                                                                                                                                                                                                                                                                                                                                              |
| Lịch xe                                   | Exclusion constraint `trips_vehicle_schedule_no_overlap`: hai chuyến chưa hủy của cùng một xe không được chồng khoảng `[departure_time, arrival_time)`                                                                                                                                                                                                                                                                                                                             |
| Vé                                        | `hold_expires_at` có giá trị khi và chỉ khi `HELD`. `refunded_at` có giá trị khi và chỉ khi `REFUNDED`, và phải sau `booked_at` (tính theo giờ Việt Nam). `total_amount = unit_price × quantity`                                                                                                                                                                                                                                                                       |
| Hàng đợi email                          | `kind` thuộc 5 loại cho phép. Chỉ job `TRIP_CANCELLED` mới được có `failed_at`, và khi đó job chưa kết thúc và không bị worker nào giữ                                                                                                                                                                                                                                                                                                                                    |
| Nhật ký kiểm toán                      | `outcome` thuộc `SUCCEEDED`, `DENIED`, `FAILED`. Trigger chặn sửa, và chặn xóa dòng chưa quá 90 ngày                                                                                                                                                                                                                                                                                                                                                                                                |
| Vai trò tài khoản                       | Tài khoản ứng dụng chỉ được `UPDATE` một số cột của `users`, không gồm `role_id`, `email`, `status` và `totp_setup_code_*`. Trigger `trg_users_guard_role` từ chối (SQLSTATE `42501`) khi một role không thuộc chủ sở hữu bảng thêm tài khoản khác `USER` hoặc đổi `role_id`. Trigger `trg_users_audit_role_change` ghi `admin.role_changed` kèm `session_user` cho mọi lần đổi vai trò không đi qua `deploy/admin-account.sql` |

Những quy tắc không diễn đạt được bằng CHECK hay FK do tầng nghiệp vụ xử lý trong giao dịch:

- không bán quá số ghế trống;
- không đặt vé cho chuyến không còn hợp lệ;
- trả ghế khi hủy vé hoặc hết hạn giữ chỗ;
- giới hạn thời gian và số lần nhập sai OTP, mã đặt lại mật khẩu;
- chỉ chủ vé hoặc người có quyền mới thao tác được trên vé.

## 4.5. Index và tra cứu

Mỗi `PRIMARY KEY` và `UNIQUE` đều có index tương ứng. Bảng dưới liệt kê các index được tạo thêm.

| Nhóm                   | Index                                                                                                                                                                           | Phục vụ                                                                                                         |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| Tìm chuyến công khai | `idx_trips_bookable_departure (departure_time, id)`, `idx_trips_bookable_route_departure (route_id, departure_time, id)`, cả hai chỉ gồm chuyến `SCHEDULED` còn ghế | Trang tìm chuyến, có hoặc không lọc tuyến                                                                  |
| Lịch sử cá nhân     | `idx_bookings_user_booked_at (user_id, booked_at DESC, id DESC)`                                                                                                              | Phân trang vé của một `USER`                                                                                |
| Quản trị              | `idx_bookings_recent`, `idx_bookings_status_recent`                                                                                                                         | Danh sách vé mới nhất, có hoặc không lọc trạng thái                                                     |
|                         | `idx_trips_schedule`, `idx_trips_route_schedule`                                                                                                                            | Danh sách chuyến mọi trạng thái, có hoặc không lọc tuyến                                                |
|                         | `idx_trips_vehicle`                                                                                                                                                           | Kiểm tra xe đã có chuyến chưa, kể cả chuyến đã hủy                                                    |
|                         | `idx_bookings_trip_status (trip_id, status)`                                                                                                                                  | Tra cứu và đếm ghế đã bán theo chuyến                                                                    |
| Job vòng đời chuyến | `idx_trips_scheduled_departure` (chuyến `SCHEDULED`), `idx_trips_in_progress_arrival` (chuyến `IN_PROGRESS`)                                                          | Chuyển trạng thái chuyến theo giờ đi và giờ đến, kể cả chuyến đã hết ghế                         |
| Job vé và phiên      | `idx_bookings_hold_expiry` (vé `HELD`), `idx_booking_idempotency_expiry`                                                                                                 | Hết hạn giữ chỗ, xóa khóa idempotency cũ                                                                   |
|                         | `idx_refresh_tokens_user_id`, `idx_refresh_tokens_expires_at`                                                                                                               | Thu hồi phiên theo tài khoản, dọn token hết hạn                                                            |
| Hàng đợi email       | `idx_notification_jobs_claim_codes`, `idx_notification_jobs_claim_other`                                                                                                    | Worker lấy job tới hạn. Thư chứa mã (OTP, đặt lại mật khẩu) có index riêng để được gửi trước |
|                         | `idx_notification_jobs_supersede`, `idx_notification_jobs_finished`                                                                                                         | Thay thế job cũ cùng key, dọn job đã kết thúc                                                             |
|                         | `idx_notification_jobs_key_created`                                                                                                                                           | Kiểm tra đã gửi thư báo đăng ký cho cùng địa chỉ trong 24 giờ chưa, kể cả thư đã gửi xong    |
| Nhật ký kiểm toán   | `idx_audit_log_occurred`, `idx_audit_log_actor`, `idx_audit_log_subject`                                                                                                  | Tra cứu theo thời gian, theo người thực hiện, theo đối tượng                                            |

Khi xác nhận, hủy vé hoặc ghi nhận hoàn tiền, `reservation` dùng `UPDATE ... RETURNING` để lấy luôn dòng vừa ghi, không cần đọc lại. Khóa dòng và kiểm tra nghiệp vụ chạy trước câu UPDATE.

## 4.6. Kiểm tra dữ liệu

**Kiểm tra lịch xe chồng nhau** trước khi nhập dữ liệu từ hệ thống khác:

```sql
SELECT a.vehicle_id, a.id AS first_trip, b.id AS second_trip
FROM trips a
JOIN trips b ON a.vehicle_id = b.vehicle_id AND a.id < b.id
WHERE a.status <> 'CANCELLED' AND b.status <> 'CANCELLED'
  AND a.departure_time < b.arrival_time
  AND b.departure_time < a.arrival_time;
```

**Đối soát ghế** của các chuyến sắp đi. Với mỗi chuyến, số ghế trống cộng số ghế của vé `HELD` và `CONFIRMED` phải bằng sức chứa. Câu lệnh dưới trả về các chuyến bị lệch:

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

**Đọc tiếp**

- [Mục lục tài liệu](README.md)
- [Chương 05 · Thiết kế API](05-api-design.md)
