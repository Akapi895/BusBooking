package com.example.busbooking.notification.internal;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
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
    @Autowired NotificationCommands notifications;
    @Autowired NotificationDeliveryWorker worker;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean EmailVerificationSender sender;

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

    @Test
    void registrationQueuesAnEncryptedJobThatTheWorkerDelivers() {
        register();
        verifyNoInteractions(sender);
        byte[] payload = jdbc.queryForObject("SELECT payload FROM notification_jobs WHERE finished_at IS NULL",
                byte[].class);
        assertThat(new String(payload, StandardCharsets.ISO_8859_1)).doesNotContain(email);

        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; }).when(sender).send(eq(email), anyString(), any());
        worker.dispatch();

        assertThat(code.get()).matches("[0-9]{6}");
        assertThat(pending()).isZero();
        verification.verify(new VerifyEmailCommand(email, code.get()));
        assertThat(jdbc.queryForObject("SELECT email_verified FROM users WHERE email = ?", Boolean.class, email)).isTrue();
    }

    @Test
    void resendSupersedesTheUndeliveredCode() {
        long userId = register();
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - interval '61 seconds' WHERE user_id = ?", userId);
        verification.resend(email);
        assertThat(pending()).isEqualTo(1);

        var code = new AtomicReference<String>();
        doAnswer(call -> { code.set(call.getArgument(1)); return null; }).when(sender).send(eq(email), anyString(), any());
        worker.dispatch();
        verify(sender, times(1)).send(eq(email), anyString(), any());
        verification.verify(new VerifyEmailCommand(email, code.get()));
    }

    @Test
    void failedDeliveryStaysQueuedWithBackoff() {
        register();
        doThrow(new EmailDeliveryException()).when(sender).send(anyString(), anyString(), any());
        worker.dispatch();
        assertThat(pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT attempts = 1 AND lease_until IS NULL AND next_attempt_at > now()
                  FROM notification_jobs WHERE finished_at IS NULL
                """, Boolean.class)).isTrue();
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
    void aJobCanBeClaimedAgainAfterItsLeaseExpires() {
        register();
        var jobs = new NotificationJobs(jdbc);
        var now = Instant.now();
        var first = jobs.claim(now).orElseThrow();
        assertThat(jobs.claim(now.plusSeconds(30))).isEmpty();

        var retried = jobs.claim(now.plusSeconds(61)).orElseThrow();
        assertThat(retried.id()).isEqualTo(first.id());
        assertThat(retried.attempt()).isEqualTo(first.attempt() + 1);
    }
}
