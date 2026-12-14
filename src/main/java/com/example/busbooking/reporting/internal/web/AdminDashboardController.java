package com.example.busbooking.reporting.internal.web;

import com.example.busbooking.reporting.internal.application.DashboardQuery;
import com.example.busbooking.reporting.internal.application.DashboardQuery.DashboardSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class AdminDashboardController {
    private final DashboardQuery dashboard;

    public AdminDashboardController(DashboardQuery dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/admin/dashboard/summary")
    @Operation(summary = "Count catalogue entries, trips and bookings by status for the admin dashboard")
    public DashboardSummary summary() {
        return dashboard.summary();
    }
}
