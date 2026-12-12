package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class DuplicateEmailException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "EMAIL_ALREADY_EXISTS", "Email is already registered");

    public DuplicateEmailException() {
        super("Email is already registered", ERROR);
    }
}
