package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class RouteInUseException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "ROUTE_IN_USE", "Route still has scheduled or in-progress trips");

    public RouteInUseException() {
        super("Route still has scheduled or in-progress trips", ERROR);
    }
}
