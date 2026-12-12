package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditRecorder;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/**
 * The audit database is reached through a private connection pool that is deliberately not a Spring
 * DataSource bean: it can never join an application transaction or replace the primary DataSource.
 */
@Configuration
class AuditConfig implements DisposableBean {
    private final HikariDataSource auditDatabase;

    AuditConfig(@Value("${audit.datasource.url:}") String url,
                @Value("${audit.datasource.username:}") String username,
                @Value("${audit.datasource.password:}") String password,
                @Value("${audit.migration.username:}") String migrationUsername,
                @Value("${audit.migration.password:}") String migrationPassword,
                @Value("${audit.datasource.maximum-pool-size:2}") int poolSize) {
        if (url.isBlank()) {
            throw new IllegalStateException("AUDIT_DB_URL is required: audit events are stored in their own database");
        }
        // Schema changes run with the owner account when one is given; the runtime account only appends.
        var flyway = Flyway.configure().locations("classpath:db/audit").table("flyway_audit_history")
                .baselineOnMigrate(true).baselineVersion("0");
        if (migrationUsername.isBlank()) flyway.dataSource(url, username, password);
        else flyway.dataSource(url, migrationUsername, migrationPassword);
        flyway.load().migrate();

        var config = new HikariConfig();
        config.setPoolName("audit");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(0);
        config.setIdleTimeout(30_000);
        config.setConnectionTimeout(5_000);
        // Startup needs the audit database once (migrations above); later outages only delay shipping.
        config.setInitializationFailTimeout(-1);
        this.auditDatabase = new HikariDataSource(config);
    }

    @Bean
    AuditRecorder auditRecorder(JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock) {
        return new StagingAuditRecorder(new AuditStaging(jdbc), transactions, clock);
    }

    @Bean
    AuditDeliveryWorker auditDeliveryWorker(JdbcTemplate jdbc, Clock clock, ObjectProvider<MeterRegistry> meters) {
        return new AuditDeliveryWorker(new AuditStaging(jdbc), new PostgresAuditSink(new JdbcTemplate(auditDatabase)), clock,
                meters.getIfAvailable());
    }

    @Override
    public void destroy() {
        auditDatabase.close();
    }
}
