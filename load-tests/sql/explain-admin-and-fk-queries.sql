-- Use -v legacy=1 for optional OR predicates on the V8 reference database.
-- Compare identical projections, filters and page sizes under both plan modes.
\if :{?legacy}
\else
\set legacy 0
\endif
\set ON_ERROR_STOP on
\set QUIET on
SET TIME ZONE 'Asia/Ho_Chi_Minh';

SELECT trip_id AS busy_trip FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
SELECT user_id AS history_user FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
SELECT route_id AS busy_route, vehicle_id AS busy_vehicle FROM trips WHERE id = :busy_trip \gset
SELECT operator_id AS busy_operator FROM vehicles WHERE id = :busy_vehicle \gset
SELECT departure_time::date AS busy_day, departure_time AS busy_departure, arrival_time AS busy_arrival
  FROM trips WHERE id = :busy_trip \gset
-- Worst case of an EXISTS check is "no row": the whole candidate set is read before answering.
SELECT coalesce(max(id), 0) + 1000000 AS missing_id FROM trips \gset
\echo 'trip=' :busy_trip ' route=' :busy_route ' vehicle=' :busy_vehicle ' operator=' :busy_operator ' day=' :busy_day

-- Hibernate binds booleans and enums as parameters; mirror that with PREPARE.
\if :legacy
PREPARE a1(boolean, bigint, boolean, bigint, boolean, varchar) AS
SELECT b.* FROM bookings b
 WHERE ($1 = true OR b.user_id = $2) AND ($3 = true OR b.trip_id = $4) AND ($5 = true OR b.status = $6)
 ORDER BY b.booked_at DESC, b.id DESC LIMIT 20;

PREPARE a2(boolean, bigint, boolean, varchar, boolean, timestamp, timestamp) AS
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status FROM trips t
 WHERE ($1 = true OR t.route_id = $2) AND ($3 = true OR t.status = $4)
   AND ($5 = true OR (t.departure_time >= $6 AND t.departure_time < $7))
 ORDER BY t.departure_time, t.id LIMIT 20;

PREPARE count_booking(boolean, bigint, boolean, bigint, boolean, varchar) AS
SELECT count(*) FROM bookings b
 WHERE ($1 = true OR b.user_id = $2) AND ($3 = true OR b.trip_id = $4) AND ($5 = true OR b.status = $6);
PREPARE count_trip(boolean, bigint, boolean, varchar, boolean, timestamp, timestamp) AS
SELECT count(*) FROM trips t
 WHERE ($1 = true OR t.route_id = $2) AND ($3 = true OR t.status = $4)
   AND ($5 = true OR (t.departure_time >= $6 AND t.departure_time < $7));
\else
PREPARE page_all AS SELECT * FROM bookings ORDER BY booked_at DESC, id DESC LIMIT 20;
PREPARE page_status(varchar) AS SELECT * FROM bookings WHERE status = $1 ORDER BY booked_at DESC, id DESC LIMIT 20;
PREPARE page_trip(bigint) AS SELECT * FROM bookings WHERE trip_id = $1 ORDER BY booked_at DESC, id DESC LIMIT 20;
PREPARE page_user(bigint) AS SELECT * FROM bookings WHERE user_id = $1 ORDER BY booked_at DESC, id DESC LIMIT 20;
PREPARE route_trips(bigint) AS
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status
  FROM trips t WHERE route_id = $1 ORDER BY departure_time, id LIMIT 20;
PREPARE day_trips(timestamp,timestamp) AS
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status
  FROM trips t WHERE departure_time >= $1 AND departure_time < $2 ORDER BY departure_time, id LIMIT 20;
PREPARE status_trips(varchar) AS
SELECT t.id, t.route_id, t.vehicle_id, t.departure_time, t.arrival_time, t.price, t.available_seats, t.status
  FROM trips t WHERE status = $1 ORDER BY departure_time, id LIMIT 20;
PREPARE count_all AS SELECT count(*) FROM bookings;
PREPARE count_status(varchar) AS SELECT count(*) FROM bookings WHERE status = $1;
PREPARE count_by_trip(bigint) AS SELECT count(*) FROM bookings WHERE trip_id = $1;
PREPARE count_user(bigint) AS SELECT count(*) FROM bookings WHERE user_id = $1;
PREPARE count_by_route(bigint) AS SELECT count(*) FROM trips WHERE route_id = $1;
PREPARE count_by_day(timestamp,timestamp) AS SELECT count(*) FROM trips WHERE departure_time >= $1 AND departure_time < $2;
PREPARE count_trip_status(varchar) AS SELECT count(*) FROM trips WHERE status = $1;
\endif

PREPARE f1(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE route_id = $1);
PREPARE f2(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE route_id = $1 AND status IN ('SCHEDULED', 'IN_PROGRESS'));
PREPARE f3(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE vehicle_id = $1);
PREPARE f4(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE vehicle_id = $1 AND status IN ('SCHEDULED', 'IN_PROGRESS'));
PREPARE f5(bigint) AS
SELECT EXISTS (SELECT 1 FROM vehicles WHERE operator_id = $1 AND status IN ('ACTIVE', 'MAINTENANCE'));
PREPARE f5_trips(bigint[]) AS
SELECT count(*) > 0 FROM trips WHERE vehicle_id = ANY ($1) AND status IN ('SCHEDULED', 'IN_PROGRESS');
PREPARE f6(bigint, boolean, bigint, timestamp, timestamp) AS
SELECT count(t.id) > 0 FROM trips t
 WHERE t.vehicle_id = $1 AND ($2 = false OR t.id <> $3) AND t.status <> 'CANCELLED'
   AND t.departure_time < $5 AND t.arrival_time > $4;

-- Warm the cache once, unrecorded.
\o /dev/null
\ir explain-admin-and-fk-queries-body.sql
\o

SET plan_cache_mode = force_custom_plan;
\echo '################ custom plans ################'
\ir explain-admin-and-fk-queries-body.sql
SET plan_cache_mode = force_generic_plan;
\echo '################ generic plans ################'
\ir explain-admin-and-fk-queries-body.sql
