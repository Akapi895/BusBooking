package com.example.busbooking.catalogue.api.read;

public record RouteSummary(
        String origin,
        String destination,
        int estimatedDurationMinutes
) {
}
