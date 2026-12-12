-- Grows a scratch database that already holds the demo catalogue and dev seed to roughly the size of
-- the Phase 2 benchmark (about 50,000 trips) plus 200,000 bookings, so EXPLAIN shows the plans a busy
-- database would get. Scratch databases only: never run it against a shared or deployed database.
--
--   psql -1 -v ON_ERROR_STOP=1 -d <scratch-db> -f load-tests/sql/scale-explain-data.sql

SELECT setseed(0.42);

-- Each vehicle keeps its own route and runs one trip every second day after the seeded window,
-- so no two trips of a vehicle overlap (routes last at most 18 hours).
INSERT INTO trips (route_id, vehicle_id, departure_time, arrival_time, price, available_seats, status)
SELECT v.route_id, v.vehicle_id, d.departure, d.departure + make_interval(mins => r.estimated_duration_minutes),
       v.price,
       CASE WHEN random() < 0.15 THEN 0 ELSE (random() * vh.seat_capacity)::int END,
       CASE WHEN random() < 0.03 THEN 'CANCELLED' ELSE 'SCHEDULED' END
  FROM (SELECT DISTINCT ON (vehicle_id) vehicle_id, route_id, price FROM trips ORDER BY vehicle_id, id) v
  JOIN routes r ON r.id = v.route_id
  JOIN vehicles vh ON vh.id = v.vehicle_id
 CROSS JOIN LATERAL (
       SELECT (SELECT max(arrival_time) FROM trips)::date + 1 + (2 * n) * interval '1 day'
              + make_interval(hours => (5 + v.vehicle_id % 15)::int) AS departure
         FROM generate_series(0, 74) n) d;

-- 200,000 bookings by the seeded accounts over all trips, in every status the app uses.
WITH t AS (SELECT array_agg(id) AS ids, array_agg(price) AS prices FROM trips),
     u AS (SELECT array_agg(id) AS ids FROM users),
     rows AS (
       SELECT g, 1 + floor(random() * array_length(t.ids, 1))::int AS ti,
              1 + floor(random() * array_length(u.ids, 1))::int AS ui,
              1 + floor(random() * 3)::int AS qty, random() AS s,
              now() AT TIME ZONE 'Asia/Ho_Chi_Minh' - random() * interval '90 days' AS booked
         FROM generate_series(1, 200000) g, t, u)
INSERT INTO bookings (booking_code, user_id, trip_id, passenger_name, passenger_phone, quantity, unit_price,
                      total_amount, status, booked_at, hold_expires_at, notice_due_at)
SELECT 'BK-SCALE-' || g, u.ids[ui], t.ids[ti], 'Khách tải ' || g, '0912345678', qty, t.prices[ti],
       t.prices[ti] * qty,
       CASE WHEN s < 0.70 THEN 'CONFIRMED' WHEN s < 0.85 THEN 'CANCELLED' WHEN s < 0.92 THEN 'EXPIRED'
            WHEN s < 0.95 THEN 'REFUNDED' WHEN s < 0.98 THEN 'REFUND_PENDING' ELSE 'HELD' END,
       booked,
       -- Live holds lapse within the next 10 minutes or lapsed in the last 10 (before the job ran).
       CASE WHEN s >= 0.98 THEN now() AT TIME ZONE 'Asia/Ho_Chi_Minh' + (random() * 20 - 10) * interval '1 minute' END,
       CASE WHEN s >= 0.95 AND s < 0.98 AND random() < 0.1 THEN now() END
  FROM rows, t, u;

ANALYZE;
