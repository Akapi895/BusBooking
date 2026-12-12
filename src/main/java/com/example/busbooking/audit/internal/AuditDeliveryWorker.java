package com.example.busbooking.audit.internal;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ships staged events to the sink. The claim is its own short statement; the sink is called with no
 * application transaction open. Safe on every instance (SKIP LOCKED + lease); duplicates are ignored by the
 * sink, so a crash between writing and deleting only causes a harmless resend.
 * <p>
 * Delivery failures are an operations event: the first failure of an outage and the recovery are
 * staged as audit events themselves (shipped once the sink is back), and the failure counter and staging backlog
 * are exported for alerting.
 */
class AuditDeliveryWorker {
    private static final Logger LOG = LoggerFactory.getLogger(AuditDeliveryWorker.class);
    static final int BATCH = 200;
    private final AuditStaging staging;
    private final AuditSink sink;
    private final Clock clock;
    private final Counter failures;
    private final AtomicLong backlog = new AtomicLong();
    /** Per instance: each replica reports its own first failure and recovery. */
    private volatile boolean failing;

    AuditDeliveryWorker(AuditStaging staging, AuditSink sink, Clock clock, MeterRegistry meters) {
        this.staging = staging;
        this.sink = sink;
        this.clock = clock;
        this.failures = meters == null ? null : Counter.builder("audit.delivery.failures")
                .description("Failed attempts to ship staged audit events to the audit sink").register(meters);
        if (meters != null) {
            Gauge.builder("audit.staging.backlog", backlog, AtomicLong::get)
                    .description("Audit events staged but not yet shipped to the audit sink").register(meters);
        }
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelayString = "${audit.delivery.poll-ms:1000}")
    void ship() {
        try {
            deliver();
        } finally {
            backlog.set(staging.pending());
        }
    }

    private void deliver() {
        for (int round = 0; round < 10; round++) {
            var batch = staging.claim(clock.instant(), BATCH);
            if (batch.isEmpty()) return;
            try {
                sink.write(batch);
            } catch (RuntimeException failure) {
                staging.retry(batch, clock.instant());
                if (failures != null) failures.increment();
                if (!failing) {
                    failing = true;
                    staging.stageOperationsEvent("audit.delivery_failed", "FAILED", batch.size(), clock.instant());
                    LOG.error("Audit sink unavailable; {} events stay staged for retry", batch.size(), failure);
                } else {
                    LOG.warn("Audit sink still unavailable; {} events stay staged for retry", batch.size());
                }
                return;
            }
            if (failing) {
                failing = false;
                staging.stageOperationsEvent("audit.delivery_recovered", "SUCCEEDED", batch.size(), clock.instant());
                LOG.info("Audit sink available again; staged events are being shipped");
            }
            staging.delivered(batch);
            if (batch.size() < BATCH) return;
        }
    }
}
