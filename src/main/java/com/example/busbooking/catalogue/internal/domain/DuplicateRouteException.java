package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class DuplicateRouteException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "ROUTE_ALREADY_EXISTS", "Route already exists");

    public DuplicateRouteException() {
        super("Route already exists", ERROR);
    }
}
