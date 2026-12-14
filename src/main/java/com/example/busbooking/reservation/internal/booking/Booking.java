package com.example.busbooking.reservation.internal.booking;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class Booking {
    private final Long id;
    private final String bookingCode;
    private final Long userId;
    private final Long tripId;
    private final String passengerName;
    private final String passengerPhone;
    private final int quantity;
    private final BigDecimal unitPrice;
    private final BigDecimal totalAmount;
    private final BookingStatus status;
    private final LocalDateTime bookedAt;
    private final LocalDateTime holdExpiresAt;
    private final int cancellationNoticeMinutes;

    public Booking(Long id, String bookingCode, Long userId, Long tripId,
                   String passengerName, String passengerPhone, int quantity,
                   BigDecimal unitPrice, BigDecimal totalAmount,
                   BookingStatus status, LocalDateTime bookedAt, LocalDateTime holdExpiresAt,
                   int cancellationNoticeMinutes) {
        this.id = id;
        this.bookingCode = bookingCode;
        this.userId = userId;
        this.tripId = tripId;
        this.passengerName = passengerName;
        this.passengerPhone = passengerPhone;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.totalAmount = totalAmount;
        this.status = status;
        this.bookedAt = bookedAt;
        this.holdExpiresAt = holdExpiresAt;
        this.cancellationNoticeMinutes = cancellationNoticeMinutes;
    }

    public Booking withId(long generatedId) {
        return new Booking(generatedId, bookingCode, userId, tripId, passengerName, passengerPhone, quantity,
                unitPrice, totalAmount, status, bookedAt, holdExpiresAt, cancellationNoticeMinutes);
    }

    public Long getId() { return id; }
    public String getBookingCode() { return bookingCode; }
    public Long getUserId() { return userId; }
    public Long getTripId() { return tripId; }
    public String getPassengerName() { return passengerName; }
    public String getPassengerPhone() { return passengerPhone; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BookingStatus getStatus() { return status; }
    public LocalDateTime getBookedAt() { return bookedAt; }
    public int getCancellationNoticeMinutes() { return cancellationNoticeMinutes; }
    /** When an unconfirmed hold lapses; null once the booking leaves HELD. */
    public LocalDateTime getHoldExpiresAt() { return holdExpiresAt; }
}
