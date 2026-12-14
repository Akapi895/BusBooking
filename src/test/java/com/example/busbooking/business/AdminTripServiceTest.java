package com.example.busbooking.business;

import com.example.busbooking.catalogue.api.coordination.TripResources;
import com.example.busbooking.catalogue.api.coordination.TripResources.LockedRoute;
import com.example.busbooking.catalogue.api.coordination.TripResources.LockedVehicle;
import com.example.busbooking.reservation.api.commands.SaveTripCommand;
import com.example.busbooking.reservation.api.commands.TripCancellation;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.booking.BookingRepository;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.internal.trip.TripConflictException;
import com.example.busbooking.reservation.internal.trip.TripRepository;
import com.example.busbooking.reservation.internal.trip.TripService;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.workflows.internal.trip.TripScheduling;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Trip scheduling with the real reservation service and mocked catalogue locks. */
@ExtendWith(MockitoExtension.class)
class AdminTripServiceTest {
    @Mock TripRepository trips;
    @Mock TripResources catalogue;
    @Mock BookingRepository bookings;
    @Mock com.example.busbooking.catalogue.api.read.CatalogueQueries catalogueReads;
    @Mock com.example.busbooking.identity.api.IdentityQueries identity;
    @Mock com.example.busbooking.notification.api.NotificationCommands notifications;
    @Mock com.example.busbooking.audit.api.AuditRecorder audit;
    final java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC);
    TripService reservation;
    TripScheduling service;

    @BeforeEach void wire() {
        reservation = new TripService(trips, bookings, clock);
        service = new TripScheduling(reservation, catalogue, catalogueReads, identity, notifications, audit);
    }
    final LocalDateTime departure = LocalDateTime.of(2026, 11, 10, 8, 0);

    SaveTripCommand command() {
        return new SaveTripCommand(1L, 2L, departure, departure.plusHours(2), new BigDecimal("150000"));
    }

    void activeReferences() {
        when(catalogue.lockRoute(1L)).thenReturn(new LockedRoute(1L, true));
        when(catalogue.lockVehicle(2L)).thenReturn(new LockedVehicle(2L, 30, true));
    }

    @Test void createInitializesScheduledTripAndVehicleCapacity() {
        activeReferences();
        when(trips.save(any())).thenAnswer(call -> call.getArgument(0));
        TripSnapshot trip = service.create(command());
        assertThat(trip.id()).isNull();
        assertThat(trip.availableSeats()).isEqualTo(30);
        assertThat(trip.status()).isEqualTo(TripStatus.SCHEDULED);
        assertThat(trip.price()).isEqualByComparingTo("150000");
        verify(trips).save(argThat(saved -> saved.getSeatCapacity() == 30));
        var order = inOrder(catalogue, trips);
        order.verify(catalogue).lockRoute(1L);
        order.verify(catalogue).lockVehicle(2L);
        order.verify(trips).save(any());
    }

    @Test void createRejectsMissingRoute() {
        when(catalogue.lockRoute(1L)).thenThrow(new ResourceNotFoundException("Route not found with id: 1"));
        assertThatThrownBy(() -> service.create(command())).isInstanceOf(ResourceNotFoundException.class);
        verify(catalogue, never()).lockVehicle(anyLong());
        verifyNoInteractions(trips);
    }

    @Test void createRejectsMissingVehicle() {
        when(catalogue.lockRoute(1L)).thenReturn(new LockedRoute(1L, true));
        when(catalogue.lockVehicle(2L)).thenThrow(new ResourceNotFoundException("Vehicle not found with id: 2"));
        assertThatThrownBy(() -> service.create(command())).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(trips);
    }

    @Test void createRejectsInactiveRoute() {
        when(catalogue.lockRoute(1L)).thenReturn(new LockedRoute(1L, false));
        when(catalogue.lockVehicle(2L)).thenReturn(new LockedVehicle(2L, 30, true));
        assertThatThrownBy(() -> service.create(command())).isInstanceOf(BusinessException.class)
                .hasMessage("Route and vehicle must be active");
        verifyNoInteractions(trips);
    }

    @Test void createRejectsIneligibleVehicles() {
        // TripResources reports INACTIVE and MAINTENANCE vehicles alike as not active.
        when(catalogue.lockRoute(1L)).thenReturn(new LockedRoute(1L, true));
        when(catalogue.lockVehicle(2L)).thenReturn(new LockedVehicle(2L, 30, false));
        assertThatThrownBy(() -> service.create(command())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(trips);
    }

    @Test void createRejectsInvalidTimesAndPricesBeforePersistence() {
        for (BigDecimal price : new BigDecimal[]{null, new BigDecimal("-1"), new BigDecimal("1.001"), new BigDecimal("10000000000")}) {
            assertThatThrownBy(() -> service.create(new SaveTripCommand(1L, 2L, departure,
                    departure.plusHours(1), price))).isInstanceOf(BusinessException.class);
        }
        for (LocalDateTime arrival : new LocalDateTime[]{null, departure, departure.minusSeconds(1)}) {
            assertThatThrownBy(() -> service.create(new SaveTripCommand(1L, 2L, departure,
                    arrival, BigDecimal.ZERO))).isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(catalogue, trips);
    }

    Trip existing(Long vehicleId, TripStatus status) {
        return new Trip(3L, 1L, vehicleId, departure, departure.plusHours(2),
                new BigDecimal("100000"), 7, 40, status);
    }

    @Test void updateSameVehiclePreservesAvailableSeats() {
        activeReferences();
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, TripStatus.SCHEDULED)));
        when(trips.save(any())).thenAnswer(call -> call.getArgument(0));
        TripSnapshot updated = service.update(3L, command());
        assertThat(updated.availableSeats()).isEqualTo(7);
        assertThat(updated.price()).isEqualByComparingTo("150000");
        verify(trips).save(argThat(saved -> saved.getSeatCapacity() == 40));
        verifyNoInteractions(bookings);
    }

    @Test void vehicleChangeSubtractsConfirmedSeatsUnderTripLock() {
        activeReferences();
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(4L, TripStatus.SCHEDULED)));
        when(bookings.countTakenSeats(3L)).thenReturn(15L);
        when(trips.save(any())).thenAnswer(call -> call.getArgument(0));
        assertThat(service.update(3L, command()).availableSeats()).isEqualTo(15);
        verify(trips).save(argThat(saved -> saved.getSeatCapacity() == 30));
        // Lock order: trip, then route, then vehicle.
        var order = inOrder(trips, catalogue, bookings);
        verify(trips, times(1)).findByIdForUpdate(3L);
        order.verify(trips).findByIdForUpdate(3L);
        order.verify(catalogue).lockRoute(1L);
        order.verify(catalogue).lockVehicle(2L);
        order.verify(bookings).countTakenSeats(3L);
        order.verify(trips).save(any());
    }

    @Test void updateRechecksDepartureAfterWaitingForCatalogueWithoutRelockingTrip() {
        activeReferences();
        var changingClock = mock(java.time.Clock.class);
        when(changingClock.instant()).thenReturn(clock.instant(), java.time.Instant.parse("2026-11-11T00:00:00Z"));
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, TripStatus.SCHEDULED)));
        var scheduling = new TripScheduling(new TripService(trips, bookings, changingClock),
                catalogue, catalogueReads, identity, notifications, audit);
        assertThatThrownBy(() -> scheduling.update(3L, command())).isInstanceOf(TripConflictException.class);
        verify(catalogue).lockVehicle(2L);
        verify(trips, times(1)).findByIdForUpdate(3L);
        verify(trips, never()).save(any());
    }

    @Test void vehicleChangeRejectsInsufficientCapacityWithoutSaving() {
        activeReferences();
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(4L, TripStatus.SCHEDULED)));
        when(bookings.countTakenSeats(3L)).thenReturn(31L);
        assertThatThrownBy(() -> service.update(3L, command())).isInstanceOf(TripConflictException.class);
        verify(trips, never()).save(any());
    }

    @Test void updateMissingTripIs404BeforeReferenceLookups() {
        assertThatThrownBy(() -> service.update(3L, command())).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(catalogue, bookings);
    }

    @Test void updateRejectsEveryNonScheduledState() {
        for (TripStatus status : new TripStatus[]{TripStatus.CANCELLED, TripStatus.COMPLETED, TripStatus.IN_PROGRESS}) {
            when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, status)));
            assertThatThrownBy(() -> service.update(3L, command())).isInstanceOf(TripConflictException.class);
        }
        verify(trips, never()).save(any());
        verifyNoInteractions(catalogue, bookings);
    }

    @Test void cancelWithoutConfirmedBookingsSoftCancelsAndPreservesSeats() {
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, TripStatus.SCHEDULED)));
        when(trips.save(any())).thenAnswer(call -> call.getArgument(0));
        TripCancellation result = service.cancel(3L);
        assertThat(result.newlyCancelled()).isTrue();
        assertThat(result.refunds()).isEmpty();
        assertThat(result.trip().status()).isEqualTo(TripStatus.CANCELLED);
        assertThat(result.trip().availableSeats()).isEqualTo(7);
        var order = inOrder(trips, bookings);
        order.verify(trips).findByIdForUpdate(3L);
        order.verify(bookings).countTakenSeats(3L);
        order.verify(trips).save(any());
    }

    @Test void cancelWithConfirmedBookingsQueuesRefundsAndReleasesSeats() {
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, TripStatus.SCHEDULED)));
        when(bookings.countTakenSeats(3L)).thenReturn(3L);
        var owed = new TripCancellation.RefundOwed(9L, 5L, "BK-1", "Passenger", new BigDecimal("300000"));
        when(bookings.markTripRefundPending(3L)).thenReturn(List.of(owed));
        when(trips.save(any())).thenAnswer(call -> call.getArgument(0));
        TripCancellation result = service.cancel(3L);
        assertThat(result.trip().status()).isEqualTo(TripStatus.CANCELLED);
        assertThat(result.trip().availableSeats()).isEqualTo(10);
        assertThat(result.refunds()).containsExactly(owed);
        // Holds are cancelled before confirmed bookings are queued for refund (see TripService.cancel).
        var order = inOrder(bookings);
        order.verify(bookings).cancelTripHolds(3L);
        order.verify(bookings).markTripRefundPending(3L);
    }

    @Test void repeatedCancellationReturnsCurrentTripWithoutSaving() {
        Trip current = existing(2L, TripStatus.CANCELLED);
        when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(current));
        TripCancellation result = service.cancel(3L);
        assertThat(result.newlyCancelled()).isFalse();
        assertThat(result.trip()).isEqualTo(current.snapshot());
        verify(trips, never()).save(any());
        verifyNoInteractions(bookings);
    }

    @Test void cancelMissingTripIs404() {
        assertThatThrownBy(() -> service.cancel(3L)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(bookings);
    }

    @Test void cancelRejectsStartedAndCompletedTrips() {
        for (TripStatus status : new TripStatus[]{TripStatus.IN_PROGRESS, TripStatus.COMPLETED}) {
            when(trips.findByIdForUpdate(3L)).thenReturn(Optional.of(existing(2L, status)));
            assertThatThrownBy(() -> service.cancel(3L)).isInstanceOf(TripConflictException.class);
        }
        verify(trips, never()).save(any());
    }
}
