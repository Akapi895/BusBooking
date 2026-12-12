package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InvalidOperatorInputException extends BusinessException {
    private final String field;

    public InvalidOperatorInputException(String field, String message) {
        super(message, ApiError.of(400, "VALIDATION_ERROR", "Request validation failed").withDetail(field, message));
        this.field = field;
    }

    public String getField() { return field; }
}
