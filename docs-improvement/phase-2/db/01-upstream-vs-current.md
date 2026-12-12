# 1. Database upstream và hiện tại

So sánh schema upstream `fd6b5f3` (Flyway V1–V16, mô tả trong [`docs-upstream/02-database-design.md`](../../../docs-upstream/02-database-design.md)) với schema hiện tại (V1–V20, mô tả trong [`docs-improvement/02-database-design.md`](../../02-database-design.md)). Mỗi thay đổi ghi kèm mục đích và yêu cầu nghiệp vụ (FR/BR trong [`01-overview-and-requirements.md`](../../01-overview-and-requirements.md)) mà nó phục vụ.

## 1.1. Cách đối chiếu

Không so bằng mắt hai tài liệu. Hai database được dựng từ chính các file migration rồi so catalog PostgreSQL:

- `up16`: chạy V1–V16. File V1–V16 hiện tại giống hệt nhánh `upstream-main` (`git diff origin/upstream-main -- src/main/resources/db/migration` rỗng ở phần V1–V16).
- `cur20`: chạy V1–V20.
- Lấy danh sách cột (kiểu, `NOT NULL`, default), ràng buộc (`pg_get_constraintdef`), index (`pg_indexes`) và extension của từng DB, rồi `diff`.

| | Upstream (V1–V16) | Hiện tại (V1–V20) |
|---|---:|---:|
| Bảng | 9 | 13 |
| Cột | 60 | 94 |
| Ràng buộc (PK, FK, UNIQUE, CHECK, EXCLUDE) | 63 | 81 |
| Index (kể cả index của PK/UNIQUE) | 18 | 36 |
| Extension ngoài `plpgsql` | không có | `btree_gist` |

**Không có gì bị xóa.** Bản diff chỉ có dòng thêm, trừ hai chỗ được *thay*:

- `bookings.total_amount`: `NUMERIC(12,2)` → `NUMERIC(22,2)`.
- `ck_bookings_status`: `CONFIRMED`, `CANCELLED` → thêm `HELD`, `EXPIRED`, `REFUND_PENDING`, `REFUNDED`.

Vì vậy mọi truy vấn và dữ liệu hợp lệ ở upstream vẫn hợp lệ trên schema hiện tại. Riêng V20 có đổi **giá trị** dữ liệu cũ: cộng 7 giờ cho các cột `TIMESTAMP` (mục 1.3).

## 1.2. Tài liệu upstream có đúng với V1–V16 không

`docs-upstream/02-database-design.md` khớp catalog `up16` ở: 9 bảng, ERD, kiểu cột, cascade, unique partial index `uk_users_single_super_admin`, các unique chuẩn hóa của V12–V15, và việc V16 bỏ bốn index FK. Hai điểm lệch (tài liệu lưu trữ nên không sửa, chỉ ghi nhận ở đây):

| Vị trí | Tài liệu ghi | Thực tế (V7, catalog) |
|---|---|---|
| Bảng `trips`, cột `status` | `VARCHAR(20)` | `VARCHAR(30)` |
| Mục 2.4, danh sách CHECK | Thiếu `estimated_duration_minutes > 0`, `arrival_time > departure_time`, các CHECK giá trị `status`, các CHECK chuỗi không rỗng và CHECK của `email_verifications` | Có đủ trong V1–V16 |

## 1.3. Thay đổi và mục đích

### Đặt vé (V17 `booking_integrity_and_lifecycle`)

| Thay đổi | Mục đích | Yêu cầu |
|---|---|---|
| Bảng `booking_idempotency`, PK `(user_id, request_key)`, `request_hash`, `booking_id`, `expires_at` | Client gửi lại `POST /api/bookings` với cùng `Idempotency-Key` thì nhận lại booking cũ thay vì trừ ghế lần nữa. Cùng key nhưng nội dung khác bị từ chối (so `request_hash`). Key hết hạn sau 24 giờ. | FR-14, BR-16 |
| `EXCLUDE USING gist (vehicle_id WITH =, tsrange(departure_time, arrival_time) WITH &&) WHERE status <> 'CANCELLED'`, extension `btree_gist` | Database tự chặn một xe chạy hai chuyến trùng giờ, kể cả khi hai admin lưu cùng lúc. | FR-23, BR-17 |
| `bookings.total_amount` thành `NUMERIC(22,2)` | Giá tối đa `NUMERIC(12,2)` nhân số ghế không còn tràn. | BR-11 |
| Trạng thái `HELD`, `EXPIRED`; cột `hold_expires_at`; CHECK `ck_bookings_hold_expiry` (`status <> 'HELD' OR hold_expires_at IS NOT NULL`) | Giữ ghế 10 phút trước khi khách xác nhận. Hold quá hạn chuyển `EXPIRED` và trả ghế. | FR-14, FR-16, BR-18 |
| Trạng thái `REFUND_PENDING`, `REFUNDED`; cột `refunded_at`, `notice_due_at`, `notice_attempts` | Upstream cấm hủy chuyến đã có vé. Nay admin hủy được: vé chuyển sang chờ hoàn tiền, email báo khách được gửi theo lịch `notice_due_at` (vừa là cờ "còn phải gửi", vừa là lịch thử lại), admin ghi nhận đã hoàn tiền. | FR-23, FR-24, BR-13 |

### Tài khoản (V18 `account_security`)

| Thay đổi | Mục đích | Yêu cầu |
|---|---|---|
| Bảng `verification_outbox` | Đăng ký ghi OTP (đã mã hóa AES-256-GCM) trong cùng transaction với user. SMTP lỗi thì đăng ký vẫn thành công; worker gửi lại sau. | FR-02, FR-03, BR-03 |
| `users.token_version` (`DEFAULT 0`, `>= 0`) | JWT mang claim `ver`. Đăng xuất, đổi hoặc đặt lại mật khẩu thì tăng số này, nên mọi token cũ mất hiệu lực. | FR-05, FR-08, FR-09, BR-19 |
| Bảng `password_resets` | Quên mật khẩu bằng mã 6 số gửi qua email; mỗi tài khoản chỉ một yêu cầu đang chờ. | FR-06, BR-03 |
| Bảng `refresh_tokens` | Lưu SHA-256 của refresh token 7 ngày, gắn `token_version` lúc cấp, để xoay vòng và thu hồi. | FR-04, BR-19 |
| `users.totp_secret_encrypted`, `totp_enabled`, `totp_last_step` | TOTP 2FA cho `ADMIN`/`SUPER_ADMIN`. `totp_last_step` chặn dùng lại một mã. | FR-04, FR-09 |

### Index (V19 `query_indexes`)

13 index, mỗi index gắn với một truy vấn cụ thể của ứng dụng. Upstream chỉ có index của PK/UNIQUE (18 index ở bảng trên); V14/V15 từng thêm bốn index FK nhưng V16 bỏ cả bốn. Danh sách, truy vấn dùng từng index và số đo ở [05 — Index và hiệu năng](05-index-performance.md).

### Giờ Việt Nam (V20 `store_times_in_vietnam_time`)

Cộng 7 giờ cho dữ liệu cũ ở các cột `TIMESTAMP` (`trips.departure_time/arrival_time`, `bookings.booked_at/hold_expires_at`, `bus_operators.created_at`, `vehicles.created_at`), rồi đặt múi giờ mặc định của database thành `Asia/Ho_Chi_Minh`. Ở upstream, Hibernate ghi giờ UTC trong khi SQL so sánh theo giờ Việt Nam, nên chuyến khởi hành trong 7 giờ tới không đặt được. Phục vụ BR-20.

## 1.4. Bản diff đầy đủ

Các dòng `+` có ở hiện tại mà upstream không có; dòng `-` là định nghĩa upstream đã được thay.

```text
+ booking_idempotency   (user_id, request_key) PK; request_hash varchar(64); booking_id FK → bookings ON DELETE CASCADE; expires_at timestamptz
+ verification_outbox   id PK; user_id FK CASCADE; code_hash varchar(64); expires_at, created_at, next_attempt_at timestamptz;
                        ciphertext bytea; attempts int DEFAULT 0; lease_until, finished_at timestamptz
+ password_resets       user_id PK/FK CASCADE; code_hash varchar(64); sent_at, expires_at timestamptz; failed_attempts int DEFAULT 0;
                        CHECK code_hash không rỗng, failed_attempts >= 0, expires_at > sent_at
+ refresh_tokens        token_hash varchar(64) PK; user_id FK CASCADE; token_version int; created_at, expires_at, revoked_at timestamptz;
                        CHECK token_hash không rỗng, token_version >= 0, expires_at > created_at
+ users                 token_version int NOT NULL DEFAULT 0 (CHECK >= 0); totp_secret_encrypted bytea;
                        totp_enabled boolean NOT NULL DEFAULT false; totp_last_step bigint
+ bookings              hold_expires_at timestamp; refunded_at timestamptz; notice_due_at timestamptz;
                        notice_attempts int NOT NULL DEFAULT 0; CHECK ck_bookings_hold_expiry
- bookings.total_amount numeric(12,2)                 + bookings.total_amount numeric(22,2)
- ck_bookings_status    CONFIRMED, CANCELLED          + ck_bookings_status HELD, CONFIRMED, EXPIRED, CANCELLED, REFUND_PENDING, REFUNDED
+ trips                 EXCLUDE trips_vehicle_schedule_no_overlap (GiST) WHERE status <> 'CANCELLED'
+ extension             btree_gist
+ index                 13 index của V19 (xem 05)
```

Lệnh dựng lại hai DB và chạy diff ở [README](README.md#chạy-lại).
