package com.example.busbooking.discovery.api;

import com.example.busbooking.core.api.read.TripSnapshot;

import java.util.List;

/** Adds catalogue details to Core trip snapshots with one batch lookup per kind, never one per trip. */
public interface TripViews {
    List<TripView> describe(List<TripSnapshot> trips);

    default TripView describe(TripSnapshot trip) {
        return describe(List.of(trip)).getFirst();
    }
}
