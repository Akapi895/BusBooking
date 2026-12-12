package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class VehicleIdentityLockedException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "VEHICLE_IDENTITY_LOCKED", "Vehicle identity cannot be changed after the vehicle has trips");

    public VehicleIdentityLockedException() { super("Vehicle identity cannot be changed after the vehicle has trips", ERROR); }
}
