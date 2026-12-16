package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.SecurityAlert;

import java.time.Instant;

public interface SecurityAlertSender {
    void send(String email, SecurityAlert alert, Instant at, DeliveryAttempt attempt);
}
