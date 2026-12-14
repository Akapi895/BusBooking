package com.example.busbooking.reservation.api.commands;

import com.example.busbooking.reservation.api.read.TripSnapshot;

import java.math.BigDecimal;
import java.util.List;

/** Result of cancelling a trip: the cancelled trip and the confirmed bookings now owed a refund. */
public record TripCancellation(TripSnapshot trip, boolean newlyCancelled, List<RefundOwed> refunds) {
    public TripCancellation {
        refunds = List.copyOf(refunds);
    }

    public record RefundOwed(long bookingId, long userId, String bookingCode, String passengerName,
                             BigDecimal amount) {
        @Override public String toString() { return "Refund owed for booking " + bookingId; }
    }
}
