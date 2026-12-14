package com.example.busbooking.notification.internal;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface TripCancellationSender {
    void send(String email, String passengerName, String origin, String destination, LocalDateTime departure,
              String bookingCode, BigDecimal refund, DeliveryAttempt attempt);
}
