-- Active bookings keep their original departure time (BR-17). Existing tickets
-- and inserts from the preceding application version follow the 30-minute rule.
ALTER TABLE bookings ADD COLUMN cancellation_notice_minutes INTEGER NOT NULL DEFAULT 30
    CHECK (cancellation_notice_minutes >= 0);
