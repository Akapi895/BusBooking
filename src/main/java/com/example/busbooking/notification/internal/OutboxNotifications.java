package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.NotificationKind;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.example.busbooking.platform.api.PayloadCipher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Default delivery: the request is stored in the caller's transaction and sent later by the worker. */
class OutboxNotifications implements NotificationCommands {
    private final NotificationJobs jobs;
    private final PayloadCipher cipher;
    private final Clock clock;

    private final Counter superseded;

    OutboxNotifications(NotificationJobs jobs, PayloadCipher cipher, Clock clock, MeterRegistry registry) {
        this.jobs = jobs;
        this.cipher = cipher;
        this.clock = clock;
        this.superseded = registry.counter("notification.queue.superseded");
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(NotificationRequest request) {
        byte[] payload = cipher.encrypt(PayloadCodec.encode(request.recipient(), request.data()),
                associatedData(request.kind()));
        if (request.supersedeKey() != null) {
            int replaced = jobs.retire(request.supersedeKey(), clock.instant());
            if (replaced > 0) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { superseded.increment(replaced); }
                });
            }
        }
        jobs.insert(request.kind(), request.supersedeKey(), payload, request.expiresAt(), clock.instant());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void retireCode(NotificationKind kind, long userId) {
        jobs.retire(NotificationRequest.codeKey(kind, userId), clock.instant());
    }

    static String associatedData(Enum<?> kind) {
        return "notification:" + kind.name();
    }
}
