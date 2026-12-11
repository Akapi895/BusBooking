# 2. Database Design — current V30

PostgreSQL 16, Flyway và JPA `ddl-auto=validate`. Có **30 versioned migrations V1–V30**, **13 application tables**, hai optional repeatable seed migrations. Không tính `flyway_schema_history` vào application tables.

## Tables và quan hệ

| Table | Trách nhiệm / quan hệ |
|---|---|
| roles | Chỉ ADMIN/USER, unique name, CHECK constraint |
| users | FK role_id; unique normalized email; password hash, verified/status, token_version, encrypted TOTP |
| email_verifications | Verification challenge theo user; digest, expiry, cooldown/attempt state |
| password_resets | Reset challenge theo user; digest/expiry/attempt state |
| refresh_tokens | Hashed opaque token, user/version, expiry/revocation |
| bus_operators | Normalized operator identity, email uniqueness, ACTIVE/INACTIVE |
| locations | Unique normalized name/province/address |
| vehicles | FK operator; unique normalized plate; positive capacity; ACTIVE/INACTIVE/MAINTENANCE |
| routes | FK origin/destination; distinct endpoints, unique pair, positive duration |
| trips | FK route/vehicle; price/seats/time/status checks; vehicle interval exclusion |
| bookings | FK user/trip; unique booking code; quantity, price snapshot, status/hold/refund/notice state |
| booking_idempotency | PK user/request key; payload hash, booking ID, expiry |
| verification_outbox | Encrypted verification payload, due time, attempts, lease/delivery state |

ERD đầy đủ: [Mermaid/PlantUML/DBML](phase-2/diagrams/erd/README.md).

## Migration inventory

V1 roles; V2 users/timestamps; V3 operators; V4 locations; V5 vehicles; V6 routes; V7 trips; V8 bookings; V9 email verification; V10 verified flag; V11 legacy privileged-role constraint; V12 normalized locations; V13 normalized operators; V14 route identity; V15 normalized vehicles; V16 removes four optional indexes.

| Migration | Thay đổi |
|---|---|
| V17 | Booking idempotency |
| V18 | `btree_gist`, schedule overlap exclusion; preflight rejects existing overlaps |
| V19 | Encrypted email verification outbox |
| V20 | Public search/history indexes |
| V21 | Booking amount precision |
| V22 | Booking-status/trip-lifecycle indexes |
| V23 | User token version |
| V24 | Password reset challenges |
| V25 | REFUND_PENDING/REFUNDED and cancellation notices |
| V26 | HELD/EXPIRED, expiry constraint/index |
| V27 | Legacy wall-clock timestamps shifted +7 hours; Vietnam DB timezone when permitted |
| V28 | Hashed refresh tokens |
| V29 | Encrypted ADMIN TOTP and replay step |
| V30 | Convert legacy SUPER_ADMIN accounts to ADMIN; invalidate their access/refresh sessions; remove legacy role/index; constrain roles to ADMIN/USER |

V1–V29 được giữ nguyên. V30 giữ account IDs, passwords, status, verified flag, TOTP state và FK relationships; role/token version và refresh revocation thay đổi đối với accounts được chuyển đổi; updated_at được cập nhật theo trigger hiện có. Không còn single-admin uniqueness restriction; nhiều ADMIN được phép tồn tại. API không có chức năng cấp quyền ADMIN.

## Transactions và concurrency

Booking create/confirm/cancel và trip mutations có transaction boundaries. Inventory allocation dùng conditional atomic SQL. Idempotency có user-scoped unique key. Booking expiry cập nhật status/seat credit trong một SQL statement; verification outbox dùng lease và `SKIP LOCKED`. Query list/count của paginated booking APIs dùng REPEATABLE_READ.

Application kiểm tra các invariants xuyên bảng; database không có constraint tự đối soát toàn bộ available seats với tổng booking. Booking-cancel/trip-cancel lock ordering vẫn có thể tạo retryable deadlock; không coi read-only review hoặc một test run là bằng chứng loại bỏ mọi interleaving.

## Timezone và seed

TIMESTAMP lịch trình lưu giờ Việt Nam (`Asia/Ho_Chi_Minh`); TIMESTAMPTZ lưu absolute instants. V27 có giả định dữ liệu cũ được lưu UTC: trước upgrade database chưa từng quản lý cần xác minh giả định và backup.

- `db/catalogue/R__demo_catalogue.sql`: optional demo catalogue/trips.
- `db/seed/R__dev_seed_data.sql`: dev USER accounts/bookings; không tạo ADMIN password cố định. Rerun không xóa/reset accounts tồn tại.
- Repeatables chạy theo checksum, không tự refresh khi ngày hiện tại thay đổi.
- Demo dataset không thay fixture inventory chuẩn của concurrency tests.

Migration tests dùng disposable databases: fresh, V16 upgrade và V29→V30 với legacy account/refresh/TOTP/booking relationships. Không chạy tests vào database development chứa dữ liệu cần giữ. Version đã apply phải đọc từ `flyway_schema_history`; không suy ra chỉ từ tên file trong source.
