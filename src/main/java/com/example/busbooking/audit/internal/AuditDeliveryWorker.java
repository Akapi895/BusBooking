package com.example.busbooking.audit.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;

/**
 * Ships staged events to the sink. The claim is its own short statement; the sink is called with no
 * application transaction open. Safe on every instance (SKIP LOCKED + lease); duplicates are ignored by the
 * sink, so a crash between writing and deleting only causes a harmless resend.
 */
class AuditDeliveryWorker {
    private static final Logger LOG = LoggerFactory.getLogger(AuditDeliveryWorker.class);
    static final int BATCH = 200;
    private final AuditStaging staging;
    private final AuditSink sink;
    private final Clock clock;

    AuditDeliveryWorker(AuditStaging staging, AuditSink sink, Clock clock) {
        this.staging = staging;
        this.sink = sink;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${audit.delivery.poll-ms:1000}")
    void ship() {
        for (int round = 0; round < 10; round++) {
            var batch = staging.claim(clock.instant(), BATCH);
            if (batch.isEmpty()) return;
            try {
                sink.write(batch);
            } catch (RuntimeException failure) {
                LOG.warn("Audit sink unavailable; {} events stay staged for retry", batch.size());
                staging.retry(batch, clock.instant());
                return;
            }
            staging.delivered(batch);
            if (batch.size() < BATCH) return;
        }
    }
}
