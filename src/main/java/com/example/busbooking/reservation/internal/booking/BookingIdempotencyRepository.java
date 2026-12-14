package com.example.busbooking.reservation.internal.booking;

import java.time.Instant;

public interface BookingIdempotencyRepository {
    record Replay(String requestHash, long bookingId) {}

    // Returns null when the current transaction owns the key.
    Replay reserve(long userId, String key, String hash, Instant now);
    void deleteExpired(Instant now);
}
