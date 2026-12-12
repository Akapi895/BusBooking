package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditRecorder;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.Properties;

/**
 * The audit database is reached through a private connection pool that is deliberately not a Spring
 * DataSource bean: it can never join an application transaction or replace the primary DataSource.
 */
@Configuration
class AuditConfig implements DisposableBean {
    private final HikariDataSource auditDatabase;
    private final DataSource auditMigrationDatabase;

    AuditConfig(@Value("${audit.datasource.url:}") String url,
                @Value("${audit.datasource.username:}") String username,
                @Value("${audit.datasource.password:}") String password,
                @Value("${audit.migration.username:}") String migrationUsername,
                @Value("${audit.migration.password:}") String migrationPassword,
                @Value("${audit.datasource.maximum-pool-size:2}") int poolSize) {
        if (url.isBlank()) {
            throw new IllegalStateException("AUDIT_DB_URL is required: audit events are stored in their own database");
        }
        var migrationSource = migrationUsername.isBlank()
                ? new DriverManagerDataSource(url, username, password)
                : new DriverManagerDataSource(url, migrationUsername, migrationPassword);
        var connectionProperties = new Properties();
        connectionProperties.setProperty("connectTimeout", "5");
        migrationSource.setConnectionProperties(connectionProperties);
        auditMigrationDatabase = migrationSource;

        var config = new HikariConfig();
        config.setPoolName("audit");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(0);
        config.setIdleTimeout(30_000);
        config.setConnectionTimeout(5_000);
        config.addDataSourceProperty("connectTimeout", "5");
        // The migration strategy verifies this pool before applying either migration.
        config.setInitializationFailTimeout(-1);
        this.auditDatabase = new HikariDataSource(config);
    }

    @Bean
    FlywayMigrationStrategy checkDatabasesAndMigrate(DataSource applicationDatabase) {
        return applicationFlyway -> {
            var auditFlyway = Flyway.configure().dataSource(auditMigrationDatabase)
                    .locations("classpath:db/audit").table("flyway_audit_history")
                    .baselineOnMigrate(true).baselineVersion("0").load();
            MigrationPreflight.migrate(applicationFlyway, applicationDatabase, auditFlyway, auditDatabase);
        };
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
