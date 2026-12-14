package com.example.busbooking.reservation.api.reporting;

import java.util.Map;

public interface BookingStatistics {
    record Counts(Map<String, Long> trips, Map<String, Long> bookings) {}

    Counts byStatus();
}
