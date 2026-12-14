package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingStatus;
import com.example.busbooking.reservation.api.read.BookingTripViews.BookingTripSummary;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BookingHistoryResponse(
        Long id, 
        String bookingCode, 
        Long tripId, 
        String passengerName,
        String passengerPhone, 
        int quantity, 
        BigDecimal totalAmount,
        BookingStatus status, 
        LocalDateTime bookedAt,
        LocalDateTime holdExpiresAt,
        BookingTripSummary trip
) {
}
