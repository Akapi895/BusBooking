-- Runs the app's hot queries with EXPLAIN (ANALYZE, BUFFERS), first with the Phase 2 indexes
-- (migration V19) and then, inside the same transaction, with those indexes dropped: the plans a
-- Phase 1 schema would get. Everything is rolled back at the end, so the database is unchanged,
-- but DROP INDEX locks the tables until then: run it on a scratch database only.
--
--   psql -X -v ON_ERROR_STOP=1 -d <scratch-db> -f load-tests/sql/explain-phase2-indexes.sql
--
-- For realistic plans, load the demo data and load-tests/sql/scale-explain-data.sql first.

\set QUIET on
SET TIME ZONE 'Asia/Ho_Chi_Minh';

-- Parameters: the busiest route on its busiest future day, the user and the trip with most bookings.
SELECT to_char(now() AT TIME ZONE 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI:SS') AS now_vn \gset
SELECT r.origin_id, r.destination_id, t.departure_time::date AS search_day
  FROM trips t JOIN routes r ON r.id = t.route_id
 WHERE t.departure_time > now() AT TIME ZONE 'Asia/Ho_Chi_Minh'
   AND t.status = 'SCHEDULED' AND t.available_seats > 0
 GROUP BY 1, 2, 3 ORDER BY count(*) DESC, 1, 2, 3 LIMIT 1 \gset
SELECT user_id AS history_user FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
SELECT trip_id AS busy_trip FROM bookings GROUP BY 1 ORDER BY count(*) DESC, 1 LIMIT 1 \gset
\echo 'now_vn=' :now_vn ' route=' :origin_id '->' :destination_id ' day=' :search_day ' user=' :history_user ' trip=' :busy_trip

BEGIN;

-- One unrecorded pass first so both measured passes start from a warm cache.
\o /dev/null
\ir explain-phase2-queries.sql
\o
\echo
\echo '=================== WITH Phase 2 indexes ==================='
\ir explain-phase2-queries.sql

DROP INDEX idx_trips_bookable_departure, idx_trips_bookable_route_departure,
           idx_trips_scheduled_departure, idx_trips_in_progress_arrival,
           idx_bookings_user_booked_at, idx_bookings_trip_status, idx_bookings_hold_expiry,
           idx_bookings_notice_due, idx_booking_idempotency_expiry,
           idx_verification_outbox_due, idx_verification_outbox_user_created,
           idx_refresh_tokens_user_id, idx_refresh_tokens_expires_at;

\o /dev/null
\ir explain-phase2-queries.sql
\o
\echo
\echo '=================== WITHOUT Phase 2 indexes (Phase 1 index set) ==================='
\ir explain-phase2-queries.sql

ROLLBACK;
