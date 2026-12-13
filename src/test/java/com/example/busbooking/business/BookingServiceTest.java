package com.example.busbooking.business;

import com.example.busbooking.core.internal.booking.Booking;
import com.example.busbooking.core.internal.booking.BookingRepository;
import com.example.busbooking.core.internal.booking.BookingService;
import com.example.busbooking.core.internal.booking.BookingStatus;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.platform.api.ForbiddenOperationException;
import com.example.busbooking.core.internal.booking.InsufficientSeatsException;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.core.internal.trip.Trip;
import com.example.busbooking.core.internal.trip.TripRepository;
import com.example.busbooking.core.api.read.TripStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long TRIP_ID = 10L;
    private static final Long BOOKING_ID = 100L;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private TripRepository tripRepository;

    @org.mockito.Spy java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC);
    private final java.time.LocalDateTime future = java.time.LocalDateTime.of(2026, 1, 2, 8, 0);

    @Mock
    private com.example.busbooking.core.internal.booking.BookingIdempotencyRepository idempotency;

    @Mock
    private com.example.busbooking.audit.api.AuditRecorder audit;

    @InjectMocks
    private BookingService bookingService;

    @Test
    void customerCancellationIsRejectedAtTheThirtyMinuteBoundary() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);

        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(booking.getCancellationNoticeMinutes()).thenReturn(30);
        when(trip.getDepartureTime()).thenReturn(java.time.LocalDateTime.of(2026, 1, 1, 7, 30));
        assertThrows(BusinessException.class, () -> bookingService.cancel(USER_ID, false, BOOKING_ID));
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
    }

    @Test
    void create_whenValid_shouldHoldSeatsForTenMinutes() {
        when(tripRepository.reserveSeats(eq(TRIP_ID), eq(2), any())).thenReturn(
                Optional.of(new TripRepository.SeatReservation(new BigDecimal("150000"), future)));

        Booking savedBooking = mock(Booking.class);
        when(bookingRepository.insertHold(any(), eq(10), isNull())).thenReturn(Optional.of(savedBooking));

        Booking result = bookingService.create(USER_ID, TRIP_ID, "Nguyen Van A", "0901234567", 2);

        assertSame(savedBooking, result);
        ArgumentCaptor<Booking> captor = ArgumentCaptor.forClass(Booking.class);
        verify(bookingRepository).insertHold(captor.capture(), eq(10), isNull());
        Booking newBooking = captor.getValue();
        assertEquals(USER_ID, newBooking.getUserId());
        assertEquals(TRIP_ID, newBooking.getTripId());
        assertEquals(2, newBooking.getQuantity());
        assertEquals(new BigDecimal("150000"), newBooking.getUnitPrice());
        assertEquals(new BigDecimal("300000"), newBooking.getTotalAmount());
        assertEquals(BookingStatus.HELD, newBooking.getStatus());
        assertEquals(30, newBooking.getCancellationNoticeMinutes());
        assertEquals(newBooking.getBookedAt().plusMinutes(10), newBooking.getHoldExpiresAt());
        assertNotNull(newBooking.getBookingCode());
        assertTrue(newBooking.getBookingCode().startsWith("BK-"));
        verify(tripRepository, never()).findReservationForUpdate(TRIP_ID);
    }

    @Test
    void create_whenQuantityIsZero_shouldRejectWithoutAccessingDatabase() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 0));

        assertEquals("Quantity must be greater than zero", exception.getMessage());
        verifyNoInteractions(tripRepository, bookingRepository);
    }

    @Test
    void create_whenTripDoesNotExist_shouldThrowNotFound() {
        when(tripRepository.findReservationForUpdate(TRIP_ID)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 1));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void create_whenTripIsNotScheduled_shouldReject() {
        Trip trip = mock(Trip.class);
        when(tripRepository.findReservationForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.CANCELLED);

        assertThrows(BusinessException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 1));
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void create_whenNotEnoughSeats_shouldReject() {
        Trip trip = mock(Trip.class);
        when(tripRepository.findReservationForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getAvailableSeats()).thenReturn(1);

        assertThrows(InsufficientSeatsException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 2));
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void create_whenSeatsBecomeAvailableAfterFirstAttempt_shouldReserveWithRowLocked() {
        Trip trip = mock(Trip.class);
        when(tripRepository.findReservationForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getAvailableSeats()).thenReturn(3);
        when(tripRepository.reserveSeats(eq(TRIP_ID), eq(2), any())).thenReturn(
                Optional.empty(), Optional.of(new TripRepository.SeatReservation(new BigDecimal("150000"), future)));
        Booking saved = mock(Booking.class);
        when(bookingRepository.insertHold(any(), eq(10), isNull())).thenReturn(Optional.of(saved));

        assertSame(saved, bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 2));
        verify(tripRepository, times(2)).reserveSeats(eq(TRIP_ID), eq(2), any());
    }

    @Test
    void create_whenReservationCompletesAtDeparture_shouldRejectWithoutSaving() {
        var departure = java.time.LocalDateTime.of(2026, 1, 1, 7, 0);
        when(tripRepository.reserveSeats(eq(TRIP_ID), eq(2), any())).thenReturn(
                Optional.of(new TripRepository.SeatReservation(new BigDecimal("150000"), departure)));

        assertThrows(BusinessException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "A", "0901234567", 2));
        verifyNoInteractions(bookingRepository);
    }

    @Test
    void get_whenOwnerRequestsBooking_shouldReturnBooking() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findById(BOOKING_ID)).thenReturn(Optional.of(booking));
        when(booking.getUserId()).thenReturn(USER_ID);

        assertSame(booking, bookingService.get(USER_ID, false, BOOKING_ID));
    }

    @Test
    void get_whenAnotherUserRequestsBooking_shouldThrowForbidden() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findById(BOOKING_ID)).thenReturn(Optional.of(booking));
        when(booking.getUserId()).thenReturn(2L);

        assertThrows(ForbiddenOperationException.class,
                () -> bookingService.get(USER_ID, false, BOOKING_ID));
    }

    @Test
    void get_whenAdminRequestsBooking_shouldReturnBooking() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findById(BOOKING_ID)).thenReturn(Optional.of(booking));

        assertSame(booking, bookingService.get(USER_ID, true, BOOKING_ID));
    }

    @Test
    void history_shouldReturnUserBookings() {
        List<Booking> bookings = List.of(mock(Booking.class), mock(Booking.class));
        when(bookingRepository.findByUserId(USER_ID)).thenReturn(bookings);

        assertSame(bookings, bookingService.history(USER_ID));
        verify(bookingRepository).findByUserId(USER_ID);
    }

    @Test
    void cancel_whenOwnerCancelsConfirmedBooking_shouldRestoreSeatsAndUpdateStatus() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getTripId()).thenReturn(TRIP_ID);
        when(booking.getQuantity()).thenReturn(2);
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getAvailableSeats()).thenReturn(3);
        when(trip.getSeatCapacity()).thenReturn(10);
        when(tripRepository.updateAvailableSeats(TRIP_ID, 2)).thenReturn(true);
        Booking cancelledBooking = mock(Booking.class);
        when(bookingRepository.updateStatus(BOOKING_ID, BookingStatus.CANCELLED))
                .thenReturn(cancelledBooking);

        Booking result = bookingService.cancel(USER_ID, false, BOOKING_ID);

        assertSame(cancelledBooking, result);
        verify(tripRepository).updateAvailableSeats(TRIP_ID, 2);
        verify(bookingRepository).updateStatus(BOOKING_ID, BookingStatus.CANCELLED);
    }

    @Test
    void cancel_whenNotOwner_shouldThrowForbiddenAndNotRestoreSeats() {


        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, 2L)));
        assertThrows(ForbiddenOperationException.class,
                () -> bookingService.cancel(USER_ID, false, BOOKING_ID));
        verifyNoInteractions(tripRepository);
        verify(bookingRepository, never()).updateStatus(anyLong(), any(BookingStatus.class));
    }

    @Test
    void cancel_whenAlreadyCancelled_shouldReturnBookingWithoutRestoringSeats() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(mock(Trip.class)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CANCELLED);

        assertSame(booking, bookingService.cancel(USER_ID, false, BOOKING_ID));
        var locks = inOrder(tripRepository, bookingRepository);
        locks.verify(tripRepository).findByIdForUpdate(TRIP_ID);
        locks.verify(bookingRepository).findByIdForUpdate(BOOKING_ID);
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
        verify(bookingRepository, never()).updateStatus(anyLong(), any(BookingStatus.class));
    }

    @Test
    void cancel_whenSeatRestoreFails_shouldRejectWithoutUpdatingBooking() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getTripId()).thenReturn(TRIP_ID);
        when(booking.getQuantity()).thenReturn(2);
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getAvailableSeats()).thenReturn(3);
        when(trip.getSeatCapacity()).thenReturn(10);
        when(tripRepository.updateAvailableSeats(TRIP_ID, 2)).thenReturn(false);

        assertThrows(BusinessException.class,
                () -> bookingService.cancel(USER_ID, false, BOOKING_ID));
        verify(bookingRepository, never()).updateStatus(anyLong(), any(BookingStatus.class));
    }

    @Test
    void cancel_whenRestoringWouldExceedVehicleCapacity_shouldRejectWithoutUpdating() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);

        when(booking.getQuantity()).thenReturn(2);
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getAvailableSeats()).thenReturn(9);
        when(trip.getSeatCapacity()).thenReturn(10);

        assertThrows(BusinessException.class,
                () -> bookingService.cancel(USER_ID, false, BOOKING_ID));

        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
        verify(bookingRepository, never()).updateStatus(anyLong(), any(BookingStatus.class));
    }

    @Test
    void cancel_whenAdminCancelsBookingOfDepartedTrip_shouldRejectWithoutRestoringSeats() {
        for (TripStatus status : List.of(TripStatus.IN_PROGRESS, TripStatus.COMPLETED)) {
            Booking booking = mock(Booking.class);
            Trip trip = mock(Trip.class);
            when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
            when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));
            when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);

            when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
            when(trip.getStatus()).thenReturn(status);

            assertThrows(BusinessException.class, () -> bookingService.cancel(99L, true, BOOKING_ID));
        }
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
        verify(bookingRepository, never()).updateStatus(anyLong(), any(BookingStatus.class));
    }

    @Test
    void cancel_whenAdminCancelsScheduledTripPastItsDepartureTime_shouldReject() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);

        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        // The lifecycle job has not yet moved the trip to IN_PROGRESS.
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getDepartureTime()).thenReturn(java.time.LocalDateTime.of(2026, 1, 1, 6, 59));

        assertThrows(BusinessException.class, () -> bookingService.cancel(99L, true, BOOKING_ID));
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
    }

    @Test
    void cancel_whenAdminCancelsInsideCustomerWindow_shouldStillRestoreSeats() {
        Booking booking = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));
        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);
        when(booking.getTripId()).thenReturn(TRIP_ID);
        when(booking.getQuantity()).thenReturn(1);
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        // 07:00 Vietnam time now; departure in 10 minutes is inside the customer cutoff.
        when(trip.getDepartureTime()).thenReturn(java.time.LocalDateTime.of(2026, 1, 1, 7, 10));
        when(trip.getAvailableSeats()).thenReturn(3);
        when(trip.getSeatCapacity()).thenReturn(10);
        when(tripRepository.updateAvailableSeats(TRIP_ID, 1)).thenReturn(true);

        bookingService.cancel(99L, true, BOOKING_ID);
        verify(bookingRepository).updateStatus(BOOKING_ID, BookingStatus.CANCELLED);
    }

    @Test
    void cancel_whenBookingAwaitsRefund_shouldRejectWithoutRestoringSeats() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(mock(Trip.class)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.REFUND_PENDING);

        assertThrows(BusinessException.class, () -> bookingService.cancel(USER_ID, false, BOOKING_ID));
        verify(tripRepository, never()).updateAvailableSeats(anyLong(), anyInt());
    }

    @Test
    void markRefunded_onlyAcceptsBookingsAwaitingRefund() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));
        for (BookingStatus status : List.of(BookingStatus.CONFIRMED, BookingStatus.CANCELLED, BookingStatus.REFUNDED)) {
            when(booking.getStatus()).thenReturn(status);
            assertThrows(BusinessException.class, () -> bookingService.markRefunded(BOOKING_ID));
        }
        verify(bookingRepository, never()).markRefunded(anyLong(), any());

        when(booking.getStatus()).thenReturn(BookingStatus.REFUND_PENDING);
        when(booking.getTotalAmount()).thenReturn(new java.math.BigDecimal("300000.00"));
        Booking refunded = mock(Booking.class);
        when(bookingRepository.markRefunded(eq(BOOKING_ID), any())).thenReturn(refunded);
        assertSame(refunded, bookingService.markRefunded(BOOKING_ID));
        verify(audit).record(argThat(event -> event.action().equals("booking.refunded")
                && event.metadata().get("amount").equals("300000.00")));
    }

    @Test
    void create_whenKeyReplaysCancelledBooking_shouldReturnItsCurrentStatus() {
        Booking cancelled = mock(Booking.class);
        when(idempotency.reserve(eq(USER_ID), eq("retry"), anyString(), any()))
                .thenAnswer(call -> new com.example.busbooking.core.internal.booking.BookingIdempotencyRepository
                        .Replay(call.getArgument(2), BOOKING_ID));
        when(bookingRepository.findById(BOOKING_ID)).thenReturn(Optional.of(cancelled));

        assertSame(cancelled, bookingService.create(USER_ID, TRIP_ID, "Nguyen Van A", "0901234567", 2, "retry"));
        verify(tripRepository, never()).reserveSeats(anyLong(), anyInt(), any());
    }

    @Test
    void create_whenExceedingPerUserSeatLimit_shouldRejectSingleAndCumulativeRequests() {
        assertThrows(BusinessException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "Nguyen Van A", "0901234567", 11));
        verify(tripRepository, never()).reserveSeats(anyLong(), anyInt(), any());

        when(tripRepository.reserveSeats(eq(TRIP_ID), eq(3), any()))
                .thenReturn(Optional.of(new com.example.busbooking.core.internal.trip.TripRepository.SeatReservation(
                        new BigDecimal("150000"), future)));
        when(bookingRepository.insertHold(any(), eq(10), isNull())).thenReturn(Optional.empty());

        assertThrows(BusinessException.class,
                () -> bookingService.create(USER_ID, TRIP_ID, "Nguyen Van A", "0901234567", 3));
        verify(bookingRepository).insertHold(any(), eq(10), isNull());
    }

    // Clock is 2026-01-01T00:00Z, i.e. 07:00 in Vietnam.
    private Booking held(java.time.LocalDateTime holdExpiresAt) {
        return new Booking(BOOKING_ID, "BK-1", USER_ID, TRIP_ID, "Nguyen Van A", "0901234567", 1,
                new BigDecimal("150000"), new BigDecimal("150000"), BookingStatus.HELD,
                java.time.LocalDateTime.of(2026, 1, 1, 6, 55), holdExpiresAt, 30);
    }

    @Test
    void confirm_whenHoldIsRunning_shouldConfirm() {
        Booking confirmed = mock(Booking.class);
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(held(java.time.LocalDateTime.of(2026, 1, 1, 7, 5))));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getDepartureTime()).thenReturn(future);
        when(bookingRepository.confirm(BOOKING_ID)).thenReturn(confirmed);

        assertSame(confirmed, bookingService.confirm(USER_ID, false, BOOKING_ID));
    }

    @Test
    void confirm_whenHoldDeadlineHasPassed_shouldRejectAsExpiredBeforeTheJobRuns() {
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(mock(Trip.class)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(held(java.time.LocalDateTime.of(2026, 1, 1, 7, 0))));

        assertThrows(com.example.busbooking.core.internal.booking.HoldExpiredException.class,
                () -> bookingService.confirm(USER_ID, false, BOOKING_ID));
        verify(bookingRepository, never()).confirm(anyLong());
    }

    @Test
    void confirm_whenHoldAlreadyExpired_shouldRejectAsExpired() {
        Booking expired = mock(Booking.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(mock(Trip.class)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(expired));
        when(expired.getStatus()).thenReturn(BookingStatus.EXPIRED);

        assertThrows(com.example.busbooking.core.internal.booking.HoldExpiredException.class,
                () -> bookingService.confirm(USER_ID, false, BOOKING_ID));
    }

    @Test
    void confirm_whenAlreadyConfirmed_shouldReturnBookingUnchanged() {
        Booking booking = mock(Booking.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(mock(Trip.class)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(booking));

        when(booking.getStatus()).thenReturn(BookingStatus.CONFIRMED);

        assertSame(booking, bookingService.confirm(USER_ID, false, BOOKING_ID));
        verify(bookingRepository, never()).confirm(anyLong());
    }

    @Test
    void confirm_whenAnotherUsersHold_shouldThrowForbidden() {

        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, 2L)));
        assertThrows(ForbiddenOperationException.class, () -> bookingService.confirm(99L, false, BOOKING_ID));
        verify(bookingRepository, never()).confirm(anyLong());
    }

    @Test
    void confirm_whenTripWasCancelled_shouldReject() {
        Trip trip = mock(Trip.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(held(java.time.LocalDateTime.of(2026, 1, 1, 7, 5))));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getStatus()).thenReturn(TripStatus.CANCELLED);

        assertThrows(BusinessException.class, () -> bookingService.confirm(USER_ID, false, BOOKING_ID));
        verify(bookingRepository, never()).confirm(anyLong());
    }

    @Test
    void cancel_whenHoldIsRunning_shouldReleaseSeats() {
        Trip trip = mock(Trip.class);
        Booking cancelled = mock(Booking.class);
        when(bookingRepository.findOwnership(BOOKING_ID)).thenReturn(Optional.of(new BookingRepository.Ownership(TRIP_ID, USER_ID)));
        when(bookingRepository.findByIdForUpdate(BOOKING_ID)).thenReturn(Optional.of(held(java.time.LocalDateTime.of(2026, 1, 1, 7, 5))));
        when(tripRepository.findByIdForUpdate(TRIP_ID)).thenReturn(Optional.of(trip));
        when(trip.getDepartureTime()).thenReturn(future);
        when(trip.getStatus()).thenReturn(TripStatus.SCHEDULED);
        when(trip.getAvailableSeats()).thenReturn(5);
        when(trip.getSeatCapacity()).thenReturn(40);
        when(tripRepository.updateAvailableSeats(TRIP_ID, 1)).thenReturn(true);
        when(bookingRepository.updateStatus(BOOKING_ID, BookingStatus.CANCELLED)).thenReturn(cancelled);

        assertSame(cancelled, bookingService.cancel(USER_ID, false, BOOKING_ID));
        verify(tripRepository).updateAvailableSeats(TRIP_ID, 1);
    }
}
