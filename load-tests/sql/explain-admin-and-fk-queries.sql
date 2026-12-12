-- Plans of the admin screens and catalogue dependency checks, which no Phase 2 index was built for.
-- Each query is PREPAREd and run twice: with a custom plan (parameters known, what psql shows for
-- literals) and with the generic plan PostgreSQL switches prepared statements to after a few runs.
-- The `(:skip = true OR column = :value)` filters of the JPQL queries only fold away in a custom plan.
-- Read-only: run on a scratch database that has the demo data and scale-explain-data.sql loaded.
--
--   psql -X -v ON_ERROR_STOP=1 -d <scratch-db> -f load-tests/sql/explain-admin-and-fk-queries.sql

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
PREPARE a1(boolean, bigint, boolean, bigint, boolean, varchar) AS
SELECT b.* FROM bookings b
 WHERE ($1 = true OR b.user_id = $2) AND ($3 = true OR b.trip_id = $4) AND ($5 = true OR b.status = $6)
 ORDER BY b.booked_at DESC, b.id DESC LIMIT 20;

PREPARE a2(boolean, bigint, boolean, varchar, boolean, timestamp, timestamp) AS
SELECT t.*, r.*, o.*, d.*, v.*, op.*
  FROM trips t
  JOIN routes r ON r.id = t.route_id
  JOIN locations o ON o.id = r.origin_id
  JOIN locations d ON d.id = r.destination_id
  JOIN vehicles v ON v.id = t.vehicle_id
  JOIN bus_operators op ON op.id = v.operator_id
 WHERE ($1 = true OR t.route_id = $2) AND ($3 = true OR t.status = $4)
   AND ($5 = true OR (t.departure_time >= $6 AND t.departure_time < $7))
 ORDER BY t.departure_time, t.id;

PREPARE f1(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE route_id = $1);
PREPARE f2(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE route_id = $1 AND status IN ('SCHEDULED', 'IN_PROGRESS'));
PREPARE f3(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE vehicle_id = $1);
PREPARE f4(bigint) AS SELECT EXISTS (SELECT 1 FROM trips WHERE vehicle_id = $1 AND status IN ('SCHEDULED', 'IN_PROGRESS'));
PREPARE f5(bigint) AS
SELECT EXISTS (SELECT 1 FROM vehicles vehicle WHERE vehicle.operator_id = $1 AND vehicle.status IN ('ACTIVE', 'MAINTENANCE'))
    OR EXISTS (SELECT 1 FROM trips trip JOIN vehicles vehicle ON vehicle.id = trip.vehicle_id
                WHERE vehicle.operator_id = $1 AND trip.status IN ('SCHEDULED', 'IN_PROGRESS'));
PREPARE f6(bigint, boolean, bigint, timestamp, timestamp) AS
SELECT count(t.id) > 0 FROM trips t
 WHERE t.vehicle_id = $1 AND ($2 = false OR t.id <> $3) AND t.status <> 'CANCELLED'
   AND t.departure_time < $5 AND t.arrival_time > $4;

-- Warm the cache once, unrecorded.
\o /dev/null
EXECUTE a1(true, 0, true, 0, true, '');
EXECUTE a2(true, 0, true, '', true, now()::timestamp, now()::timestamp);
EXECUTE f1(:missing_id); EXECUTE f3(:missing_id); EXECUTE f5(:missing_id);
\o

SET plan_cache_mode = force_custom_plan;
\echo '################ custom plans ################'
\ir explain-admin-and-fk-queries-body.sql
SET plan_cache_mode = force_generic_plan;
\echo '################ generic plans ################'
\ir explain-admin-and-fk-queries-body.sql
