-- Reservation consumes route IDs supplied by Discovery. Each write is reverted to its savepoint.
\echo '--- Q1 public trip search: origin + destination + date, first page (searchBookable)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status FROM trips t
 WHERE t.route_id = ANY (:'route_ids'::bigint[])
   AND t.departure_time >= :'search_day'::timestamp AND t.departure_time < :'search_day'::timestamp + interval '1 day'
   AND t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 ORDER BY t.departure_time, t.id
 LIMIT 20;
\echo '--- Q1c exact count'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM trips t
 WHERE t.route_id = ANY (:'route_ids'::bigint[])
   AND t.departure_time >= :'search_day'::timestamp AND t.departure_time < :'search_day'::timestamp + interval '1 day'
   AND t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
;

\echo '--- Q2 public trip list without filters, first page (searchBookable)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status FROM trips t
 WHERE t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 ORDER BY t.departure_time, t.id
 LIMIT 20;
\echo '--- Q2c exact count'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT count(*) FROM trips t
 WHERE t.departure_time > :'now_vn'::timestamp
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
;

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
WITH locked_trips AS MATERIALIZED (
    SELECT t.id FROM trips t
     WHERE t.id IN (
         SELECT trip_id FROM bookings WHERE status = 'HELD' AND hold_expires_at <= :'now_vn'::timestamp
     )
     ORDER BY t.id FOR NO KEY UPDATE SKIP LOCKED
), lapsed AS (
    UPDATE bookings SET status = 'EXPIRED', hold_expires_at = NULL
     WHERE status = 'HELD' AND hold_expires_at <= :'now_vn'::timestamp
       AND trip_id IN (SELECT id FROM locked_trips)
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

\echo '--- Q7 notification worker: code jobs'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id FROM notification_jobs
 WHERE finished_at IS NULL AND failed_at IS NULL AND next_attempt_at <= now()
   AND (expires_at IS NULL OR expires_at > now())
   AND (lease_until IS NULL OR lease_until <= now())
   AND (kind = 'TRIP_CANCELLED' OR attempts < 8)
   AND kind IN ('VERIFY_EMAIL', 'PASSWORD_RESET')
 ORDER BY next_attempt_at, id LIMIT 1 FOR UPDATE SKIP LOCKED;

\echo '--- Q7 notification worker: other jobs'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT id FROM notification_jobs
 WHERE finished_at IS NULL AND failed_at IS NULL AND next_attempt_at <= now()
   AND (expires_at IS NULL OR expires_at > now())
   AND (lease_until IS NULL OR lease_until <= now())
   AND (kind = 'TRIP_CANCELLED' OR attempts < 8)
   AND kind NOT IN ('VERIFY_EMAIL', 'PASSWORD_RESET')
 ORDER BY next_attempt_at, id LIMIT 1 FOR UPDATE SKIP LOCKED;

\echo '--- Q8 audit history by subject'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT event_id, action, outcome, occurred_at FROM audit.audit_log
 WHERE subject_type = 'trip' AND subject_id = '1'
 ORDER BY occurred_at DESC LIMIT 100;
