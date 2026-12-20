-- Compare selected indexes on the same schema, inside one transaction.
-- Use only on a disposable database: DROP INDEX locks tables until ROLLBACK.
--
--   psql -X -v ON_ERROR_STOP=1 -d <scratch-db> -f load-tests/sql/explain-phase2-indexes.sql
--
-- For realistic plans, load the demo data and load-tests/sql/scale-explain-data.sql first.

\set ON_ERROR_STOP on
\set QUIET on
SET TIME ZONE 'Asia/Ho_Chi_Minh';

-- Parameters: the busiest route on its busiest future day, the user and the trip with most bookings.
SELECT to_char(now() AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI:SS') AS now_vn \gset
SELECT r.origin_id, r.destination_id, t.departure_time::date AS search_day
  FROM trips t JOIN routes r ON r.id = t.route_id
 WHERE t.departure_time > now() AT TIME ZONE 'Asia/Ho_Chi_Minh'
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 GROUP BY 1, 2, 3 ORDER BY count(*) DESC, 1, 2, 3 LIMIT 1 \gset
SELECT array_agg(id ORDER BY id) AS route_ids FROM routes
 WHERE origin_id = :origin_id AND destination_id = :destination_id \gset
SELECT user_id AS history_user FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
SELECT trip_id AS busy_trip FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
\echo 'now_vn=' :now_vn ' route=' :origin_id '->' :destination_id ' day=' :search_day ' user=' :history_user ' trip=' :busy_trip

BEGIN;

-- One unrecorded pass first so both measured passes start from a warm cache.
\o /dev/null
\ir explain-phase2-queries.sql
\o
\echo
\echo '=================== WITH selected indexes ==================='
\ir explain-phase2-queries.sql

DROP INDEX idx_trips_bookable_departure, idx_trips_bookable_route_departure,
           idx_trips_scheduled_departure, idx_trips_in_progress_arrival,
           idx_bookings_user_booked_at, idx_bookings_trip_status, idx_bookings_hold_expiry,
           idx_notification_jobs_claim_codes, idx_notification_jobs_claim_other, audit.idx_audit_log_subject;

\o /dev/null
\ir explain-phase2-queries.sql
\o
\echo
\echo '=================== WITHOUT selected indexes ==================='
\ir explain-phase2-queries.sql

ROLLBACK;
