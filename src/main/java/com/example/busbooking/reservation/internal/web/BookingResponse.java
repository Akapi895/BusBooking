package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BookingResponse(
        Long id, 
        String bookingCode, 
        Long tripId, 
        String passengerName,
        String passengerPhone, 
        int quantity, 
        BigDecimal unitPrice,
        BigDecimal totalAmount, 
        BookingStatus status, 
        LocalDateTime bookedAt,
        LocalDateTime holdExpiresAt) {
}
