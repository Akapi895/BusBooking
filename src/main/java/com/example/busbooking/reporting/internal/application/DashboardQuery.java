package com.example.busbooking.reporting.internal.application;

import com.example.busbooking.catalogue.api.read.CatalogueStatistics;
import com.example.busbooking.reservation.api.reporting.BookingStatistics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class DashboardQuery {
    private final CatalogueStatistics catalogue;
    private final BookingStatistics bookings;

    public DashboardQuery(CatalogueStatistics catalogue, BookingStatistics bookings) {
        this.catalogue = catalogue;
        this.bookings = bookings;
    }

    public record DashboardSummary(CatalogueStatistics.Counts catalogue,
                                   Map<String, Long> trips, Map<String, Long> bookings) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardSummary summary() {
        var counts = bookings.byStatus();
        return new DashboardSummary(catalogue.totals(), counts.trips(), counts.bookings());
    }
}
