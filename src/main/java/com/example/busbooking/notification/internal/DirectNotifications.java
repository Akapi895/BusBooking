package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationKind;
import com.example.busbooking.notification.api.NotificationRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Delivery without the queue (auth.email-outbox.enabled=false, used by tests and single-node demos): sends
 * right after the caller's transaction commits. A failed verification or reset email surfaces to the caller
 * as 503 so the user can ask for a new code; other kinds are best effort and only logged.
 */
class DirectNotifications implements NotificationCommands {
    private static final Logger LOG = LoggerFactory.getLogger(DirectNotifications.class);
    private final NotificationDispatcher dispatcher;

    DirectNotifications(NotificationDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Override
    public void enqueue(NotificationRequest request) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send(request);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { send(request); }
        });
    }

    private void send(NotificationRequest request) {
        try {
            dispatcher.deliver(request, null);
        } catch (EmailDeliveryException failure) {
            if (request.kind() == NotificationKind.VERIFY_EMAIL || request.kind() == NotificationKind.PASSWORD_RESET) {
                throw failure;
            }
            LOG.warn("{} could not be delivered", request);
        }
    }
}
