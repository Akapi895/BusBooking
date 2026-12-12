package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.platform.api.PayloadCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;

/** Sends queued jobs outside any business transaction. Safe on every instance (SKIP LOCKED + lease). */
class NotificationDeliveryWorker {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationDeliveryWorker.class);
    private final NotificationJobs jobs;
    private final PayloadCipher cipher;
    private final NotificationDispatcher dispatcher;
    private final Clock clock;

    NotificationDeliveryWorker(NotificationJobs jobs, PayloadCipher cipher, NotificationDispatcher dispatcher,
                               Clock clock) {
        this.jobs = jobs;
        this.cipher = cipher;
        this.dispatcher = dispatcher;
        this.clock = clock;
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelayString = "${auth.email-outbox.poll-ms:1000}")
    void dispatch() {
        for (int i = 0; i < 10; i++) {
            var next = jobs.claim(clock.instant());
            if (next.isEmpty()) return;
            var job = next.get();
            try {
                var payload = PayloadCodec.decode(cipher.decryptBytes(job.payload(),
                        OutboxNotifications.associatedData(job.kind())));
                dispatcher.deliver(new NotificationRequest(job.kind(), payload.recipient(), payload.data(), null, null));
            } catch (EmailDeliveryException | IllegalStateException failure) {
                LOG.warn("{} failed on attempt {}", job, job.attempt());
                jobs.retry(job, clock.instant());
                continue;
            }
            jobs.finish(job, clock.instant());
        }
    }

    @Scheduled(scheduler = "deliveryScheduler", fixedDelay = 60_000)
    void cleanUp() {
        jobs.cleanUp(clock.instant());
    }
}
