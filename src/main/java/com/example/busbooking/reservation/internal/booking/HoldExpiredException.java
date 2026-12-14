package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


public class HoldExpiredException extends ApiException {
    public HoldExpiredException() {
        super("The seat hold has expired; book again", ApiError.echo(409, "HOLD_EXPIRED"));
    }
}
