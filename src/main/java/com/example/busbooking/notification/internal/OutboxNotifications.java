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
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;

/** Default delivery: the request is stored in the caller's transaction and sent later by the worker. */
class OutboxNotifications implements NotificationCommands {
    private static final int NOTICE_BATCH_SIZE = 128;
    private final NotificationJobs jobs;
    private final PayloadCipher cipher;
    private final Clock clock;

    /** Minimum gap between two registration notices to the same address. */
    static final Duration NOTICE_INTERVAL = Duration.ofHours(24);

    private final Counter superseded;
    private final Counter throttled;

    OutboxNotifications(NotificationJobs jobs, PayloadCipher cipher, Clock clock, MeterRegistry registry) {
        this.jobs = jobs;
        this.cipher = cipher;
        this.clock = clock;
        this.superseded = registry.counter("notification.queue.superseded");
        this.throttled = registry.counter("notification.queue.throttled", "kind", NotificationKind.REGISTRATION_NOTICE.name());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(NotificationRequest request) {
        // Anyone can trigger a notice by registering someone else's address: one per address and day, so the
        // owner's mailbox and the SMTP quota (shared with verification codes) cannot be flooded.
        if (request.kind() == NotificationKind.REGISTRATION_NOTICE
                && jobs.queuedSince(request.supersedeKey(), clock.instant().minus(NOTICE_INTERVAL))) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { throttled.increment(); }
            });
            return;
        }
        byte[] payload = encrypt(request);
        if (request.supersedeKey() != null) {
            countAfterCommit(jobs.retire(request.supersedeKey(), clock.instant()));
        }
        jobs.insert(request.kind(), request.supersedeKey(), payload, request.expiresAt(), clock.instant());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueTripCancellations(List<NotificationRequest> notices) {
        var batch = new LinkedHashMap<String, byte[]>();
        int replaced = 0;
        for (var notice : notices) {
            if (notice.kind() != NotificationKind.TRIP_CANCELLED || notice.supersedeKey() == null
                    || notice.expiresAt() != null) {
                throw new IllegalArgumentException("Expected a keyed trip cancellation notice");
            }
            batch.put(notice.supersedeKey(), encrypt(notice));
            if (batch.size() == NOTICE_BATCH_SIZE) {
                replaced += jobs.replaceTripNotices(batch, clock.instant());
                batch.clear();
            }
        }
        if (!batch.isEmpty()) replaced += jobs.replaceTripNotices(batch, clock.instant());
        countAfterCommit(replaced);
    }

    private byte[] encrypt(NotificationRequest request) {
        return cipher.encrypt(PayloadCodec.encode(request.recipient(), request.data()), associatedData(request.kind()));
    }

    private void countAfterCommit(int replaced) {
        if (replaced > 0) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { superseded.increment(replaced); }
            });
        }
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
