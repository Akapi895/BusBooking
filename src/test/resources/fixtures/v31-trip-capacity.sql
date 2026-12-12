-- Valid pre-V32 data: vehicle 2101 sold a 50-seat trip that was later cancelled, then its capacity was reduced to 40
-- (allowed because it no longer had operational trips). Vehicle 2102 has a live trip with held and confirmed seats.
INSERT INTO users (id, full_name, email, password, phone, role_id, status, email_verified)
VALUES (2101, 'Capacity Fixture', 'capacity-upgrade@example.com', 'fixture-only', '0901234567',
        (SELECT id FROM roles WHERE name = 'USER'), 'ACTIVE', TRUE);
INSERT INTO locations (id, name, province, address) VALUES
    (2101, 'Capacity Origin', 'Fixture Province', 'Origin Address'),
    (2102, 'Capacity Destination', 'Fixture Province', 'Destination Address');
INSERT INTO bus_operators (id, name, address, phone, email, status)
VALUES (2101, 'Capacity Operator', 'Operator Address', '0901234567', 'capacity-operator@example.com', 'ACTIVE');
INSERT INTO routes (id, origin_id, destination_id, estimated_duration_minutes, status)
VALUES (2101, 2101, 2102, 120, 'ACTIVE');
INSERT INTO vehicles (id, operator_id, license_plate, vehicle_type, seat_capacity, status) VALUES
    (2101, 2101, 'CAPACITY-REDUCED', 'BUS', 40, 'ACTIVE'),
    (2102, 2101, 'CAPACITY-LIVE', 'BUS', 10, 'ACTIVE');
INSERT INTO trips (id, route_id, vehicle_id, departure_time, arrival_time, price, available_seats, status) VALUES
    (2101, 2101, 2101, '2025-01-01 08:00:00', '2025-01-01 10:00:00', 150000, 50, 'CANCELLED'),
    (2102, 2101, 2102, '2099-01-01 08:00:00', '2099-01-01 10:00:00', 150000, 6, 'SCHEDULED');
INSERT INTO bookings (id, booking_code, user_id, trip_id, passenger_name, passenger_phone,
                      quantity, unit_price, total_amount, status, booked_at, hold_expires_at) VALUES
    (2101, 'V31-HELD', 2101, 2102, 'Capacity Fixture', '0901234567', 2, 150000, 300000, 'HELD',
     '2098-12-01 08:00:00', '2098-12-01 08:10:00'),
    (2102, 'V31-CONFIRMED', 2101, 2102, 'Capacity Fixture', '0901234567', 2, 150000, 300000, 'CONFIRMED',
     '2098-12-01 08:00:00', NULL);
