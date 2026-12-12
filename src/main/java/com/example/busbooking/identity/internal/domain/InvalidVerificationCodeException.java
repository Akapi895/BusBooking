package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InvalidVerificationCodeException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(400, "INVALID_VERIFICATION_CODE", "Verification code is invalid or expired");

    public InvalidVerificationCodeException() { super("Verification code is invalid or expired", ERROR); }
}
