package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class DuplicateOperatorException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "OPERATOR_ALREADY_EXISTS", "Operator name or email already exists");

    public DuplicateOperatorException() {
        super("Operator name or email already exists", ERROR);
    }
}
