-- Included twice by explain-admin-and-fk-queries.sql (custom, then generic plans).

\echo '--- A1 admin bookings, no filter, first page (BookingRepository.findForAdmin)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, true, 0, true, '');
\echo '--- A2 admin bookings filtered by status REFUND_PENDING'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, true, 0, false, 'REFUND_PENDING');
\echo '--- A3 admin bookings filtered by trip'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, false, :busy_trip, true, '');
\echo '--- A4 admin bookings filtered by user'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(false, :history_user, true, 0, true, '');
\echo '--- A5 admin trips of one route, every status (TripRepository.findForAdmin, unpaged)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(false, :busy_route, true, '', true, now()::timestamp, now()::timestamp);
\echo '--- A6 admin trips on one day, every status'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(true, 0, true, '', false, :'busy_day'::timestamp, :'busy_day'::timestamp + interval '1 day');
\echo '--- A7 admin trips with status CANCELLED'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(true, 0, false, 'CANCELLED', true, now()::timestamp, now()::timestamp);
\echo '--- F1 route has any trip (route update), worst case: none'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f1(:missing_id);
\echo '--- F2 route has an operational trip, worst case: none'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f2(:missing_id);
\echo '--- F3 vehicle has any trip (vehicle update), worst case: none'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f3(:missing_id);
\echo '--- F4 vehicle has an operational trip, worst case: none'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f4(:missing_id);
\echo '--- F5 operator has active vehicles, worst case: none'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f5(:missing_id);
\echo '--- F5b Reservation checks operational trips for vehicle IDs supplied by Catalogue'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f5_trips(ARRAY[:missing_id]::bigint[]);
\echo '--- F6 vehicle schedule overlap pre-check (TripService, on every trip save)'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE f6(:busy_vehicle, false, 0, :'busy_departure'::timestamp, :'busy_arrival'::timestamp);
