package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


public class TripConflictException extends ApiException {
    public TripConflictException(String message) {
        super(message, ApiError.echo(409, "TRIP_CONFLICT"));
    }
}
