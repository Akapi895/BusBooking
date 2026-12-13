package com.example.busbooking.audit.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
class AuditRetentionJob {
    private static final Logger LOG = LoggerFactory.getLogger(AuditRetentionJob.class);
    private final JdbcTemplate jdbc;

    AuditRetentionJob(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // One bounded transaction per tick. Multiple replicas skip each other's rows.
    @Scheduled(initialDelay = 1, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    void prune() {
        int removed = jdbc.queryForObject("SELECT audit.prune_expired()", Integer.class);
        if (removed > 0) {
            LOG.info("Removed {} expired audit events", removed);
        }
    }
}
