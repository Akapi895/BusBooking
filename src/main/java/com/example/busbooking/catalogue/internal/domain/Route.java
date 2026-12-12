package com.example.busbooking.catalogue.internal.domain;


public record Route(
        Long id,
        Location origin,
        Location destination,
        int estimatedDurationMinutes,
        RouteStatus status) {
}
