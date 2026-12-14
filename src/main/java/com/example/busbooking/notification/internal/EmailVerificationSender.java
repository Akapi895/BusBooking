package com.example.busbooking.notification.internal;

import java.time.Instant;

public interface EmailVerificationSender {
    void send(String email, String code, Instant expiresAt, DeliveryAttempt attempt);

    default void sendDuplicateNotice(String email, DeliveryAttempt attempt) {
    }
}
