package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.platform.api.PayloadCipher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Default delivery: the request is stored in the caller's transaction and sent later by the worker. */
class OutboxNotifications implements NotificationCommands {
    private final NotificationJobs jobs;
    private final PayloadCipher cipher;
    private final Clock clock;

    OutboxNotifications(NotificationJobs jobs, PayloadCipher cipher, Clock clock) {
        this.jobs = jobs;
        this.cipher = cipher;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(NotificationRequest request) {
        byte[] payload = cipher.encrypt(PayloadCodec.encode(request.recipient(), request.data()),
                associatedData(request.kind()));
        jobs.insert(request.kind(), request.supersedeKey(), payload, request.expiresAt(), clock.instant());
    }

    static String associatedData(Enum<?> kind) {
        return "notification:" + kind.name();
    }
}
