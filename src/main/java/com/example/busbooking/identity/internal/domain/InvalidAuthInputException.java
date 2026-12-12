package com.example.busbooking.identity.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InvalidAuthInputException extends BusinessException {
    private final String field;

    public InvalidAuthInputException(String field, String message) {
        super(message, ApiError.of(400, "VALIDATION_ERROR", "Request validation failed").withDetail(field, message));
        this.field = field;
    }

    public String getField() { return field; }
}
