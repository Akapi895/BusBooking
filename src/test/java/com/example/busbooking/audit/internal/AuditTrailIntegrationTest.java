package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AuditTrailIntegrationTest {
    @Autowired AuditRecorder audit;
    @Autowired AuditDeliveryWorker worker;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    String subject;

    @BeforeEach
    void freshSubject() {
        jdbc.update("DELETE FROM audit_events");
        subject = UUID.randomUUID().toString();
    }

    private AuditEvent event() {
        return AuditEvent.succeeded("test.audited", "test", subject).with("note", "integration");
    }

    private long staged() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE subject_id = ?", Long.class, subject);
    }

    private long shipped() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE subject_id = ?", Long.class, subject);
    }

    @Test
    void recordNeedsTheCallersTransactionAndRollsBackWithIt() {
        assertThatThrownBy(() -> audit.record(event())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            audit.record(event());
            throw new IllegalStateException("the audited change failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(staged()).isZero();

        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        assertThat(staged()).isOne();
    }

    @Test
    void outcomesAreKeptEvenWhenTheRequestRollsBack() {
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            audit.recordOutcome(AuditEvent.denied("test.audited", "test", subject));
            throw new IllegalStateException("refused");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(staged()).isOne();
    }

    @Test
    void workerShipsToTheAuditDatabaseOnceAndClearsStaging() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        worker.ship();
        assertThat(staged()).isZero();
        assertThat(shipped()).isOne();
        assertThat(jdbc.queryForObject("SELECT metadata->>'note' FROM audit_log WHERE subject_id = ?", String.class,
                subject)).isEqualTo("integration");

        // A resend after a crash between shipping and clearing staging is ignored by the sink.
        var row = jdbc.queryForMap("SELECT event_id, occurred_at FROM audit_log WHERE subject_id = ?", subject);
        var again = new StagedEvent((UUID) row.get("event_id"), ((java.sql.Timestamp) row.get("occurred_at")).toInstant(),
                "test.audited", "SUCCEEDED", null, "test", subject, null, "{}");
        new PostgresAuditSink(jdbc).write(List.of(again));
        assertThat(shipped()).isOne();
    }

    @Test
    void sinkOutageKeepsEventsStagedForRetry() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        var unavailable = new AuditDeliveryWorker(new AuditStaging(jdbc), events -> {
            throw new IllegalStateException("audit database down");
        }, Clock.systemUTC(), null);
        unavailable.ship();
        assertThat(staged()).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT attempts = 1 AND lease_until IS NULL AND next_attempt_at > now()
                  FROM audit_events WHERE subject_id = ?
                """, Boolean.class, subject)).isTrue();
        assertThat(shipped()).isZero();
    }

    @Test
    void sinkOutageAndRecoveryAreThemselvesAuditedAndExported() {
        var meters = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        var down = new java.util.concurrent.atomic.AtomicBoolean(true);
        var received = new java.util.ArrayList<StagedEvent>();
        var flaky = new AuditDeliveryWorker(new AuditStaging(jdbc), events -> {
            if (down.get()) throw new IllegalStateException("audit database down");
            received.addAll(events);
        }, Clock.systemUTC(), meters);
        try {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
            flaky.ship();
            flaky.ship();
            // One operations event per outage, however many attempts fail.
            assertThat(operationsEvents("audit.delivery_failed")).isOne();
            assertThat(meters.counter("audit.delivery.failures").count()).isGreaterThanOrEqualTo(2.0);
            assertThat(meters.get("audit.staging.backlog").gauge().value()).isPositive();

            down.set(false);
            // Let the backoff elapse for the events this test staged (the DB clock may differ from the JVM's).
            jdbc.update("UPDATE audit_events SET next_attempt_at = now() - interval '1 hour' WHERE subject_type = 'audit_sink' OR subject_id = ?",
                    subject);
            flaky.ship();
            assertThat(received).anyMatch(e -> e.action().equals("audit.delivery_failed") && e.outcome().equals("FAILED"));
            assertThat(operationsEvents("audit.delivery_recovered")).isOne();
        } finally {
            jdbc.update("DELETE FROM audit_events WHERE subject_type = 'audit_sink'");
        }
    }

    private long operationsEvents(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE subject_type = 'audit_sink' AND action = ?",
                Long.class, action);
    }

    @Test
    void theAuditLogIsAppendOnly() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        worker.ship();
        assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET outcome = 'FAILED' WHERE subject_id = ?", subject))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_log WHERE subject_id = ?", subject))
                .hasMessageContaining("append-only");
        assertThat(shipped()).isOne();
    }

    @Test
    void failedLoginIsAuditedWithoutTheEmail() {
        String email = "audit." + subject + "@example.com";
        assertThatThrownBy(() -> auth.login(new LoginCommand(email, "WrongPassword123", null)))
                .isInstanceOf(InvalidCredentialsException.class);
        var row = jdbc.queryForMap("""
                SELECT outcome, subject_type, subject_id, metadata FROM audit_events
                 WHERE action = 'auth.login' ORDER BY id DESC LIMIT 1
                """);
        assertThat(row.get("outcome")).isEqualTo("DENIED");
        assertThat(row.get("subject_type")).isEqualTo("account");
        assertThat(row.toString()).doesNotContain(email).doesNotContain("@").contains("invalid_credentials");
    }

    @Test
    void eventsRefuseAnythingThatLooksLikePersonalData() {
        assertThatThrownBy(() -> event().with("contact", "someone@example.com"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditEvent.succeeded("Bad Action!", "test", 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
