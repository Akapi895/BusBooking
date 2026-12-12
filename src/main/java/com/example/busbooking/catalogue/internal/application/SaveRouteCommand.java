package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.internal.domain.RouteStatus;



public record SaveRouteCommand(
        Long originId,
        Long destinationId,
        Integer estimatedDurationMinutes,
        RouteStatus status) {
}
