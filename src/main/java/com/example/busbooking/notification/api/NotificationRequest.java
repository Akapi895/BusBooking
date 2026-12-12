package com.example.busbooking.notification.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

/**
 * One email to send. Build it with the factory for its kind; the message text belongs to Notification.
 *
 * @param supersedeKey opaque key; enqueueing a request with the same key finishes earlier undelivered ones
 * @param expiresAt    after this instant the email is no longer worth sending (null: never)
 */
public record NotificationRequest(NotificationKind kind, String recipient, Map<String, String> data,
                                  String supersedeKey, Instant expiresAt) {
    public NotificationRequest {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(recipient, "recipient");
        data = Map.copyOf(data);
    }

    public static NotificationRequest verifyEmail(long userId, String email, String code, Instant expiresAt) {
        return new NotificationRequest(NotificationKind.VERIFY_EMAIL, email,
                Map.of("code", code, "expiresAt", expiresAt.toString()), "verify-email:" + userId, expiresAt);
    }

    public static NotificationRequest passwordReset(long userId, String email, String code, Instant expiresAt) {
        return new NotificationRequest(NotificationKind.PASSWORD_RESET, email,
                Map.of("code", code, "expiresAt", expiresAt.toString()), "password-reset:" + userId, expiresAt);
    }

    public static NotificationRequest registrationNotice(String email) {
        return new NotificationRequest(NotificationKind.REGISTRATION_NOTICE, email, Map.of(), null, null);
    }

    public static NotificationRequest tripCancelled(long bookingId, String email, String passengerName,
                                                    String origin, String destination, LocalDateTime departure,
                                                    String bookingCode, BigDecimal refund) {
        return new NotificationRequest(NotificationKind.TRIP_CANCELLED, email, Map.of(
                "passengerName", passengerName, "origin", origin, "destination", destination,
                "departure", departure.toString(), "bookingCode", bookingCode, "refund", refund.toPlainString()),
                "trip-cancelled:" + bookingId, null);
    }

    @Override
    public String toString() {
        return "NotificationRequest[" + kind + ", REDACTED]";
    }
}
