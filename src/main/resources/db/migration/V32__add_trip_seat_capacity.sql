-- The capacity a trip sells is fixed when its vehicle is assigned and is owned by Core. Catalogue keeps the
-- vehicle's own capacity; Core no longer reads the vehicles table to bound seat restoration.
ALTER TABLE trips ADD COLUMN seat_capacity INTEGER;

-- Backfill from the trip's own inventory, not only the vehicle's current capacity: catalogue allowed a capacity
-- change once a vehicle had no operational trips, so a finished or cancelled trip may hold more seats
-- (available + still held or confirmed) than its vehicle has today. Operational trips get the vehicle capacity.
UPDATE trips t
   SET seat_capacity = GREATEST(
           v.seat_capacity,
           t.available_seats + COALESCE((SELECT sum(b.quantity) FROM bookings b
                                          WHERE b.trip_id = t.id AND b.status IN ('HELD', 'CONFIRMED')), 0))
  FROM vehicles v
 WHERE v.id = t.vehicle_id;

ALTER TABLE trips ALTER COLUMN seat_capacity SET NOT NULL;
ALTER TABLE trips ADD CONSTRAINT ck_trips_seat_capacity
    CHECK (seat_capacity > 0 AND available_seats <= seat_capacity);
