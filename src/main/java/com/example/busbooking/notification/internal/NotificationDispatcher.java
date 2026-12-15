package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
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
    private final SecurityAlertSender securityAlert;

    NotificationDispatcher(EmailVerificationSender verification, PasswordResetSender passwordReset,
                           TripCancellationSender tripCancellation, SecurityAlertSender securityAlert) {
        this.verification = verification;
        this.passwordReset = passwordReset;
        this.tripCancellation = tripCancellation;
        this.securityAlert = securityAlert;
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
            case SECURITY_ALERT -> securityAlert.send(request.recipient(), SecurityAlert.valueOf(data.get("alert")),
                    Instant.parse(data.get("at")), attempt);
        }
    }
}
