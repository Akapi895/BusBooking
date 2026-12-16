package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.Validator;
import tools.jackson.databind.ObjectMapper;

/** Prime the same JSON reader and validator as MVC without making a booking or logging in. */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "booking.warmup-enabled", havingValue = "true")
class BookingRequestWarmup implements ApplicationRunner {
    private final ObjectMapper json;
    private final Validator validator;
    private final BookingService bookings;

    BookingRequestWarmup(ObjectMapper json, @Qualifier("mvcValidator") Validator validator, BookingService bookings) {
        this.json = json;
        this.validator = validator;
        this.bookings = bookings;
    }

    @Override
    public void run(ApplicationArguments args) {
        var request = json.readValue("""
                {"tripId":1,"passengerName":"Warmup","passengerPhone":"0900000000","quantity":1}
                """, BookingRequest.class);
        var errors = new BeanPropertyBindingResult(request, "bookingRequest");
        validator.validate(request, errors);
        if (errors.hasErrors()) throw new IllegalStateException("Booking request warm-up failed validation");
        bookings.warmUpHold(request.passengerName(), request.passengerPhone());
        var at = LocalDateTime.of(2000, 1, 1, 0, 0);
        json.writeValueAsBytes(new BookingResponse(0L, "warmup", 0L, request.passengerName(), request.passengerPhone(),
                1, BigDecimal.ONE, BigDecimal.ONE, BookingStatus.HELD, at, at.plusMinutes(1)));
    }
}
