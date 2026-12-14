package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


/** A booking field the client must correct; reported like any other request validation error. */
public class InvalidBookingInputException extends BusinessException {
    private final String field;

    public InvalidBookingInputException(String field, String message) {
        super(message, ApiError.of(400, "VALIDATION_ERROR", "Request validation failed").withDetail(field, message));
        this.field = field;
    }

    public String getField() { return field; }
}
