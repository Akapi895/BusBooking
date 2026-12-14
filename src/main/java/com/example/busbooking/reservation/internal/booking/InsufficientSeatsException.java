package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InsufficientSeatsException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.echo(409, "INSUFFICIENT_SEATS");

    public InsufficientSeatsException(String message) {
        super(message, ERROR);
    }
}
