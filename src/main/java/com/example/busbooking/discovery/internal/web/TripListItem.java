package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.reservation.api.read.TripStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Fields displayed on the public search card and booking form. */
record TripListItem(Long id, String origin, String destination, String vehicleType, String operatorName,
                    LocalDateTime departureTime, LocalDateTime arrivalTime, BigDecimal price,
                    int availableSeats, TripStatus status) {
    static TripListItem from(TripView trip) {
        return new TripListItem(trip.id(), trip.origin(), trip.destination(), trip.vehicleType(), trip.operatorName(),
                trip.departureTime(), trip.arrivalTime(), trip.price(), trip.availableSeats(), trip.status());
    }
}
