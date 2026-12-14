package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.internal.booking.Booking;
import org.springframework.stereotype.Component;

@Component
public class BookingPersistenceMapper {
    public Booking toDomain(BookingEntity entity) {
        return entity == null ? null : new Booking(entity.getId(), entity.getBookingCode(),
                entity.getUserId(), entity.getTripId(), entity.getPassengerName(),
                entity.getPassengerPhone(), entity.getQuantity(), entity.getUnitPrice(),
                entity.getTotalAmount(), entity.getStatus(), entity.getBookedAt(), entity.getHoldExpiresAt(),
                entity.getCancellationNoticeMinutes());
    }
}
