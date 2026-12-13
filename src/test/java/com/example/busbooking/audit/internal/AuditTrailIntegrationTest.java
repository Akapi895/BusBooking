package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AuditTrailIntegrationTest {
    @Autowired AuditRecorder audit;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    private final String subject = UUID.randomUUID().toString();

    private AuditEvent event() {
        return AuditEvent.succeeded("test.audited", "test", subject).with("note", "integration");
    }

    private long recorded() {
        return jdbc.queryForObject("SELECT count(*) FROM audit.audit_log WHERE subject_id = ?", Long.class, subject);
    }

    @Test
    void recordNeedsTheCallersTransactionAndRollsBackWithIt() {
        assertThatThrownBy(() -> audit.record(event())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            audit.record(event());
            throw new IllegalStateException("the audited change failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(recorded()).isZero();

        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        assertThat(recorded()).isOne();
    }

    @Test
    void outcomesAreKeptEvenWhenTheRequestRollsBack() {
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            audit.recordOutcome(AuditEvent.denied("test.audited", "test", subject));
            throw new IllegalStateException("refused");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(recorded()).isOne();
    }

    @Test
    void metadataIsAvailableImmediatelyAfterCommit() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        assertThat(jdbc.queryForObject("SELECT metadata->>'note' FROM audit.audit_log WHERE subject_id = ?", String.class,
                subject)).isEqualTo("integration");
    }

    @Test
    void theAuditLogIsAppendOnly() {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> audit.record(event()));
        assertThatThrownBy(() -> jdbc.update("UPDATE audit.audit_log SET outcome = 'FAILED' WHERE subject_id = ?", subject))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit.audit_log WHERE subject_id = ?", subject))
                .hasMessageContaining("append-only");
        assertThat(recorded()).isOne();
    }

    @Test
    void failedLoginIsAuditedWithoutTheEmail() {
        String email = "audit." + subject + "@example.com";
        assertThatThrownBy(() -> auth.login(new LoginCommand(email, "WrongPassword123", null)))
                .isInstanceOf(InvalidCredentialsException.class);
        var row = jdbc.queryForMap("""
                SELECT outcome, subject_type, subject_id, metadata FROM audit.audit_log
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
