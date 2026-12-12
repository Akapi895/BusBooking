package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class OperatorInUseException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "OPERATOR_IN_USE", "Operator still has operational vehicles or trips");

    public OperatorInUseException() {
        super("Operator still has operational vehicles or trips", ERROR);
    }
}
