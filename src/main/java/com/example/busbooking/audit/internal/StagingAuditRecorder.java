package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.platform.api.Actor;
import com.example.busbooking.platform.api.RequestCorrelationFilter;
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

import java.time.Clock;
import java.util.UUID;

class StagingAuditRecorder implements AuditRecorder {
    // Operational copy only; the audit database is the record of truth.
    private static final Logger LOG = LoggerFactory.getLogger("security.audit");
    private final AuditStaging staging;
    private final TransactionTemplate separateTransaction;
    private final Clock clock;

    StagingAuditRecorder(AuditStaging staging, PlatformTransactionManager transactions, Clock clock) {
        this.staging = staging;
        this.separateTransaction = new TransactionTemplate(transactions);
        // Only ever used after the caller's transaction has ended, never to nest inside a live one.
        this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEvent event) {
        stage(complete(event));
    }

    @Override
    public void recordOutcome(AuditEvent event) {
        StagedEvent staged = complete(event);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            separateTransaction.executeWithoutResult(status -> stage(staged));
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    separateTransaction.executeWithoutResult(tx -> stage(staged));
                } catch (RuntimeException failure) {
                    LOG.error("event={} outcome={} audit_staging_failed", staged.action(), staged.outcome());
                }
            }
        });
    }

    private void stage(StagedEvent event) {
        staging.insert(event);
        LOG.info("event={} outcome={} actor={} subject={}:{}", event.action(), event.outcome(), event.actorId(),
                event.subjectType(), event.subjectId());
    }

    private StagedEvent complete(AuditEvent event) {
        Long actor = event.actorId() != null ? event.actorId() : currentActor();
        return new StagedEvent(UUID.randomUUID(), clock.instant(), event.action(), event.outcome().name(), actor,
                event.subjectType(), event.subjectId(), MDC.get(RequestCorrelationFilter.MDC_KEY),
                Json.object(event.metadata()));
    }

    private static Long currentActor() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Actor actor ? actor.userId() : null;
    }
}
