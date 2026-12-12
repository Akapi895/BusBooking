package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InvalidCredentialsException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(401, "UNAUTHORIZED", "Authentication is required").withHeader("WWW-Authenticate", "Bearer");

    public InvalidCredentialsException() {
        super("Invalid email or password", ERROR);
    }
}
