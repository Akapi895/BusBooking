package com.example.busbooking.reservation.api.read;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;

/** Display data for the distinct trips on one page of the current user's bookings. */
public interface BookingTripViews {
    record BookingTripSummary(String origin, String destination, LocalDateTime departureTime, String operatorName) { }

    Map<Long, BookingTripSummary> summaries(Collection<Long> tripIds);
}
