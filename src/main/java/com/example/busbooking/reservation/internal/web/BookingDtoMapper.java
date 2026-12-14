package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.api.read.BookingTripViews.BookingTripSummary;
import org.springframework.stereotype.Component;

@Component
public class BookingDtoMapper {
    public BookingResponse toResponse(Booking b) {
        return new BookingResponse(b.getId(), 
                                b.getBookingCode(), 
                                b.getTripId(),
                                b.getPassengerName(), 
                                b.getPassengerPhone(), 
                                b.getQuantity(),
                                b.getUnitPrice(), 
                                b.getTotalAmount(), 
                                b.getStatus(), 
                                b.getBookedAt(),
                                b.getHoldExpiresAt());
    }
    public BookingHistoryResponse toHistoryResponse(Booking b, BookingTripSummary trip) {
        return new BookingHistoryResponse(b.getId(), 
                                        b.getBookingCode(), 
                                        b.getTripId(),
                                        b.getPassengerName(), 
                                        b.getPassengerPhone(), 
                                        b.getQuantity(),
                                        b.getTotalAmount(), 
                                        b.getStatus(), 
                                        b.getBookedAt(),
                                b.getHoldExpiresAt(), trip);
    }
}
