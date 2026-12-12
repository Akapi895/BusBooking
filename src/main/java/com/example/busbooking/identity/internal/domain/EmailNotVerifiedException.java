package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class EmailNotVerifiedException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(403, "EMAIL_NOT_VERIFIED", "Email address is not verified");

    public EmailNotVerifiedException() {
        super("Email address is not verified", ERROR);
    }
}
