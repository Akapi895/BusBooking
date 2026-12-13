package com.example.busbooking.workflows.internal.web;

import com.example.busbooking.catalogue.api.read.CatalogueStatistics;
import com.example.busbooking.core.api.reporting.BookingStatistics;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class AdminDashboardController {
    private final CatalogueStatistics catalogue;
    private final BookingStatistics statistics;

    public AdminDashboardController(CatalogueStatistics catalogue, BookingStatistics statistics) {
        this.catalogue = catalogue;
        this.statistics = statistics;
    }

    public record DashboardSummary(CatalogueStatistics.Counts catalogue,
                                   Map<String, Long> trips, Map<String, Long> bookings) {}

    @GetMapping("/api/admin/dashboard/summary")
    @Operation(summary = "Count catalogue entries, trips and bookings by status for the admin dashboard")
    public DashboardSummary summary() {
        var counts = statistics.byStatus();
        return new DashboardSummary(catalogue.totals(), counts.trips(), counts.bookings());
    }
}
