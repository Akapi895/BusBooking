package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class InactiveOperatorException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "OPERATOR_INACTIVE", "Operator must be active for this vehicle state");

    public InactiveOperatorException() { super("Operator must be active for this vehicle state", ERROR); }
}
