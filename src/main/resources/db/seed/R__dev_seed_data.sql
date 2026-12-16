-- Demo accounts and their bookings, for local development only.
-- Loaded only by the dev profile (spring.flyway.locations in application-dev.properties);
-- the test profile and production never run it. Needs the demo catalogue (db/catalogue), which
-- Flyway runs first ("demo catalogue" sorts before "dev seed data").
-- Repeatable: Flyway re-runs it whenever this file changes, and every insert skips rows that exist.
--
-- Accounts, all with password matkhau123 and a verified email:
--   demo@busbooking.local   USER, about 70 bookings in every status
--   admin@busbooking.local  ADMIN, 2FA setup code DE0000000000000000000001
--   khach001..khach150@busbooking.local  USER, booking history spread over the catalogue

-- Stable pseudo-random number in [0, n) for a key, so reruns pick the same values.
CREATE OR REPLACE FUNCTION pg_temp.h(key text, n integer) RETURNS integer
    LANGUAGE sql IMMUTABLE AS $$ SELECT (abs(hashtext(key)::bigint) % n)::integer $$;

-- Tests pin the local date so that different seed windows can be reproduced.
CREATE OR REPLACE FUNCTION pg_temp.vn_now() RETURNS timestamp
    LANGUAGE sql STABLE AS $$
    SELECT coalesce(nullif(current_setting('busbooking.demo_time', true), '')::timestamp,
                    now() AT TIME ZONE 'Asia/Ho_Chi_Minh')
$$;
CREATE OR REPLACE FUNCTION pg_temp.vn_today() RETURNS date
    LANGUAGE sql STABLE AS $$ SELECT pg_temp.vn_now()::date $$;

-- Allow for 14 days of trip history and bookings up to ten days before departure.
CREATE OR REPLACE FUNCTION pg_temp.demo_signup() RETURNS timestamptz
    LANGUAGE sql STABLE AS $$
    SELECT (pg_temp.vn_now() - interval '30 days') AT TIME ZONE 'Asia/Ho_Chi_Minh'
$$;
-- ---------- Users (password: matkhau123) ----------
INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified, created_at, updated_at)
VALUES
    ('Nguyễn Minh Anh', 'demo@busbooking.local', '$sha256-bcrypt$$2a$10$JvED9f8GFh4RwcZ/j/wvTOQeCp0Ss9/D4MvHo.z1wqrd9znjgWLJa',
     '0912345678', (SELECT id FROM roles WHERE name = 'USER'), 'ACTIVE', TRUE, pg_temp.demo_signup(), pg_temp.demo_signup()),
    ('Quản trị viên', 'admin@busbooking.local', '$sha256-bcrypt$$2a$10$uujDfav0ettNH2rjrHsP6eXvXjqQCyh3kC.R6uGwB5WSsLDUdydYm',
     '0987000111', (SELECT id FROM roles WHERE name = 'ADMIN'), 'ACTIVE', TRUE, pg_temp.demo_signup(), pg_temp.demo_signup())
ON CONFLICT (email) DO NOTHING;

INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified, created_at, updated_at)
SELECT (ARRAY['Nguyễn', 'Trần', 'Lê', 'Phạm', 'Hoàng', 'Huỳnh', 'Phan', 'Vũ', 'Võ', 'Đặng', 'Bùi', 'Đỗ', 'Hồ', 'Ngô', 'Dương', 'Lý'])[1 + pg_temp.h('ho:' || n, 16)]
           || ' ' || (ARRAY['Văn', 'Thị', 'Minh', 'Ngọc', 'Thanh', 'Quốc', 'Gia', 'Thu', 'Hoài', 'Đức', 'Bảo', 'Anh'])[1 + pg_temp.h('dem:' || n, 12)]
           || ' ' || (ARRAY['An', 'Bình', 'Châu', 'Dũng', 'Giang', 'Hà', 'Hải', 'Hùng', 'Khánh', 'Lan', 'Linh', 'Long', 'Mai', 'Nam',
                            'Nhung', 'Phong', 'Phúc', 'Quân', 'Quỳnh', 'Sơn', 'Tâm', 'Thảo', 'Trang', 'Trung', 'Tuấn', 'Vy', 'Yến'])[1 + pg_temp.h('ten:' || n, 27)],
       'khach' || lpad(n::text, 3, '0') || '@busbooking.local',
       '$sha256-bcrypt$$2a$10$QInwBXIQ0RK81x62Fj6tcuxwvGI8Lj2dsKoHrcJFJLMNB5h/68Re2',
       '09' || lpad((10000000 + n * 379721 % 89999999)::text, 8, '0'),
       (SELECT id FROM roles WHERE name = 'USER'), 'ACTIVE', TRUE, pg_temp.demo_signup(), pg_temp.demo_signup()
FROM generate_series(1, 150) AS n
ON CONFLICT (email) DO NOTHING;

-- The demo admin enrols with the fixed setup code DE0000000000000000000001 (public, like the demo password).
-- Guarded: upgrade tests run this seed on schema versions that predate the column (V14).
DO $demo_setup_code$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
                  AND table_name = 'users' AND column_name = 'totp_setup_code_hash') THEN
        UPDATE users SET totp_setup_code_hash = encode(sha256(convert_to('DE0000000000000000000001', 'UTF8')), 'hex'),
                         totp_setup_code_expires_at = now() + interval '10 years'
         WHERE email = 'admin@busbooking.local' AND NOT totp_enabled;
    END IF;
END
$demo_setup_code$;

-- ---------- Bookings ----------
-- The demo account books ~1 in 140 seeded trips from two weeks ago to a month ahead (~70);
-- each other customer books ~1 in 900 across the whole window (~15 each).
CREATE TEMP TABLE seed_bookings ON COMMIT DROP AS
SELECT u.id AS user_id, u.email, u.full_name, u.phone, t.id AS trip_id, t.status AS trip_status,
       t.price, t.departure_time, t.seat_capacity, t.available_seats,
       u.email || ':' || t.id AS k
FROM users u
JOIN trips t ON t.status <> 'IN_PROGRESS'
-- Never add demo bookings to trips created by an administrator.
WHERE t.id BETWEEN 100000000000 AND 999999999999
  AND ((u.email = 'demo@busbooking.local'
        AND t.departure_time < (pg_temp.vn_today() + 30)
        AND pg_temp.h('pick:' || u.email || ':' || t.id, 140) = 0)
   OR (u.email LIKE 'khach___@busbooking.local'
        AND pg_temp.h('pick:' || u.email || ':' || t.id, 900) = 0));

-- Only newly inserted confirmed bookings consume seats, even when Flyway reruns this seed.
WITH candidates AS (
    SELECT b.*,
           least(pg_temp.vn_now() - make_interval(mins => 5 + pg_temp.h('bt:' || b.k, 600)),
                 b.departure_time - make_interval(days => 1 + pg_temp.h('bd:' || b.k, 10))) AS booked_at,
           'BK' || upper(substr(md5(b.k), 1, 16)) AS code,
           least(b.seat_capacity, 1 + pg_temp.h('qty:' || b.k, 3)) AS quantity,
           CASE WHEN b.trip_status = 'CANCELLED'
                    THEN (ARRAY['REFUND_PENDING', 'REFUNDED'])[1 + pg_temp.h('rf:' || b.k, 2)]
                WHEN pg_temp.h('cx:' || b.k, 100) < 12 THEN 'CANCELLED'
                ELSE 'CONFIRMED'
           END AS status
    FROM seed_bookings b
), pending AS (
    SELECT c.*, sum(c.quantity) FILTER (WHERE c.status = 'CONFIRMED')
        OVER (PARTITION BY c.trip_id ORDER BY c.user_id) AS seats_needed
    FROM candidates c
    WHERE NOT EXISTS (SELECT 1 FROM bookings WHERE booking_code = c.code)
), inserted AS (
    INSERT INTO bookings (booking_code, user_id, trip_id, passenger_name, passenger_phone, quantity,
                          unit_price, total_amount, status, booked_at, refunded_at)
    SELECT b.code, b.user_id, b.trip_id,
           CASE WHEN pg_temp.h('pn:' || b.k, 4) = 0 THEN 'Trần Thu Hà' ELSE b.full_name END,
           b.phone, b.quantity, b.price, b.price * b.quantity, b.status,
           b.booked_at,
           CASE WHEN b.status = 'REFUNDED' THEN
               (b.booked_at + (least(pg_temp.vn_now(), b.departure_time) - b.booked_at) / 2)
                   AT TIME ZONE 'Asia/Ho_Chi_Minh'
           END
    FROM pending b
    WHERE b.status <> 'CONFIRMED' OR b.seats_needed <= b.available_seats
    ON CONFLICT (booking_code) DO NOTHING
    RETURNING trip_id, quantity, status
)
UPDATE trips t SET available_seats = t.available_seats - reserved.quantity
FROM (
    SELECT trip_id, sum(quantity) AS quantity
    FROM inserted WHERE status = 'CONFIRMED'
    GROUP BY trip_id
) reserved
WHERE t.id = reserved.trip_id;
