package com.example.busbooking.catalogue.internal.domain;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.BusinessException;


public class RouteEndpointsLockedException extends BusinessException {
    private static final ApiError ERROR =
            ApiError.of(409, "ROUTE_ENDPOINTS_LOCKED", "Route endpoints cannot be changed after the route has trips");

    public RouteEndpointsLockedException() {
        super("Route endpoints cannot be changed after the route has trips", ERROR);
    }
}
