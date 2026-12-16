package com.example.busbooking.notification.internal;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.application.PasswordResetService;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.application.UserService;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
import com.example.busbooking.platform.api.PayloadCipher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The queued delivery mode: jobs are written in the caller's transaction and sent later by the worker. */
@SpringBootTest(properties = {
        "auth.email-outbox.enabled=true",
        "auth.email-outbox.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU=",
        "auth.email-outbox.poll-ms=86400000"
})
@ActiveProfiles("test")
class NotificationQueueIntegrationTest {
    @Autowired AuthService auth;
    @Autowired EmailVerificationService verification;
    @Autowired PasswordResetService passwordReset;
    @Autowired NotificationCommands notifications;
    @Autowired NotificationDeliveryWorker worker;
    @Autowired NotificationDispatcher dispatcher;
    @Autowired MeterRegistry metrics;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean EmailVerificationSender sender;
    @MockitoBean TripCancellationSender cancellationSender;
    @MockitoBean PasswordResetSender resetSender;
    @MockitoBean SecurityAlertSender alertSender;
    @Autowired UserService userService;

    // Rows are moved into the past with the database clock but claimed with the JVM clock. The two can differ by
    // more than a second (Docker Desktop's VM drifts), so "past" means an hour ago, not a second ago.
    final String email = UUID.randomUUID() + "@queue.example";

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM users WHERE email = ?", email);
        jdbc.update("DELETE FROM notification_jobs");
    }

    private long register() {
        return auth.register(new RegisterCommand("Queue Test", email, "ExamplePass123!", "0901234567"))
                .orElseThrow().id();
    }

    private int pending() {
        return jdbc.queryForObject("SELECT count(*) FROM notification_jobs WHERE finished_at IS NULL", Integer.class);
    }

    private NotificationDeliveryWorker newWorker(int concurrency, int batch) {
        return newWorker(new NotificationJobs(jdbc), concurrency, batch);
    }

    private NotificationDeliveryWorker newWorker(NotificationJobs jobs, int concurrency, int batch) {
        return newWorker(jobs, concurrency, batch, dispatcher);
    }

    private NotificationDeliveryWorker newWorker(NotificationJobs jobs, int concurrency, int batch,
                                                 NotificationDispatcher delivery) {
        return new NotificationDeliveryWorker(jobs,
                new PayloadCipher("YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU="), delivery,
                Clock.systemUTC(), new SimpleMeterRegistry(), concurrency, batch, 1000);
    }

    @Test
    void urgentCodesPassOlderNoticesButEveryFourthSlotServesNormalMailAcrossPolls() {
        var expiry = Instant.now().plusSeconds(600);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            notifications.enqueue(NotificationRequest.registrationNotice(email));
            notifications.enqueue(NotificationRequest.passwordReset(1, email, "123456", expiry));
            for (int i = 1; i <= 4; i++) {
                notifications.enqueue(NotificationRequest.verifyEmail(i, email, "654321", expiry));
            }
        });
        try (var single = newWorker(1, 2)) {
            single.dispatch();
            verify(resetSender).send(eq(email), eq("123456"), any(), any());
            verify(sender).send(eq(email), eq("654321"), any(), any());
            verify(sender, never()).sendDuplicateNotice(anyString(), any(DeliveryAttempt.class));
            assertThat(pending()).isEqualTo(4);
            single.dispatch();
            verify(sender).sendDuplicateNotice(eq(email), any(DeliveryAttempt.class));
            assertThat(pending()).isEqualTo(2);
        }
    }

    @Test
    void parallelSendersOnlyClaimWhenFreeAndRespectBatchLimit() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            // Distinct addresses: one address gets at most one notice a day.
            for (int i = 0; i < 12; i++) notifications.enqueue(NotificationRequest.registrationNotice(i + email));
        });
        var firstPair = new CountDownLatch(2);
        var active = new AtomicInteger();
        var maxActive = new AtomicInteger();
        doAnswer(call -> {
            maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                firstPair.countDown();
                assertThat(firstPair.await(5, TimeUnit.SECONDS)).isTrue();
            } finally {
                active.decrementAndGet();
            }
            return null;
        }).when(sender).sendDuplicateNotice(anyString(), any(DeliveryAttempt.class));
        try (var parallel = newWorker(2, 10)) {
            parallel.dispatch();
        }
        assertThat(maxActive.get()).isEqualTo(2);
        assertThat(pending()).isEqualTo(2);
        verify(sender, times(10)).sendDuplicateNotice(anyString(), any(DeliveryAttempt.class));
        assertThat(jdbc.queryForObject("SELECT max(attempts) FROM notification_jobs", Integer.class)).isOne();
    }

    /** IAM-08: registering someone else's address repeatedly queues one notice per address and day. */
    @Test
    void registrationNoticeIsQueuedAtMostOncePerAddressAndDay() {
        var tx = new TransactionTemplate(transactions);
        for (int i = 0; i < 3; i++) {
            tx.executeWithoutResult(ignored -> notifications.enqueue(NotificationRequest.registrationNotice(email)));
        }
        assertThat(notices()).isOne();
        assertThat(jdbc.queryForObject("SELECT supersede_key FROM notification_jobs", String.class))
                .startsWith("registration-notice:").doesNotContain(email);

        // A delivered notice still counts for the rest of the day.
        worker.dispatch();
        verify(sender).sendDuplicateNotice(eq(email), any(DeliveryAttempt.class));
        tx.executeWithoutResult(ignored -> notifications.enqueue(NotificationRequest.registrationNotice(email)));
        assertThat(notices()).isOne();

        // Other addresses are not affected, and a day later the same address can be told again.
        tx.executeWithoutResult(ignored -> notifications.enqueue(NotificationRequest.registrationNotice("other." + email)));
        jdbc.update("UPDATE notification_jobs SET created_at = created_at - interval '25 hours'");
        tx.executeWithoutResult(ignored -> notifications.enqueue(NotificationRequest.registrationNotice(email)));
        assertThat(notices()).isEqualTo(3);
    }

    private int notices() {
        return jdbc.queryForObject("SELECT count(*) FROM notification_jobs WHERE kind = 'REGISTRATION_NOTICE'",
                Integer.class);
    }

    @Test
    void twoInstancesDrainOneBacklogWithoutDuplicateClaims() throws Exception {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            for (int i = 0; i < 40; i++) notifications.enqueue(NotificationRequest.registrationNotice(i + email));
        });
        try (var first = newWorker(2, 20); var second = newWorker(2, 20);
             var instances = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var other = instances.submit(first::dispatch);
            instances.submit(second::dispatch).get(15, TimeUnit.SECONDS);
            other.get(15, TimeUnit.SECONDS);
        }
        assertThat(pending()).isZero();
        for (int i = 0; i < 40; i++) verify(sender).sendDuplicateNotice(eq(i + email), any(DeliveryAttempt.class));
    }

    private NotificationRequest cancellation(int bookingId) {
        return NotificationRequest.tripCancelled(bookingId, email, "Rider", "A", "B",
                java.time.LocalDateTime.of(2032, 1, 1, 10, 0), "BK-" + bookingId, java.math.BigDecimal.TEN);
    }

    @Test
    void batchReplacesOnlyMatchingJobsAndDeliversEachEncryptedNotice() {
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> notifications.enqueue(cancellation(1)));
        var superseded = metrics.counter("notification.queue.superseded");
        double before = superseded.count();
        tx.executeWithoutResult(status -> {
            notifications.enqueueTripCancellations(List.of(cancellation(1), cancellation(2)));
            assertThat(superseded.count()).isEqualTo(before);
        });
        assertThat(superseded.count()).isEqualTo(before + 1);
        assertThat(pending()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM notification_jobs
                 WHERE finished_at IS NOT NULL AND octet_length(payload) = 0
                """, Integer.class)).isEqualTo(1);
        try (var delivery = newWorker(1, 2)) {
            delivery.dispatch();
        }
        for (int id : List.of(1, 2)) {
            verify(cancellationSender).send(eq(email), eq("Rider"), eq("A"), eq("B"), any(),
                    eq("BK-" + id), eq(java.math.BigDecimal.TEN), any());
        }
        assertThat(pending()).isZero();
    }

    @Test
    void cancellationChunksShareOneTransactionAndRollBackReplacements() {
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> notifications.enqueue(cancellation(1)));
        var batch = new ArrayList<NotificationRequest>();
        for (int i = 1; i <= 129; i++) batch.add(cancellation(i));
        var superseded = metrics.counter("notification.queue.superseded");
        double before = superseded.count();
        tx.executeWithoutResult(status -> {
            notifications.enqueueTripCancellations(batch);
            assertThat(pending()).isEqualTo(129);
            status.setRollbackOnly();
        });
        assertThat(superseded.count()).isEqualTo(before);
        assertThat(pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_jobs", Integer.class)).isEqualTo(1);
    }

    @Test
    void verificationDoesNotWaitBehindAThousandTripNotices() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            var notice = NotificationRequest.tripCancelled(42, email, "Rider", "A", "B",
                    java.time.LocalDateTime.of(2026, 12, 14, 10, 0), "BK-42", java.math.BigDecimal.TEN);
            notifications.enqueue(notice);
            jdbc.update("""
                    INSERT INTO notification_jobs(kind, payload, created_at, next_attempt_at)
                    SELECT kind, payload, created_at, next_attempt_at
                    FROM notification_jobs CROSS JOIN generate_series(1,999) WHERE kind = 'TRIP_CANCELLED'
                    """);
            notifications.enqueue(NotificationRequest.verifyEmail(1, email, "123456", Instant.now().plusSeconds(600)));
        });
        try (var single = newWorker(1, 1)) {
            single.dispatch();
        }
        verify(sender).send(eq(email), eq("123456"), any(), any());
        verifyNoInteractions(cancellationSender);
        assertThat(pending()).isEqualTo(1000);
    }

    @Test
    void backlogIncludesDeferredWorkAndResetsAfterSuccessfulRetry() {
        new TransactionTemplate(transactions).executeWithoutResult(tx ->
                notifications.enqueue(NotificationRequest.registrationNotice(email)));
        jdbc.update("UPDATE notification_jobs SET created_at = created_at - interval '2 minutes'");
        doThrow(new EmailDeliveryException()).doNothing().when(sender).sendDuplicateNotice(eq(email), any(DeliveryAttempt.class));
        worker.dispatch();
        worker.sampleBacklog();
        var depth = metrics.get("notification.queue.pending").tag("kind", "REGISTRATION_NOTICE").gauge();
        var age = metrics.get("notification.queue.oldest").tag("kind", "REGISTRATION_NOTICE").gauge();
        assertThat(depth.value()).isEqualTo(1);
        assertThat(age.value()).isGreaterThanOrEqualTo(120);
        jdbc.update("UPDATE notification_jobs SET next_attempt_at = created_at");
        worker.dispatch();
        worker.sampleBacklog();
        assertThat(depth.value()).isZero();
        assertThat(age.value()).isZero();
        assertThat(metrics.get("notification.delivery.retries").tag("kind", "REGISTRATION_NOTICE")
                .counter().count()).isPositive();
        assertThat(metrics.get("notification.delivery.latency").tag("kind", "REGISTRATION_NOTICE")
                .timer().max(TimeUnit.SECONDS)).isGreaterThanOrEqualTo(120);
    }

    @Test
    void registrationQueuesAnEncryptedJobThatTheWorkerDelivers() {
        register();
        verifyNoInteractions(sender);
        byte[] payload = jdbc.queryForObject("SELECT payload FROM notification_jobs WHERE finished_at IS NULL",
                byte[].class);
        assertThat(new String(payload, StandardCharsets.ISO_8859_1)).doesNotContain(email);

        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; }).when(sender).send(eq(email), anyString(), any(), any());
        worker.dispatch();

        assertThat(code.get()).matches("[0-9]{8}");
        assertThat(pending()).isZero();
        verification.verify(new VerifyEmailCommand(email, code.get(), "ExamplePass123!"));
        assertThat(jdbc.queryForObject("SELECT email_verified FROM users WHERE email = ?", Boolean.class, email)).isTrue();
    }

    @Test
    void resendSupersedesTheUndeliveredCode() {
        long userId = register();
        var claimed = new NotificationJobs(jdbc).claim(Instant.now(), true).orElseThrow();
        var replaced = metrics.get("notification.queue.superseded").counter();
        double before = replaced.count();
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - interval '61 seconds' WHERE user_id = ?", userId);
        verification.resend(email);
        worker.deliver(claimed);
        verifyNoInteractions(sender);
        assertThat(replaced.count()).isEqualTo(before + 1);
        assertThat(pending()).isEqualTo(1);

        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; }).when(sender).send(eq(email), anyString(), any(), any());
        worker.dispatch();
        verify(sender, times(1)).send(eq(email), anyString(), any(), any());
        verification.verify(new VerifyEmailCommand(email, code.get(), "ExamplePass123!"));
    }

    @ParameterizedTest(name = "replaced during SMTP handshake, password reset = {0}")
    @ValueSource(booleans = {false, true})
    void aReplacementCommittedBeforeDataPreventsTheOldBodyFromBeingWritten(boolean reset) throws Exception {
        var expiry = Instant.now().plusSeconds(600);
        var tx = new TransactionTemplate(transactions);
        java.util.function.Consumer<String> issue = code -> tx.executeWithoutResult(ignored ->
                notifications.enqueue(reset ? NotificationRequest.passwordReset(1, email, code, expiry)
                        : NotificationRequest.verifyEmail(1, email, code, expiry)));
        issue.accept("111111");
        var jobs = spy(new NotificationJobs(jdbc));
        var first = jobs.claim(Instant.now(), true).orElseThrow();
        boolean received = SmtpTestRelay.receivedContent(null, () -> issue.accept("222222"), smtp -> {
            var delivery = new NotificationDispatcher(new SmtpEmailVerificationSender(smtp, "test@example.com"),
                    new SmtpPasswordResetSender(smtp, "test@example.com"), cancellationSender,
                    new SmtpSecurityAlertSender(smtp, "test@example.com"));
            try (var sending = newWorker(jobs, 1, 1, delivery)) {
                sending.deliver(first);
            }
        });
        assertThat(received).isFalse();
        verify(jobs, never()).finish(any(), any());
        verify(jobs, never()).retry(any(), any());
        assertThat(pending()).isOne();
        worker.dispatch();
        if (reset) verify(resetSender).send(eq(email), eq("222222"), any(), any());
        else verify(sender).send(eq(email), eq("222222"), any(), any());
        assertThat(pending()).isZero();
    }

    @Test
    void codesNearExpiryAreNotSentEvenIfTheLeaseIsStillValid() {
        var expiry = Instant.now().plusSeconds(20);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            notifications.enqueue(NotificationRequest.verifyEmail(1, email, "123456", expiry));
            notifications.enqueue(NotificationRequest.passwordReset(1, email, "123456", expiry));
        });
        worker.dispatch();
        verifyNoInteractions(sender, resetSender);
        new NotificationJobs(jdbc).cleanUp(expiry.plusSeconds(61));
        assertThat(pending()).isZero();
    }

    @Test
    void missingSmtpReplyStopsAutomaticRetriesButKeepsTheNoticeForReconciliation() {
        var request = NotificationRequest.tripCancelled(42, email, "Rider", "A", "B",
                java.time.LocalDateTime.of(2026, 12, 14, 10, 0), "BK-42", java.math.BigDecimal.TEN);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> notifications.enqueue(request));
        doThrow(new EmailDeliveryException(true)).when(cancellationSender)
                .send(eq(email), anyString(), anyString(), anyString(), any(), anyString(), any(), any(DeliveryAttempt.class));
        worker.dispatch();
        var jobs = new NotificationJobs(jdbc);
        assertThat(jobs.claim(Instant.now().plusSeconds(3600), false)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT failed_at IS NOT NULL AND lease_until IS NULL AND octet_length(payload) > 0
                  FROM notification_jobs WHERE supersede_key = ?
                """, Boolean.class, request.supersedeKey())).isTrue();
    }

    @Test
    void expiredPasswordResetCodeIsDroppedEvenIfAlreadyClaimed() {
        var request = NotificationRequest.passwordReset(1L, email, "123456", Instant.now().plusSeconds(600));
        new TransactionTemplate(transactions).executeWithoutResult(tx -> notifications.enqueue(request));
        var claimed = new NotificationJobs(jdbc).claim(Instant.now(), true).orElseThrow();
        jdbc.update("UPDATE notification_jobs SET expires_at = now() - interval '1 hour'");
        worker.deliver(claimed);
        verifyNoInteractions(resetSender);
        jdbc.update("UPDATE notification_jobs SET lease_until = now() - interval '1 hour'");
        worker.cleanUp();
        assertThat(pending()).isZero();
        assertThat(metrics.get("notification.queue.expired").counter().count()).isPositive();
    }

    @Test
    void lockingAPasswordResetCodeAlsoCancelsTheClaimedMessage() {
        long userId = register();
        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; })
                .when(sender).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
        worker.dispatch();
        verification.verify(new VerifyEmailCommand(email, code.get(), "ExamplePass123!"));
        passwordReset.request(email);
        var claimed = new NotificationJobs(jdbc).claim(Instant.now(), true).orElseThrow();
        jdbc.update("UPDATE password_resets SET failed_attempts = ?, code_hash = ? WHERE user_id = ?",
                EmailVerificationService.MAX_ATTEMPTS - 1, "0".repeat(64), userId);
        assertThatThrownBy(() -> passwordReset.reset(email, "00000000", "ExamplePass456!"))
                .isInstanceOf(InvalidVerificationCodeException.class);
        worker.deliver(claimed);
        verifyNoInteractions(resetSender);
        assertThat(pending()).isZero();
    }

    @Test
    void aConsumedCodeIsNotSentAgainAfterLossOfTheAcknowledgement() {
        register();
        var jobs = new NotificationJobs(jdbc);
        var claimed = jobs.claim(Instant.now(), true).orElseThrow();
        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; })
                .when(sender).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
        var interrupted = spy(jobs);
        doThrow(new org.springframework.dao.TransientDataAccessResourceException("database unreachable"))
                .when(interrupted).finish(any(), any());
        try (var first = newWorker(interrupted, 1, 1)) {
            assertThatThrownBy(() -> first.deliver(claimed)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        verification.verify(new VerifyEmailCommand(email, code.get(), "ExamplePass123!"));
        assertThat(pending()).isZero();
        worker.deliver(claimed);
        verify(interrupted, times(3)).finish(any(), any());
        verify(sender, times(1)).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
    }

    @Test
    void aTransientAckFailureOnlyRetriesTheDatabase() {
        register();
        var jobs = spy(new NotificationJobs(jdbc));
        doThrow(new org.springframework.dao.TransientDataAccessResourceException("transient failure"))
                .doCallRealMethod().when(jobs).finish(any(), any());
        try (var first = newWorker(jobs, 1, 1)) {
            first.dispatch();
        }
        verify(jobs, times(2)).finish(any(), any());
        verify(sender).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
        assertThat(pending()).isZero();
    }

    @Test
    void twoLostTripAcknowledgementsRequireReviewAndKeepOneDeliveryId() {
        var request = NotificationRequest.tripCancelled(42, email, "Rider", "A", "B",
                java.time.LocalDateTime.of(2026, 12, 14, 10, 0), "BK-42", java.math.BigDecimal.TEN);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> notifications.enqueue(request));
        var jobs = spy(new NotificationJobs(jdbc));
        doThrow(new IllegalStateException("process stopped after SMTP accepted")).when(jobs).finish(any(), any());
        var first = jobs.claim(Instant.now(), true).orElseThrow();
        try (var interrupted = newWorker(jobs, 1, 1)) {
            assertThatThrownBy(() -> interrupted.deliver(first)).isInstanceOf(IllegalStateException.class);
            jdbc.update("UPDATE notification_jobs SET lease_until = now() - interval '1 hour'");
            var second = jobs.claim(Instant.now(), true).orElseThrow();
            assertThat(second.deliveryId()).isEqualTo(first.deliveryId());
            worker.deliver(first); // stale attempt cannot send
            assertThatThrownBy(() -> interrupted.deliver(second)).isInstanceOf(IllegalStateException.class);
        }
        jdbc.update("UPDATE notification_jobs SET lease_until = now() - interval '1 hour'");
        worker.dispatch();
        worker.dispatch();
        verify(cancellationSender, times(2)).send(eq(email), anyString(), anyString(), anyString(),
                any(), anyString(), any(), argThat(attempt -> first.deliveryId().equals(attempt.id())));
        verifyNoMoreInteractions(cancellationSender);
        assertThat(jdbc.queryForObject("""
                SELECT failed_at IS NOT NULL AND lease_until IS NULL AND octet_length(payload) > 0
                  FROM notification_jobs WHERE id = ?
                """, Boolean.class, first.id())).isTrue();
    }

    @Test
    void failedDeliveryStaysQueuedWithBackoff() {
        register();
        doThrow(new EmailDeliveryException()).when(sender).send(anyString(), anyString(), any(), any());
        worker.dispatch();
        assertThat(pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT attempts = 1 AND lease_until IS NULL AND next_attempt_at > now()
                  FROM notification_jobs WHERE finished_at IS NULL
                """, Boolean.class)).isTrue();
    }

    @Test
    void lastFailedDeliveryCountsOnceAndCannotBeReclassifiedByCleanupOrResend() {
        var exhausted = metrics.get("notification.queue.exhausted").tag("kind", "VERIFY_EMAIL").counter();
        var expired = metrics.get("notification.queue.expired").counter();
        double before = exhausted.count();
        double expiredBefore = expired.count();
        var request = NotificationRequest.verifyEmail(1, email, "123456", Instant.now().plusSeconds(600));
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(ignored -> notifications.enqueue(request));
        doThrow(new EmailDeliveryException()).when(sender).send(eq(email), anyString(), any(), any());

        for (int attempt = 1; attempt <= NotificationJobs.MAX_ATTEMPTS; attempt++) {
            assertThat(exhausted.count()).isEqualTo(before);
            jdbc.update("UPDATE notification_jobs SET next_attempt_at = now() - interval '1 hour'");
            worker.dispatch();
        }
        verify(sender, times(NotificationJobs.MAX_ATTEMPTS)).send(eq(email), anyString(), any(), any());
        assertThat(exhausted.count()).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("""
                SELECT finished_at IS NOT NULL AND lease_until IS NULL AND octet_length(payload) = 0
                  FROM notification_jobs WHERE supersede_key = ?
                """, Boolean.class, request.supersedeKey())).isTrue();
        tx.executeWithoutResult(ignored -> notifications.enqueue(request));
        worker.cleanUp();
        assertThat(pending()).isOne();
        assertThat(exhausted.count()).isEqualTo(before + 1);
        assertThat(expired.count()).isEqualTo(expiredBefore);
    }

    @Test
    void lastWorkerAndCleanupCanOnlyReportOneExhaustedMessageToPrometheus() throws Exception {
        var jobs = new NotificationJobs(jdbc);
        var now = Instant.now();
        new TransactionTemplate(transactions).executeWithoutResult(tx ->
                notifications.enqueue(NotificationRequest.passwordReset(1, email, "123456", now.plusSeconds(600))));
        jdbc.update("UPDATE notification_jobs SET attempts = ?", NotificationJobs.MAX_ATTEMPTS - 1);
        var last = jobs.claim(now.plusSeconds(1), true).orElseThrow();
        var afterLease = now.plusSeconds(2).plus(NotificationJobs.LEASE);
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try (var instances = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var counters = new NotificationMetrics(registry);
            var cleanup = instances.submit(() -> jobs.cleanUp(afterLease).forEach(counters::retired));
            var failure = instances.submit(() -> jobs.retry(last, afterLease).ifPresent(counters::retired));
            cleanup.get(10, TimeUnit.SECONDS);
            failure.get(10, TimeUnit.SECONDS);
            assertThat(pending()).isZero();
            assertThat(registry.scrape()).contains("notification_queue_exhausted_total{kind=\"PASSWORD_RESET\"} 1.0");
            assertThat(registry.get("notification.queue.expired").counter().count()).isZero();
        } finally {
            registry.close();
        }
    }

    @Test
    void cleanupSeparatesExpiredFromExhaustedAndSkipsLiveLeasesAndTripNotices() {
        var expired = metrics.get("notification.queue.expired").counter();
        var resets = metrics.get("notification.queue.exhausted").tag("kind", "PASSWORD_RESET").counter();
        var notices = metrics.get("notification.queue.exhausted").tag("kind", "REGISTRATION_NOTICE").counter();
        double expiredBefore = expired.count();
        double resetsBefore = resets.count();
        double noticesBefore = notices.count();
        var now = Instant.now();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            notifications.enqueue(NotificationRequest.passwordReset(1, email, "123456", now.minusSeconds(1)));
            notifications.enqueue(NotificationRequest.passwordReset(2, email, "654321", now.plusSeconds(600)));
            // Two addresses: a second notice to the same address within a day is not queued at all.
            notifications.enqueue(NotificationRequest.registrationNotice(email));
            notifications.enqueue(NotificationRequest.registrationNotice("other." + email));
            notifications.enqueue(NotificationRequest.tripCancelled(42, email, "Rider", "A", "B",
                    java.time.LocalDateTime.of(2026, 12, 14, 10, 0), "BK-42", java.math.BigDecimal.TEN));
        });
        jdbc.update("UPDATE notification_jobs SET attempts = ?", NotificationJobs.MAX_ATTEMPTS);
        jdbc.update("UPDATE notification_jobs SET lease_until = now() + interval '1 minute' WHERE supersede_key = ?",
                "password-reset:2");
        worker.cleanUp();
        assertThat(expired.count()).isEqualTo(expiredBefore + 1);
        assertThat(resets.count()).isEqualTo(resetsBefore);
        assertThat(notices.count()).isEqualTo(noticesBefore + 2);
        assertThat(pending()).isEqualTo(2);
        jdbc.update("UPDATE notification_jobs SET lease_until = now() - interval '1 hour' WHERE supersede_key = ?",
                "password-reset:2");
        worker.cleanUp();
        worker.cleanUp();
        assertThat(resets.count()).isEqualTo(resetsBefore + 1);
        assertThat(expired.count()).isEqualTo(expiredBefore + 1);
        assertThat(notices.count()).isEqualTo(noticesBefore + 2);
        assertThat(metrics.find("notification.queue.exhausted").tag("kind", "TRIP_CANCELLED").counter()).isNull();
        assertThat(pending()).isOne();
    }

    @Test
    void tripNoticeSurvivesLongOutageAndCanBeRetriedOnlyOnceByOperator() {
        var request = NotificationRequest.tripCancelled(42, email, "Rider", "A", "B",
                java.time.LocalDateTime.of(2026, 12, 14, 10, 0), "BK-42", java.math.BigDecimal.TEN);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> notifications.enqueue(request));
        var jobs = new NotificationJobs(jdbc);
        Instant start = Instant.now().plusSeconds(1);
        for (int i = 0; i < 70; i++) {
            Instant now = start.plusSeconds(1000L * i);
            var job = jobs.claim(now, true).orElseThrow();
            jobs.retry(job, now);
            jobs.cleanUp(now);
            assertThat(jobs.claim(now.plusSeconds(1), true)).isEmpty();
        }
        Instant daySix = start.plus(java.time.Duration.ofDays(6));
        var interrupted = jobs.claim(daySix, true).orElseThrow();
        var reclaimed = jobs.claim(daySix.plusSeconds(61), true).orElseThrow();
        jobs.finish(interrupted, daySix.plusSeconds(62));
        jobs.retry(reclaimed, daySix.plusSeconds(62));
        jobs.cleanUp(daySix.plusSeconds(63));
        Instant daySeven = start.plus(java.time.Duration.ofDays(7));
        var last = jobs.claim(daySeven, true).orElseThrow();
        jobs.retry(last, daySeven);
        worker.sampleBacklog();
        assertThat(metrics.get("notification.queue.failed").tag("kind", "TRIP_CANCELLED").gauge().value()).isOne();
        assertThat(metrics.get("notification.queue.pending").tag("kind", "TRIP_CANCELLED").gauge().value()).isZero();
        jobs.cleanUp(daySeven.plusSeconds(100000));
        assertThat(jobs.claim(daySeven.plusSeconds(100001), true)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT failed_at IS NOT NULL AND finished_at IS NULL AND octet_length(payload) > 0
                FROM notification_jobs WHERE id = ?
                """, Boolean.class, last.id())).isTrue();
        String replay = "SELECT * FROM public.retry_trip_notice(?)";
        assertThat(jdbc.queryForList(replay, last.id())).singleElement()
                .satisfies(row -> {
                    assertThat(row.get("id")).isEqualTo(last.id());
                    assertThat(row.get("attempts")).isEqualTo(last.attempt());
                });
        assertThat(jdbc.queryForList(replay, last.id())).isEmpty();
        worker.dispatch();
        worker.dispatch();
        verify(cancellationSender).send(eq(email), eq("Rider"), eq("A"), eq("B"), any(), eq("BK-42"), any(), any());
        assertThat(pending()).isZero();
        assertThat(jdbc.queryForList(replay, last.id())).isEmpty();
    }

    @Test
    void expiredOtpIsNeverReplayedAsATripNotice() {
        register();
        var jobs = new NotificationJobs(jdbc);
        var later = Instant.now().plusSeconds(601);
        jobs.cleanUp(later);
        assertThat(jobs.claim(later, true)).isEmpty();
        assertThat(pending()).isZero();
    }

    @Test
    void enqueueRequiresTheCallersTransactionAndRollsBackWithIt() {
        var request = NotificationRequest.registrationNotice(email);
        assertThatThrownBy(() -> notifications.enqueue(request))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);

        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            notifications.enqueue(request);
            throw new IllegalStateException("business change failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(pending()).isZero();
    }

    @Test
    void passwordChangeAndResetEachQueueOneSecurityAlert() {
        long userId = register();
        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; })
                .when(sender).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
        worker.dispatch();
        verification.verify(new VerifyEmailCommand(email, code.get(), "ExamplePass123!"));

        userService.changePassword(userId, "ExamplePass123!", "ExamplePass456!");
        assertThat(alerts()).isOne();

        doAnswer(call -> { code.set(call.getArgument(1)); return null; })
                .when(resetSender).send(eq(email), anyString(), any(), any(DeliveryAttempt.class));
        passwordReset.request(email);
        worker.dispatch();
        passwordReset.reset(email, code.get(), "ExamplePass789!");
        assertThat(alerts()).isEqualTo(2);

        worker.dispatch();
        verify(alertSender).send(eq(email), eq(SecurityAlert.PASSWORD_CHANGED), any(), any());
        verify(alertSender).send(eq(email), eq(SecurityAlert.PASSWORD_RESET), any(), any());
        assertThat(pending()).isZero();
    }

    private int alerts() {
        return jdbc.queryForObject("SELECT count(*) FROM notification_jobs WHERE kind = 'SECURITY_ALERT'", Integer.class);
    }

    @Test
    void aJobCanBeClaimedAgainAfterItsLeaseExpires() {
        register();
        var jobs = new NotificationJobs(jdbc);
        var now = Instant.now();
        var first = jobs.claim(now, true).orElseThrow();
        assertThat(jobs.claim(now.plusSeconds(30), true)).isEmpty();

        var retried = jobs.claim(now.plusSeconds(61), true).orElseThrow();
        assertThat(retried.id()).isEqualTo(first.id());
        assertThat(retried.attempt()).isEqualTo(first.attempt() + 1);
    }
}
