package com.example.busbooking.identity.internal.security.ratelimit;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;

public class LoginThrottledException extends ApiException {
    public LoginThrottledException(long retryAfterSeconds) {
        super("Too many login attempts for this account",
                ApiError.of(429, "RATE_LIMITED", "Too many requests; please try again later")
                        .withHeader("Retry-After", Long.toString(retryAfterSeconds)));
    }
}
