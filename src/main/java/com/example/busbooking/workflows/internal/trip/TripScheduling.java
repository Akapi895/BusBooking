package com.example.busbooking.workflows.internal.trip;

import com.example.busbooking.catalogue.api.coordination.TripResources;
import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.identity.api.IdentityQueries;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.reservation.api.commands.AssignedVehicle;
import com.example.busbooking.reservation.api.commands.SaveTripCommand;
import com.example.busbooking.reservation.api.commands.TripCancellation;
import com.example.busbooking.reservation.api.commands.TripCommands;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trip assignment and cancellation, each in one transaction. Route and vehicle rows are locked
 * (FOR NO KEY UPDATE) before the trip is written, so a concurrent catalogue deactivation, capacity change or
 * identity change either waits for this transaction or sees the new trip.
 */
@Service
public class TripScheduling {
    private final TripCommands trips;
    private final TripResources resources;
    private final CatalogueQueries catalogue;
    private final IdentityQueries identity;
    private final NotificationCommands notifications;
    private final AuditRecorder audit;

    public TripScheduling(TripCommands trips, TripResources resources, CatalogueQueries catalogue,
                          IdentityQueries identity, NotificationCommands notifications, AuditRecorder audit) {
        this.audit = audit;
        this.trips = trips;
        this.resources = resources;
        this.catalogue = catalogue;
        this.identity = identity;
        this.notifications = notifications;
    }

    @Transactional
    public TripSnapshot create(SaveTripCommand command) {
        command.validate();
        TripSnapshot created = trips.create(command, assign(command));
        audit.record(AuditEvent.succeeded("trip.created", "trip", created.id())
                .with("route_id", created.routeId()).with("vehicle_id", created.vehicleId()));
        return created;
    }

    @Transactional
    public TripSnapshot update(long tripId, SaveTripCommand command) {
        TripSnapshot updated = trips.update(tripId, command, () -> assign(command));
        audit.record(AuditEvent.succeeded("trip.updated", "trip", tripId)
                .with("route_id", updated.routeId()).with("vehicle_id", updated.vehicleId()));
        return updated;
    }

    /**
     * Cancels the trip, releases holds, marks confirmed bookings refund-pending and queues one email per
     * refund, all in one transaction. The emails are sent after commit; a rollback sends none.
     */
    @Transactional
    public TripCancellation cancel(long tripId) {
        TripCancellation cancellation = trips.cancel(tripId);
        if (!cancellation.newlyCancelled()) return cancellation;
        audit.record(AuditEvent.succeeded("trip.cancelled", "trip", tripId)
                .with("refunds_owed", cancellation.refunds().size()));
        if (cancellation.refunds().isEmpty()) return cancellation;
        TripSnapshot trip = cancellation.trip();
        RouteSummary route = catalogue.routeSummaries(List.of(trip.routeId())).get(trip.routeId());
        Map<Long, String> emails = identity.contactEmails(
                cancellation.refunds().stream().map(TripCancellation.RefundOwed::userId).toList());
        var notices = new ArrayList<NotificationRequest>(cancellation.refunds().size());
        for (var refund : cancellation.refunds()) {
            String email = emails.get(refund.userId());
            if (route == null || email == null || email.isBlank()) {
                // Keep the refund pending. Record the affected booking for manual follow-up without exposing PII.
                audit.record(AuditEvent.failed("trip.cancellation_notice", "booking", refund.bookingId())
                        .with("trip_id", tripId).with("reason", route == null ? "missing_route" : "missing_email"));
                continue;
            }
            notices.add(NotificationRequest.tripCancelled(refund.bookingId(), email, refund.passengerName(),
                    route.origin(), route.destination(), trip.departureTime(), refund.bookingCode(), refund.amount()));
        }
        if (!notices.isEmpty()) notifications.enqueueTripCancellations(notices);
        return cancellation;
    }

    private AssignedVehicle assign(SaveTripCommand command) {
        var route = resources.lockRoute(command.routeId());
        var vehicle = resources.lockVehicle(command.vehicleId());
        if (!route.active() || !vehicle.active()) {
            throw new BusinessException("Route and vehicle must be active");
        }
        return new AssignedVehicle(vehicle.id(), vehicle.seatCapacity());
    }
}
