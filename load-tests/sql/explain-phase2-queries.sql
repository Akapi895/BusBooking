-- Included twice by explain-phase2-indexes.sql. The SQL mirrors what the app runs; the JPQL queries
-- are written out as the SQL Hibernate generates for them. Statements that write run inside a
-- savepoint that is rolled back, so both passes see the same data.

\echo '--- Q1 public trip search: origin + destination + date, first page (searchFiltered)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT t.*, r.*, o.*, d.*, v.*, op.*
  FROM trips t
  JOIN routes r ON r.id = t.route_id
  JOIN locations o ON o.id = r.origin_id
  JOIN locations d ON d.id = r.destination_id
  JOIN vehicles v ON v.id = t.vehicle_id
  JOIN bus_operators op ON op.id = v.operator_id
 WHERE r.origin_id = :origin_id AND r.destination_id = :destination_id
   AND t.departure_time >= :'search_day'::timestamp AND t.departure_time < :'search_day'::timestamp + interval '1 day'
   AND t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 ORDER BY t.departure_time, t.id
 LIMIT 20;

\echo '--- Q2 public trip list without filters, first page (searchFiltered)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT t.*, r.*, o.*, d.*, v.*, op.*
  FROM trips t
  JOIN routes r ON r.id = t.route_id
  JOIN locations o ON o.id = r.origin_id
  JOIN locations d ON d.id = r.destination_id
  JOIN vehicles v ON v.id = t.vehicle_id
  JOIN bus_operators op ON op.id = v.operator_id
 WHERE t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 ORDER BY t.departure_time, t.id
 LIMIT 20;

\echo '--- Q3 my bookings, first page (findAllByUserIdOrderByBookedAtDescIdDesc)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT * FROM bookings WHERE user_id = :history_user
 ORDER BY booked_at DESC, id DESC LIMIT 20;

\echo '--- Q4 seats taken on a trip (countSeats)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT coalesce(sum(quantity), 0) FROM bookings
 WHERE trip_id = :busy_trip AND status IN ('CONFIRMED', 'HELD');

\echo '--- Q5 trip lifecycle job, every 30 s (advanceLifecycle)'
SAVEPOINT q;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
UPDATE trips
   SET status = CASE WHEN arrival_time <= :'now_vn'::timestamp THEN 'COMPLETED' ELSE 'IN_PROGRESS' END
 WHERE (status = 'SCHEDULED' AND departure_time <= :'now_vn'::timestamp)
    OR (status = 'IN_PROGRESS' AND arrival_time <= :'now_vn'::timestamp);
ROLLBACK TO SAVEPOINT q;

\echo '--- Q6 hold expiry job, every 15 s (expireHolds)'
SAVEPOINT q;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
WITH lapsed AS (
    UPDATE bookings SET status = 'EXPIRED', hold_expires_at = NULL
     WHERE status = 'HELD' AND hold_expires_at <= :'now_vn'::timestamp
    RETURNING trip_id, quantity
), seats AS (
    SELECT trip_id, sum(quantity) AS quantity FROM lapsed GROUP BY trip_id
), restored AS (
    UPDATE trips t SET available_seats = t.available_seats + s.quantity
      FROM seats s WHERE t.id = s.trip_id
    RETURNING t.id
)
SELECT count(*) FROM lapsed;
ROLLBACK TO SAVEPOINT q;

\echo '--- Q7 trip cancellation email worker (TripCancellationNotices)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id FROM bookings
 WHERE notice_due_at <= now() AND notice_attempts < 5
 ORDER BY notice_due_at, id LIMIT 1 FOR UPDATE SKIP LOCKED;
