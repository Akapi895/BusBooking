package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class DuplicateVehicleException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "VEHICLE_ALREADY_EXISTS", "Vehicle license plate already exists");

    public DuplicateVehicleException() { super("Vehicle license plate already exists", ERROR); }
}
