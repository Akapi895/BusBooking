package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.reporting.BookingStatistics;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;

@Repository
class JdbcBookingStatistics implements BookingStatistics {
    private final JdbcTemplate jdbc;

    JdbcBookingStatistics(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Counts byStatus() {
        Map<String, Long> trips = new HashMap<>();
        Map<String, Long> bookings = new HashMap<>();
        for (var status : TripStatus.values()) trips.put(status.name(), 0L);
        for (var status : BookingStatus.values()) bookings.put(status.name(), 0L);
        jdbc.query("""
                SELECT true AS is_trip, status, count(*) AS total FROM trips GROUP BY status
                UNION ALL
                SELECT false, status, count(*) FROM bookings GROUP BY status
                """, row -> {
            var counts = row.getBoolean("is_trip") ? trips : bookings;
            counts.put(row.getString("status"), row.getLong("total"));
        });
        return new Counts(Map.copyOf(trips), Map.copyOf(bookings));
    }
}
