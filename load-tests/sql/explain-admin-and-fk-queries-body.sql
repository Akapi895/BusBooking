-- Included twice by explain-admin-and-fk-queries.sql (custom, then generic plans).

\echo '--- A1 admin bookings, no filter, first page (BookingRepository.findForAdmin)'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, true, 0, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE page_all;
\endif
\echo '--- exact count for page_all'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_booking(true, 0, true, 0, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_all;
\endif
\echo '--- A2 admin bookings filtered by status REFUND_PENDING'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, true, 0, false, 'REFUND_PENDING');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE page_status('REFUND_PENDING');
\endif
\echo '--- exact count for page_status'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_booking(true, 0, true, 0, false, 'REFUND_PENDING');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_status('REFUND_PENDING');
\endif
\echo '--- A3 admin bookings filtered by trip'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(true, 0, false, :busy_trip, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE page_trip(:busy_trip);
\endif
\echo '--- exact count for page_trip'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_booking(true, 0, false, :busy_trip, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_by_trip(:busy_trip);
\endif
\echo '--- A4 admin bookings filtered by user'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a1(false, :history_user, true, 0, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE page_user(:history_user);
\endif
\echo '--- exact count for page_user'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_booking(false, :history_user, true, 0, true, '');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_user(:history_user);
\endif
\echo '--- A5 admin trips of one route, every status (TripRepository.findForAdmin, first page)'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(false, :busy_route, true, '', true, now()::timestamp, now()::timestamp);
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE route_trips(:busy_route);
\endif
\echo '--- exact count for route_trips'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_trip(false, :busy_route, true, '', true, now()::timestamp, now()::timestamp);
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_by_route(:busy_route);
\endif
\echo '--- A6 admin trips on one day, every status'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(true, 0, true, '', false, :'busy_day'::timestamp, :'busy_day'::timestamp + interval '1 day');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE day_trips(:'busy_day'::timestamp, :'busy_day'::timestamp + interval '1 day');
\endif
\echo '--- exact count for day_trips'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_trip(true, 0, true, '', false, :'busy_day'::timestamp, :'busy_day'::timestamp + interval '1 day');
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_by_day(:'busy_day'::timestamp, :'busy_day'::timestamp + interval '1 day');
\endif
\echo '--- A7 admin trips with status CANCELLED'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE a2(true, 0, false, 'CANCELLED', true, now()::timestamp, now()::timestamp);
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE status_trips('CANCELLED');
\endif
\echo '--- exact count for status_trips'
\if :legacy
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_trip(true, 0, false, 'CANCELLED', true, now()::timestamp, now()::timestamp);
\else
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE count_trip_status('CANCELLED');
\endif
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
