package com.example.busbooking.workflows;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.catalogue.api.coordination.TripResources;
import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.CatalogueStatistics;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.core.api.commands.TripCancellation;
import com.example.busbooking.core.api.commands.TripCommands;
import com.example.busbooking.core.api.coordination.TripUsageQueries;
import com.example.busbooking.core.api.read.TripReadQueries;
import com.example.busbooking.core.api.read.TripSnapshot;
import com.example.busbooking.core.api.read.TripStatus;
import com.example.busbooking.core.api.reporting.BookingStatistics;
import com.example.busbooking.discovery.api.TripViews;
import com.example.busbooking.identity.api.IdentityQueries;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.workflows.internal.trip.TripScheduling;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;

@ApplicationModuleTest
@ActiveProfiles("test")
@MockitoBean(types = {TripResources.class, TripUsageQueries.class, TripReadQueries.class, TripViews.class,
        CatalogueStatistics.class, BookingStatistics.class})
class WorkflowsModuleTest {
    @MockitoBean TripCommands trips;
    @MockitoBean CatalogueQueries catalogue;
    @MockitoBean IdentityQueries identity;
    @MockitoBean NotificationCommands notifications;
    @MockitoBean AuditRecorder audit;
    @Autowired TripScheduling scheduling;

    @BeforeEach
    void cancelWithTwoRefunds() {
        var now = LocalDateTime.now();
        var trip = new TripSnapshot(1L, 2L, 3L, now, now.plusHours(1), BigDecimal.TEN, 40, TripStatus.CANCELLED);
        when(trips.cancel(1L)).thenReturn(new TripCancellation(trip, true, List.of(
                new TripCancellation.RefundOwed(11, 4, "A", "First", BigDecimal.TEN),
                new TripCancellation.RefundOwed(12, 5, "B", "Second", BigDecimal.TEN))));
        when(identity.contactEmails(List.of(4L, 5L))).thenReturn(Map.of(5L, "second@example.com"));
    }

    @Test
    void missingContactIsAuditedAndOtherPassengersStillGetNotices() {
        when(catalogue.routeSummaries(List.of(2L))).thenReturn(Map.of(2L, new RouteSummary("A", "B", 60)));
        scheduling.cancel(1L);
        verify(audit).record(failure(11, "missing_email"));
        verify(notifications).enqueue(argThat(request -> request.supersedeKey().equals("trip-cancelled:12")));
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void missingRouteLeavesATraceForEveryRefund() {
        scheduling.cancel(1L);
        verify(audit).record(failure(11, "missing_route"));
        verify(audit).record(failure(12, "missing_route"));
        verifyNoInteractions(notifications);
    }

    private AuditEvent failure(long booking, String reason) {
        return AuditEvent.failed("trip.cancellation_notice", "booking", booking)
                .with("trip_id", 1).with("reason", reason);
    }
}
