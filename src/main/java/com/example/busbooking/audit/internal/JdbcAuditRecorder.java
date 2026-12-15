package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.platform.api.Actor;
import com.example.busbooking.platform.api.RequestCorrelationFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

@Component
class JdbcAuditRecorder implements AuditRecorder {
    // Operational copy only; audit.audit_log is the record of truth.
    private static final Logger LOG = LoggerFactory.getLogger("security.audit");
    private final JdbcTemplate jdbc;
    private final TransactionTemplate separateTransaction;
    private final Clock clock;

    JdbcAuditRecorder(JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock) {
        this.jdbc = jdbc;
        this.separateTransaction = new TransactionTemplate(transactions);
        // Only ever used after the caller's transaction has ended, never to nest inside a live one.
        this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEvent event) {
        append(event);
    }

    @Override
    public void recordOutcome(AuditEvent event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            separateTransaction.executeWithoutResult(status -> append(event));
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    separateTransaction.executeWithoutResult(tx -> append(event));
                } catch (RuntimeException failure) {
                    LOG.error("event={} outcome={} audit_write_failed", event.action(), event.outcome());
                }
            }
        });
    }

    private void append(AuditEvent event) {
        Long actor = event.actorId() != null ? event.actorId() : currentActor();
        String clientIp = MDC.get(RequestCorrelationFilter.CLIENT_IP_MDC_KEY);
        if (clientIp != null && !event.metadata().containsKey("client_ip")) event = event.with("client_ip", clientIp);
        jdbc.update("""
                INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome, actor_id,
                                             subject_type, subject_id, request_id, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, UUID.randomUUID(), Timestamp.from(clock.instant()), event.action(), event.outcome().name(),
                actor, event.subjectType(), event.subjectId(), MDC.get(RequestCorrelationFilter.MDC_KEY),
                Json.object(event.metadata()));
        LOG.info("event={} outcome={} actor={} subject={}:{}", event.action(), event.outcome(), actor,
                event.subjectType(), event.subjectId());
    }

    private static Long currentActor() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Actor actor ? actor.userId() : null;
    }
}
