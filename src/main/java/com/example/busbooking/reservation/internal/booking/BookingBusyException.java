package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


/** Too many bookings are in flight; the client retries with the same idempotency key. */
public class BookingBusyException extends ApiException {
    public BookingBusyException() {
        super(null, ApiError.of(503, "SERVICE_UNAVAILABLE", "Please retry shortly").withHeader("Retry-After", "1"));
    }
}
