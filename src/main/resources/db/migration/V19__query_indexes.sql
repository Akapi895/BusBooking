-- Phase 2: query indexes (formerly spread over V17, V19, V20, V22, V25, V26 and V28).
-- Each index names the query it serves. Partial indexes cover only the rows that query reads,
-- so they stay small and cost less to maintain on writes.

-- Public trip search (SpringDataTripRepository.searchFiltered): only bookable trips, sorted by
-- departure_time, id and paged, so the index order removes the sort.
CREATE INDEX idx_trips_bookable_departure ON trips (departure_time, id)
    WHERE status = 'SCHEDULED' AND available_seats > 0;
CREATE INDEX idx_trips_bookable_route_departure ON trips (route_id, departure_time, id)
    WHERE status = 'SCHEDULED' AND available_seats > 0;

-- Trip lifecycle job (advanceLifecycle, every 30 s): SCHEDULED trips past departure_time and
-- IN_PROGRESS trips past arrival_time.
CREATE INDEX idx_trips_scheduled_departure ON trips (departure_time)
    WHERE status = 'SCHEDULED';
CREATE INDEX idx_trips_in_progress_arrival ON trips (arrival_time)
    WHERE status = 'IN_PROGRESS';

-- "My bookings" history: newest first, paged.
CREATE INDEX idx_bookings_user_booked_at ON bookings (user_id, booked_at DESC, id DESC);

-- Seats taken on a trip (countSeats), and the bulk updates run when a trip is cancelled
-- (cancelTripHolds, markTripRefundPending).
CREATE INDEX idx_bookings_trip_status ON bookings (trip_id, status);

-- Hold expiry job (expireHolds, every 15 s).
CREATE INDEX idx_bookings_hold_expiry ON bookings (hold_expires_at) WHERE status = 'HELD';

-- Trip cancellation email worker (TripCancellationNotices, FOR UPDATE SKIP LOCKED).
CREATE INDEX idx_bookings_notice_due ON bookings (notice_due_at) WHERE notice_due_at IS NOT NULL;

-- Expired Idempotency-Key cleanup.
CREATE INDEX idx_booking_idempotency_expiry ON booking_idempotency (expires_at);

-- OTP outbox worker (due, unfinished rows) and the resend cooldown check per user.
CREATE INDEX idx_verification_outbox_due
    ON verification_outbox (next_attempt_at, id) WHERE finished_at IS NULL;
CREATE INDEX idx_verification_outbox_user_created
    ON verification_outbox (user_id, created_at DESC);

-- Refresh token revocation per user, and expired token cleanup.
CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);
