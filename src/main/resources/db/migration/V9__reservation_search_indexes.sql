-- ADMIN lists include historical rows outside the public bookable predicates.
CREATE INDEX idx_bookings_recent ON bookings (booked_at DESC, id DESC);
CREATE INDEX idx_bookings_status_recent ON bookings (status, booked_at DESC, id DESC);
CREATE INDEX idx_trips_route_schedule ON trips (route_id, departure_time, id);
CREATE INDEX idx_trips_vehicle ON trips (vehicle_id);
CREATE INDEX idx_trips_schedule ON trips (departure_time, id);
