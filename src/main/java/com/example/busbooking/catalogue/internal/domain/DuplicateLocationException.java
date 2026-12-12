package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class DuplicateLocationException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "LOCATION_ALREADY_EXISTS", "Location already exists");

    public DuplicateLocationException() {
        super("Location already exists", ERROR);
    }
}
