-- Grows a scratch database that already holds the demo catalogue and dev seed to roughly the size of
-- the Phase 2 benchmark (about 50,000 trips) plus 200,000 bookings, so EXPLAIN shows the plans a busy
-- database would get. Scratch databases only: never run it against a shared or deployed database.
--
--   psql -1 -v ON_ERROR_STOP=1 -d <scratch-db> -f load-tests/sql/scale-explain-data.sql

\set ON_ERROR_STOP on
SELECT setseed(0.42);
CREATE TEMP TABLE scale_trips ON COMMIT DROP AS
WITH added AS (

-- Each vehicle keeps its own route and runs one trip every second day after the seeded window,
-- so no two trips of a vehicle overlap (routes last at most 18 hours).
INSERT INTO trips (route_id, vehicle_id, departure_time, arrival_time, price, seat_capacity, available_seats, status)
SELECT v.route_id, v.vehicle_id, d.departure, d.departure + make_interval(mins => r.estimated_duration_minutes),
       v.price, vh.seat_capacity, vh.seat_capacity,
       CASE WHEN random() < 0.03 THEN 'CANCELLED' ELSE 'SCHEDULED' END
  FROM (SELECT DISTINCT ON (vehicle_id) vehicle_id, route_id, price FROM trips ORDER BY vehicle_id, id) v
  JOIN routes r ON r.id = v.route_id
  JOIN vehicles vh ON vh.id = v.vehicle_id
 CROSS JOIN LATERAL (
       SELECT (SELECT max(arrival_time) FROM trips)::date + 1 + (2 * n) * interval '1 day'
              + make_interval(hours => (5 + v.vehicle_id % 15)::int) AS departure
         FROM generate_series(0, 74) n) d
RETURNING id, price, status
)
SELECT row_number() OVER (ORDER BY id) AS n, * FROM added;

-- Distribute at most six single-seat bookings per new trip on the demo catalogue.
-- Use USER accounts only. A cancelled trip has no active booking.
WITH accounts AS (
    SELECT array_agg(u.id ORDER BY u.id) AS ids
      FROM users u JOIN roles r ON r.id = u.role_id WHERE r.name = 'USER'
), sample AS (
    SELECT g, t.id, t.price, a.ids[1 + floor(random() * cardinality(a.ids))::int] AS user_id,
           t.status = 'CANCELLED' AS cancelled, random() AS s,
           now() AT TIME ZONE 'Asia/Ho_Chi_Minh' - interval '1 minute' - random() * interval '90 days' AS booked
      FROM generate_series(1, 200000) g
      JOIN scale_trips t ON t.n = 1 + (g - 1) % (SELECT count(*) FROM scale_trips)
     CROSS JOIN accounts a
), inserted AS (
    INSERT INTO bookings (booking_code, user_id, trip_id, passenger_name, passenger_phone, quantity,
                          unit_price, total_amount, status, booked_at, hold_expires_at, refunded_at)
    SELECT 'BK-SCALE-' || g, user_id, id, 'Passenger ' || g, '0912345678', 1, price, price,
           CASE WHEN cancelled THEN CASE WHEN s < 0.5 THEN 'REFUNDED' ELSE 'REFUND_PENDING' END
                WHEN s < 0.73 THEN 'CONFIRMED' WHEN s < 0.89 THEN 'CANCELLED'
                WHEN s < 0.98 THEN 'EXPIRED' ELSE 'HELD' END,
           booked,
           CASE WHEN NOT cancelled AND s >= 0.98
                THEN now() AT TIME ZONE 'Asia/Ho_Chi_Minh' + (random() * 20 - 10) * interval '1 minute' END,
           CASE WHEN cancelled AND s < 0.5 THEN now() END
      FROM sample
    RETURNING trip_id, quantity, status
), reserved AS (
    SELECT trip_id, sum(quantity) AS seats FROM inserted
     WHERE status IN ('HELD', 'CONFIRMED') GROUP BY trip_id
)
UPDATE trips SET available_seats = seat_capacity - reserved.seats
  FROM reserved WHERE trips.id = reserved.trip_id;

ANALYZE trips;
ANALYZE bookings;
