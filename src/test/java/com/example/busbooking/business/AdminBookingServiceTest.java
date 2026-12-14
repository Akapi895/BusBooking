package com.example.busbooking.business;

import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.internal.booking.BookingRepository;
import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import com.example.busbooking.reservation.internal.inventory.SeatInventory;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminBookingServiceTest {
    BookingRepository repository = mock(BookingRepository.class);
    com.example.busbooking.audit.api.AuditRecorder audit = mock(com.example.busbooking.audit.api.AuditRecorder.class);
    BookingService service = new BookingService(repository, mock(SeatInventory.class), null, java.time.Clock.fixed(java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC), audit);

    @Test void filtersAreDelegatedAndResultsAreNotRestrictedToCurrentUser() {
        Booking booking = mock(Booking.class);
        when(repository.findForAdmin(7L, 9L, BookingStatus.CONFIRMED)).thenReturn(List.of(booking));
        assertThat(service.listForAdmin(7L, 9L, BookingStatus.CONFIRMED)).containsExactly(booking);
        verify(repository).findForAdmin(7L, 9L, BookingStatus.CONFIRMED);
    }

    @Test void noFiltersRequestsBookingsAcrossAllUsers() {
        when(repository.findForAdmin(null, null, null)).thenReturn(List.of());
        assertThat(service.listForAdmin(null, null, null)).isEmpty();
        verify(repository).findForAdmin(null, null, null);
    }
}
