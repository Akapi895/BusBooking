package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.math.BigDecimal;

/** Renders and sends one request with the sender for its kind. Throws EmailDeliveryException on failure. */
@Component
class NotificationDispatcher {
    private final EmailVerificationSender verification;
    private final PasswordResetSender passwordReset;
    private final TripCancellationSender tripCancellation;

    NotificationDispatcher(EmailVerificationSender verification, PasswordResetSender passwordReset,
                           TripCancellationSender tripCancellation) {
        this.verification = verification;
        this.passwordReset = passwordReset;
        this.tripCancellation = tripCancellation;
    }

    void deliver(NotificationRequest request, DeliveryAttempt attempt) {
        var data = request.data();
        switch (request.kind()) {
            case VERIFY_EMAIL -> verification.send(request.recipient(), data.get("code"),
                    Instant.parse(data.get("expiresAt")), attempt);
            case REGISTRATION_NOTICE -> verification.sendDuplicateNotice(request.recipient(), attempt);
            case PASSWORD_RESET -> passwordReset.send(request.recipient(), data.get("code"),
                    Instant.parse(data.get("expiresAt")), attempt);
            case TRIP_CANCELLED -> tripCancellation.send(request.recipient(), data.get("passengerName"),
                    data.get("origin"), data.get("destination"), LocalDateTime.parse(data.get("departure")),
                    data.get("bookingCode"), new BigDecimal(data.get("refund")), attempt);
        }
    }
}
