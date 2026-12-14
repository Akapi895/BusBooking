package com.example.busbooking.reservation.internal.web;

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
        var warmup = new BookingRequestWarmup(JsonMapper.builder().build(), validator);

        assertThatThrownBy(() -> warmup.run(null)).isInstanceOf(IllegalStateException.class);
        assertThat(sample.get().quantity()).isOne();
        assertThat(sample.get().tripId()).isPositive();
    }
}
