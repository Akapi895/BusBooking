package com.example.busbooking.reservation.internal.inventory;

import com.example.busbooking.reservation.api.commands.TripCancellation.RefundOwed;

import java.util.List;

/** Trip changes check outstanding commitments while holding the trip lock. */
public interface SeatCommitments {
    long countTakenSeats(Long tripId);
    int cancelTripHolds(Long tripId);
    List<RefundOwed> markTripRefundPending(Long tripId);
}
