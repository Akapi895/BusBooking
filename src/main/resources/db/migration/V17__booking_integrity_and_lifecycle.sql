-- Phase 2: booking integrity and lifecycle (formerly V17, V18, V21, V25 and V26).
-- Indexes for these tables are in V19.

-- Idempotency-Key: a retried POST /api/bookings returns the first booking instead of a new one.
CREATE TABLE booking_idempotency (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    request_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    booking_id BIGINT REFERENCES bookings(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, request_key)
);

-- A vehicle cannot run two trips that overlap in time (cancelled trips excluded).
CREATE EXTENSION IF NOT EXISTS btree_gist;
DO $$
DECLARE
    conflict RECORD;
BEGIN
    SELECT a.vehicle_id, a.id AS first_trip, b.id AS second_trip
      INTO conflict
      FROM trips a
      JOIN trips b ON a.vehicle_id = b.vehicle_id AND a.id < b.id
     WHERE a.status <> 'CANCELLED' AND b.status <> 'CANCELLED'
       AND tsrange(a.departure_time, a.arrival_time) && tsrange(b.departure_time, b.arrival_time)
     LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'Resolve overlapping trips % and % for vehicle % before applying V17',
            conflict.first_trip, conflict.second_trip, conflict.vehicle_id;
    END IF;
END $$;
ALTER TABLE trips ADD CONSTRAINT trips_vehicle_schedule_no_overlap
    EXCLUDE USING gist (vehicle_id WITH =, tsrange(departure_time, arrival_time) WITH &&)
    WHERE (status <> 'CANCELLED');

-- Large bookings overflowed NUMERIC(12,2).
ALTER TABLE bookings ALTER COLUMN total_amount TYPE NUMERIC(22,2);

-- Booking states:
--   HELD -> CONFIRMED, or HELD -> EXPIRED when hold_expires_at passes (seats go back to the trip);
--   CONFIRMED -> CANCELLED by the customer or an admin;
--   CONFIRMED -> REFUND_PENDING -> REFUNDED when an admin cancels the trip and pays back outside the system.
ALTER TABLE bookings DROP CONSTRAINT ck_bookings_status;
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_status
    CHECK (status IN ('HELD', 'CONFIRMED', 'EXPIRED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED'));

ALTER TABLE bookings
    ADD COLUMN refunded_at TIMESTAMPTZ,
    -- Non-null while the cancellation email still has to be sent; also the next attempt time.
    ADD COLUMN notice_due_at TIMESTAMPTZ,
    ADD COLUMN notice_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN hold_expires_at TIMESTAMP;
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_hold_expiry
    CHECK (status <> 'HELD' OR hold_expires_at IS NOT NULL);
