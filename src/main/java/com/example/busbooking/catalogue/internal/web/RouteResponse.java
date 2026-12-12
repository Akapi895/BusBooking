package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.RouteStatus;



public record RouteResponse(
        Long id,
        LocationResponse origin,
        LocationResponse destination,
        int estimatedDurationMinutes,
        RouteStatus status) {
}
