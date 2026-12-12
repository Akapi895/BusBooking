package com.example.busbooking.identity.internal.security.ratelimit;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


public final class AuthRateLimitUnavailableException extends ApiException {
    public AuthRateLimitUnavailableException(Throwable cause) {
        super("Auth rate limit store unavailable",
                ApiError.of(503, "SERVICE_UNAVAILABLE", "Please retry shortly").withHeader("Retry-After", "1"), cause);
    }
}
