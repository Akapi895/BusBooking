package com.example.busbooking.notification.internal;

import java.time.Instant;

public interface PasswordResetSender {
    void send(String email, String code, Instant expiresAt, DeliveryAttempt attempt);
}
