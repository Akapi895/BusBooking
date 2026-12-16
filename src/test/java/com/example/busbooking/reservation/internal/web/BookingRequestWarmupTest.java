package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingService;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.validation.Validator;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingRequestWarmupTest {
    @Test
    void validatesDecodedRequestAndRejectsAnInvalidWarmupSample() {
        var sample = new AtomicReference<BookingRequest>();
        var validator = Validator.forInstanceOf(BookingRequest.class, (request, errors) -> {
            sample.set(request);
            errors.rejectValue("quantity", "invalid");
        });
        var bookings = mock(BookingService.class);
        var warmup = new BookingRequestWarmup(JsonMapper.builder().build(), validator, bookings);

        assertThatThrownBy(() -> warmup.run(null)).isInstanceOf(IllegalStateException.class);
        assertThat(sample.get().quantity()).isOne();
        assertThat(sample.get().tripId()).isPositive();
        verifyNoInteractions(bookings);
    }
}
