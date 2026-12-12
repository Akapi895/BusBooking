package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class TotpRequiredException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(403, "TOTP_REQUIRED", "Two-factor authentication code is required");

    public TotpRequiredException() {
        super("Two-factor authentication code is required", ERROR);
    }
}
