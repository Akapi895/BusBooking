package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class IdempotencyConflictException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.echo(409, "IDEMPOTENCY_CONFLICT");

    public IdempotencyConflictException() {
        super("This idempotency key is already associated with a different request", ERROR);
    }
}
