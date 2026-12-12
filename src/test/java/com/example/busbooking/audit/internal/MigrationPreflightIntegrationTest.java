package com.example.busbooking.audit.internal;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationPreflightIntegrationTest {
    private static final String TEST_URL = System.getenv().getOrDefault("TEST_DB_URL",
            "jdbc:postgresql://localhost:55433/busbooking_test");
    private static final String TEST_USER = System.getenv().getOrDefault("TEST_DB_USERNAME", "busbooking_test");
    private static final String TEST_PASSWORD = System.getenv().getOrDefault("TEST_DB_PASSWORD", "TestOnlyBusBooking_2026");
    private static final String WRITER_PASSWORD = "migration-test-writer";
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final String application = "bb_app_" + suffix;
    private final String audit = "bb_audit_" + suffix;
    private final String writer = "bb_writer_" + suffix;
    private final JdbcTemplate admin = new JdbcTemplate(source(TEST_URL, TEST_USER, TEST_PASSWORD));
    private final DataSource primary = source(url(application), TEST_USER, TEST_PASSWORD);
    private final DataSource auditOwner = source(url(audit), TEST_USER, TEST_PASSWORD);

    @BeforeEach
    void createDatabases() {
        admin.execute("CREATE DATABASE " + application + " TEMPLATE template0");
        admin.execute("CREATE DATABASE " + audit + " TEMPLATE template0");
        admin.execute("CREATE ROLE " + writer + " LOGIN PASSWORD '" + WRITER_PASSWORD + "'");
    }

    @AfterEach
    void removeDatabases() {
        admin.execute("DROP DATABASE IF EXISTS " + application + " WITH (FORCE)");
        admin.execute("DROP DATABASE IF EXISTS " + audit + " WITH (FORCE)");
        admin.execute("DROP ROLE IF EXISTS " + writer);
    }

    @Test
    void wrongAuditCredentialsLeaveBothHistoriesAbsent() {
        assertThatThrownBy(() -> migrate(source(url(audit), writer, "wrong-password")))
                .hasMessageContaining("Audit DB writer preflight failed");
        assertNoMigration();
    }

    @Test
    void missingAuditInsertGrantLeavesBothHistoriesAbsent() {
        assertThatThrownBy(() -> migrate(writerConnection()))
                .hasMessageContaining("default SELECT and INSERT");
        assertNoMigration();
    }

    @Test
    void restrictedPrimaryMigrationRoleLeavesBothHistoriesAbsent() {
        var restrictedPrimary = source(url(application), writer, WRITER_PASSWORD);
        var primaryFlyway = Flyway.configure().dataSource(restrictedPrimary).load();
        assertThatThrownBy(() -> MigrationPreflight.migrate(primaryFlyway, restrictedPrimary, auditFlyway(), writerConnection()))
                .hasMessageContaining("Application DB migration preflight failed: requires CREATE");
        assertNoMigration();
    }

    @Test
    void migratesWithDefaultGrantsThenAcceptsDirectGrantsOnRestart() {
        var sql = new JdbcTemplate(auditOwner);
        sql.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT ON TABLES TO " + writer);
        migrate(writerConnection());
        assertThat(new JdbcTemplate(primary).queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class)).isPositive();
        assertThat(sql.queryForObject("SELECT version FROM flyway_audit_history WHERE success AND version = '1'",
                String.class)).isEqualTo("1");

        sql.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE SELECT, INSERT ON TABLES FROM " + writer);
        migrate(writerConnection());
        sql.execute("REVOKE INSERT ON audit_log FROM " + writer);
        assertThatThrownBy(() -> migrate(writerConnection()))
                .hasMessageContaining("Audit DB writer preflight failed: requires SELECT and INSERT");
    }

    private void migrate(DataSource writerSource) {
        MigrationPreflight.migrate(Flyway.configure().dataSource(primary).load(), primary, auditFlyway(), writerSource);
    }

    private Flyway auditFlyway() {
        return Flyway.configure().dataSource(auditOwner).locations("classpath:db/audit")
                .table("flyway_audit_history").baselineOnMigrate(true).baselineVersion("0").load();
    }

    private DataSource writerConnection() {
        return source(url(audit), writer, WRITER_PASSWORD);
    }

    private void assertNoMigration() {
        assertThat(new JdbcTemplate(primary).queryForObject(
                "SELECT to_regclass('public.flyway_schema_history') IS NULL", Boolean.class)).isTrue();
        assertThat(new JdbcTemplate(auditOwner).queryForObject(
                "SELECT to_regclass('public.flyway_audit_history') IS NULL", Boolean.class)).isTrue();
    }

    private static String url(String database) {
        return TEST_URL.replaceFirst("/[^/?]+(?=\\?|$)", "/" + database);
    }

    private static DataSource source(String url, String role, String password) {
        return new DriverManagerDataSource(url, role, password);
    }
}
