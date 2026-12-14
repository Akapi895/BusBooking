package com.example.busbooking.reporting;

import com.example.busbooking.reservation.api.reporting.BookingStatistics;
import com.example.busbooking.catalogue.api.read.CatalogueStatistics;
import com.example.busbooking.reporting.internal.application.DashboardQuery;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ApplicationModuleTest
@ActiveProfiles("test")
class ReportingModuleTest {
    @MockitoBean CatalogueStatistics catalogue;
    @MockitoBean BookingStatistics bookings;
    @Autowired DashboardQuery dashboard;

    @Test
    void keepsTripAndBookingCountsSeparateForSharedStatusNames() {
        var totals = new CatalogueStatistics.Counts(2, 1, 3, 5);
        when(catalogue.totals()).thenReturn(totals);
        when(bookings.byStatus()).thenReturn(new BookingStatistics.Counts(
                Map.of("CANCELLED", 1L), Map.of("CANCELLED", 4L)));
        var result = dashboard.summary();
        assertThat(result.catalogue()).isEqualTo(totals);
        assertThat(result.trips()).containsEntry("CANCELLED", 1L);
        assertThat(result.bookings()).containsEntry("CANCELLED", 4L);
    }
}
