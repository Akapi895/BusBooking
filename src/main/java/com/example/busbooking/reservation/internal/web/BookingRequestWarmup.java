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
import org.springframework.core.convert.ConversionService;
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
    private final ConversionService conversions;

    BookingRequestWarmup(ObjectMapper json, @Qualifier("mvcValidator") Validator validator, BookingService bookings,
                         @Qualifier("mvcConversionService") ConversionService conversions) {
        this.json = json;
        this.validator = validator;
        this.bookings = bookings;
        this.conversions = conversions;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Resolving the Idempotency-Key header initializes Spring Data's lazy MVC converters.
        // Look up the converter only. Never bind an actual identifier to an entity here.
        conversions.canConvert(String.class, String.class);
        BookingRequest request = json.readerFor(BookingRequest.class).readValue("""
                {"tripId":1,"passengerName":"Warmup","passengerPhone":"0900000000","quantity":1}
                """);
        var errors = new BeanPropertyBindingResult(request, "bookingRequest");
        validator.validate(request, errors);
        if (errors.hasErrors()) throw new IllegalStateException("Booking request warm-up failed validation");
        bookings.warmUpHold(request.passengerName(), request.passengerPhone());
        var at = LocalDateTime.of(2000, 1, 1, 0, 0);
        json.writeValueAsBytes(new BookingResponse(0L, "warmup", 0L, request.passengerName(), request.passengerPhone(),
                1, BigDecimal.ONE, BigDecimal.ONE, BookingStatus.HELD, at, at.plusMinutes(1)));
    }
}
