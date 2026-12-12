package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class VerificationRateLimitException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(429, "RATE_LIMITED", "Please wait before requesting another code").withHeader("Retry-After", "60");

    public VerificationRateLimitException() { super("Please wait 60 seconds before requesting another code", ERROR); }
}
