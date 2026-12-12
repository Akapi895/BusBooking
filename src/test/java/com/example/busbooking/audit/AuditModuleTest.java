package com.example.busbooking.audit;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ApplicationModuleTest
@ActiveProfiles("test")
class AuditModuleTest {
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @Autowired AuditRecorder audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void onlyTheDeniedOutcomeSurvivesRollback() {
        String id = UUID.randomUUID().toString();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                audit.record(AuditEvent.succeeded("test.change", "test", id));
                audit.recordOutcome(AuditEvent.denied("test.refusal", "test", id));
                assertThat(actions(id)).containsExactly("test.change");
                tx.setRollbackOnly();
            });
            assertThat(actions(id)).containsExactly("test.refusal");
        } finally {
            jdbc.update("DELETE FROM audit_events WHERE subject_id = ?", id);
        }
    }

    private List<String> actions(String id) {
        return jdbc.queryForList("SELECT action FROM audit_events WHERE subject_id = ?", String.class, id);
    }
}
