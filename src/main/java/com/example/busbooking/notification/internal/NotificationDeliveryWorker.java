package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.NotificationKind;
import com.example.busbooking.platform.api.PayloadCipher;
import com.example.busbooking.platform.api.JobMonitor;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Sends queued jobs outside any business transaction. Safe on every instance (SKIP LOCKED + lease). */
class NotificationDeliveryWorker implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationDeliveryWorker.class);
    private final NotificationJobs jobs;
    private final PayloadCipher cipher;
    private final NotificationDispatcher dispatcher;
    private final Clock clock;
    private final NotificationMetrics metrics;
    private final JobMonitor monitor;
    private final ThreadPoolExecutor pool;
    private final int batchSize;
    private int turn;
    private int remaining;

    NotificationDeliveryWorker(NotificationJobs jobs, PayloadCipher cipher, NotificationDispatcher dispatcher,
                               Clock clock, MeterRegistry registry, int concurrency, int batchSize, long pollMs) {
        if (concurrency < 1 || concurrency > 32 || batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException("Email outbox requires concurrency 1..32 and batch size 1..1000");
        }
        this.jobs = jobs;
        this.cipher = cipher;
        this.dispatcher = dispatcher;
        this.clock = clock;
        this.batchSize = batchSize;
        this.metrics = new NotificationMetrics(registry);
        this.monitor = new JobMonitor(registry, "mail_delivery", pollMs);
        int lanes = Math.min(concurrency, batchSize);
        this.pool = new ThreadPoolExecutor(lanes, lanes, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(lanes), Thread.ofPlatform().name("smtp-send-", 1).factory());
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelayString = "${auth.email-outbox.poll-ms}",
            initialDelayString = "${auth.email-outbox.poll-ms}")
    void dispatch() {
        monitor.run(this::runBatch);
    }

    private void runBatch() {
        // Fixed delay starts after the batch. No job spends its lease waiting in the executor queue.
        remaining = batchSize;
        var lanes = new CompletableFuture<?>[pool.getCorePoolSize()];
        for (int i = 0; i < lanes.length; i++) {
            lanes[i] = CompletableFuture.runAsync(this::drain, pool);
        }
        CompletableFuture.allOf(lanes).join();
    }

    // Serialize only the local claim. An empty queue costs one query per poll regardless of pool size.
    private synchronized Optional<NotificationJobs.Job> claimNext() {
        if (remaining == 0 || pool.isShutdown()) return Optional.empty();
        var job = jobs.claim(clock.instant(), turn != 3);
        if (job.isPresent()) {
            remaining--;
            turn = (turn + 1) % 4;
        } else {
            remaining = 0;
        }
        return job;
    }

    private void drain() {
        while (true) {
            var next = claimNext();
            if (next.isEmpty()) return;
            deliver(next.get());
        }
    }

    void deliver(NotificationJobs.Job job) {
        if (job.attempt() > 1) metrics.retried(job.kind());
        if (job.recovered()) {
            LOG.warn("NOTIFICATION_LEASE_RECOVERED jobId={} deliveryId={} attempt={}",
                    job.id(), job.deliveryId(), job.attempt());
            // A lost lease might mean SMTP accepted the previous attempt. Limit blind resends.
            if (job.kind() == NotificationKind.TRIP_CANCELLED && job.attempt() > 2) {
                jobs.requireReview(job, clock.instant(), "delivery_uncertain");
                return;
            }
        }
        try {
            var payload = PayloadCodec.decode(cipher.decryptBytes(job.payload(),
                    OutboxNotifications.associatedData(job.kind())));
            var request = new NotificationRequest(job.kind(), payload.recipient(), payload.data(), null, null);
            var attempt = new DeliveryAttempt(job.deliveryId(), () -> jobs.readyToSend(job, clock.instant()));
            if (!attempt.isCurrent()) return;
            dispatcher.deliver(request, attempt);
        } catch (EmailDeliveryException.ObsoleteCode skipped) {
            // The code was withdrawn or the claim expired during SMTP. Never acknowledge or retry it here.
            return;
        } catch (EmailDeliveryException | IllegalStateException failure) {
            if (job.kind() == NotificationKind.TRIP_CANCELLED
                    && failure instanceof EmailDeliveryException delivery && delivery.acceptanceUncertain()) {
                jobs.requireReview(job, clock.instant(), "smtp_ack_unknown");
                return;
            }
            LOG.warn("{} failed on attempt {}", job, job.attempt());
            jobs.retry(job, clock.instant()).ifPresent(metrics::retired);
            return;
        }
        var handedOff = clock.instant();
        // Once SMTP accepts a message only retry the idempotent database acknowledgement.
        for (int attempt = 1; ; attempt++) {
            try {
                jobs.finish(job, handedOff);
                break;
            } catch (DataAccessException failure) {
                LOG.warn("NOTIFICATION_ACK_FAILED jobId={} deliveryId={} attempt={}", job.id(), job.deliveryId(), attempt);
                if (attempt == 3) throw failure;
            }
        }
        metrics.delivered(job, handedOff);
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelay = 15_000)
    void sampleBacklog() {
        metrics.update(jobs.backlog(clock.instant()));
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelay = 60_000)
    void cleanUp() {
        jobs.cleanUp(clock.instant()).forEach(metrics::retired);
    }

    @Override
    public void close() {
        pool.close();
    }
}
