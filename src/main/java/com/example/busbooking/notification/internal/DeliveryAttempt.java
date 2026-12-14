package com.example.busbooking.notification.internal;

import java.util.function.BooleanSupplier;

/** Stable message identity and a fresh check of the worker's claim on this queued message. */
public record DeliveryAttempt(String id, BooleanSupplier current) {
    boolean isCurrent() {
        return current.getAsBoolean();
    }
}
