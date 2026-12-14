package com.example.busbooking.notification.api;

import java.util.List;

/**
 * Queues emails. Delivery always happens after the caller's transaction commits, outside it, so an SMTP
 * outage never holds row locks or rolls back the business change; a rolled-back transaction sends nothing.
 */
public interface NotificationCommands {
    /** Must run inside the caller's transaction. */
    void enqueue(NotificationRequest request);

    /** One notice per refunded booking, in the transaction that cancels the trip. */
    default void enqueueTripCancellations(List<NotificationRequest> notices) {
        notices.forEach(this::enqueue);
    }

    /** Invalidate pending sends in the transaction that consumed or locked the challenge. */
    default void retireCode(NotificationKind kind, long userId) {
        // Direct delivery has no persistent job to retire.
    }
}
