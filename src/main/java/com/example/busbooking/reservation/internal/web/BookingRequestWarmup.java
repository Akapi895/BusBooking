package com.example.busbooking.reservation.internal.web;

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

    BookingRequestWarmup(ObjectMapper json, @Qualifier("mvcValidator") Validator validator) {
        this.json = json;
        this.validator = validator;
    }

    @Override
    public void run(ApplicationArguments args) {
        var request = json.readValue("""
                {"tripId":1,"passengerName":"Warmup","passengerPhone":"0900000000","quantity":1}
                """, BookingRequest.class);
        var errors = new BeanPropertyBindingResult(request, "bookingRequest");
        validator.validate(request, errors);
        if (errors.hasErrors()) throw new IllegalStateException("Booking request warm-up failed validation");
    }
}
