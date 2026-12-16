package com.example.busbooking.audit.internal;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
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
    private final String writer = "bb_writer_" + suffix;
    private final JdbcTemplate admin = new JdbcTemplate(source(TEST_URL, TEST_USER, TEST_PASSWORD));
    private final DataSource primary = source(url(application), TEST_USER, TEST_PASSWORD);

    @BeforeEach
    void createDatabase() {
        admin.execute("CREATE DATABASE " + application + " TEMPLATE template0");
        admin.execute("CREATE ROLE " + writer + " LOGIN PASSWORD '" + WRITER_PASSWORD + "'");
    }

    @AfterEach
    void removeDatabase() {
        admin.execute("DROP DATABASE IF EXISTS " + application + " WITH (FORCE)");
        admin.execute("DROP ROLE IF EXISTS " + writer);
    }

    @Test
    void incorrectRuntimeCredentialsPreventMigration() {
        var invalid = source(url(application), writer, "wrong-password");
        assertThatThrownBy(() -> migrate(primary, invalid)).hasMessageContaining("Application role preflight failed");
        assertNoMigration();
    }

    @Test
    void restrictedMigrationRoleCannotInitializeTheSchema() {
        assertThatThrownBy(() -> migrate(writerConnection(), writerConnection()))
                .hasMessageContaining("Migration role preflight failed: requires CREATE");
        assertNoMigration();
    }

    @Test
    void preinstalledExtensionDoesNotReplacePermissionToCreateTheAuditSchema() {
        var sql = new JdbcTemplate(primary);
        sql.execute("CREATE EXTENSION btree_gist");
        sql.execute("GRANT CREATE ON SCHEMA public TO " + writer);
        var restricted = writerConnection();
        var flyway = Flyway.configure().dataSource(restricted)
                .placeholders(java.util.Map.of("app_role", writer)).load();
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");
        assertThatThrownBy(() -> new MigrationPreflight(restricted, environment).migrate(flyway))
                .hasMessageContaining("CREATE on the database to initialize the audit schema");
        assertNoMigration();
    }

    @Test
    void productionRequiresIndependentRoles() {
        assertThatThrownBy(() -> migrate(primary, primary)).hasMessageContaining("DB_MIGRATION_USERNAME");
        assertNoMigration();
    }

    @Test
    void runtimeCanChangeCatalogueButOnlyTriggersCanAdvanceRevisions() {
        migrate(primary, writerConnection());
        var runtime = new JdbcTemplate(writerConnection());
        runtime.update("INSERT INTO locations (name, province, address) VALUES ('A','B','C')");
        assertThat(runtime.queryForObject("SELECT trips = 1 AND locations = 1 FROM catalogue_revision",
                Boolean.class)).isTrue();
        assertThatThrownBy(() -> runtime.update("UPDATE catalogue_revision SET trips = 0"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void runtimeMayAppendButCannotChangeHistoryOrOwnSchema() {
        migrate(primary, writerConnection());
        var runtime = new JdbcTemplate(writerConnection());
        runtime.update("""
                INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome)
                VALUES (gen_random_uuid(), now() - interval '91 days', 'test.insert', 'SUCCEEDED')
                """);
        assertThat(runtime.queryForObject("SELECT count(*) FROM audit.audit_log", Integer.class)).isOne();
        for (String sql : new String[] {"UPDATE audit.audit_log SET outcome = 'DENIED'",
                "DELETE FROM audit.audit_log", "TRUNCATE audit.audit_log", "DROP TABLE audit.audit_log"}) {
            assertThatThrownBy(() -> runtime.execute(sql)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        }
        var owner = new JdbcTemplate(primary);
        assertThat(owner.update("DELETE FROM audit.audit_log")).isOne();
        migrate(primary, writerConnection());
        owner.execute("GRANT DELETE ON audit.audit_log TO " + writer);
        assertThatThrownBy(() -> migrate(primary, writerConnection())).hasMessageContaining("append-only");
    }

    /** The runtime role cannot create or promote an ADMIN; owner role changes are audited. */
    @Test
    void runtimeCannotGrantAdminAndDirectRoleChangesAreAudited() {
        migrate(primary, writerConnection());
        var runtime = new JdbcTemplate(writerConnection());
        String insert = """
                INSERT INTO users (full_name, email, password, phone, role_id)
                VALUES ('Role Test', ?, 'hash', '0901234567', (SELECT id FROM roles WHERE name = ?)) RETURNING id
                """;
        Long user = runtime.queryForObject(insert, Long.class, "user@example.test", "USER");
        assertThatThrownBy(() -> runtime.queryForObject(insert, Long.class, "admin@example.test", "ADMIN"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class)
                .rootCause().hasMessageContaining("may only create USER accounts");
        assertThatThrownBy(() -> runtime.update(
                "UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", user))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        // Every column the application writes stays writable.
        assertThat(runtime.update("""
                UPDATE users SET full_name = 'Renamed', phone = '0907654321', password = 'hash2', email_verified = TRUE,
                       token_version = token_version + 1, totp_last_step = 1, totp_failed_attempts = 1,
                       totp_locked_until = now(), totp_pending_secret_encrypted = '\\x01', totp_pending_expires_at = now()
                WHERE id = ?
                """, user)).isOne();
        // Only the operator issues an enrolment code; the runtime role can spend it but never set one.
        new JdbcTemplate(primary).update("UPDATE users SET totp_setup_code_hash = 'hash', "
                + "totp_setup_code_expires_at = now() WHERE id = ?", user);
        assertThatThrownBy(() -> runtime.update("UPDATE users SET totp_setup_code_hash = 'own' WHERE id = ?", user))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(runtime.update("UPDATE users SET totp_enabled = TRUE, totp_secret_encrypted = '\\x02' WHERE id = ?",
                user)).isOne();
        assertThat(runtime.queryForObject("SELECT totp_setup_code_hash IS NULL FROM users WHERE id = ?",
                Boolean.class, user)).isTrue();
        // Row locks need UPDATE on at least one column, which the column grants still provide.
        assertThat(runtime.queryForObject("SELECT id FROM users WHERE id = ? FOR NO KEY UPDATE", Long.class,
                user)).isEqualTo(user);

        var owner = new JdbcTemplate(primary);
        owner.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", user);
        assertThat(owner.queryForObject("""
                SELECT count(*) FROM audit.audit_log
                WHERE action = 'admin.role_changed' AND subject_id = ? AND metadata ->> 'new_role' = 'ADMIN'
                  AND metadata ->> 'old_role' = 'USER' AND metadata ->> 'db_role' = ?
                """, Integer.class, user.toString(), TEST_USER)).isOne();
        // deploy/admin-account.sql records its own event (with the change reference), so the trigger stays quiet.
        new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(primary)).executeWithoutResult(tx -> {
            owner.queryForObject("SELECT set_config('busbooking.change_ref', 'CHG-1', true)", String.class);
            owner.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'USER') WHERE id = ?", user);
        });
        assertThat(owner.queryForObject("SELECT count(*) FROM audit.audit_log WHERE action = 'admin.role_changed'",
                Integer.class)).isOne();

        owner.execute("GRANT UPDATE (role_id) ON users TO " + writer);
        assertThatThrownBy(() -> migrate(primary, writerConnection())).hasMessageContaining("users.role_id");
    }

    @Test
    void retentionIsBoundedAndNeverDeletesProtectedEvents() {
        migrate(primary, writerConnection());
        var runtime = new JdbcTemplate(writerConnection());
        runtime.execute("""
                INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome)
                SELECT gen_random_uuid(), now() - interval '91 days', 'test.old', 'SUCCEEDED'
                FROM generate_series(1, 1001);
                INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome)
                VALUES (gen_random_uuid(), now() - interval '89 days', 'test.young', 'SUCCEEDED');
                """);
        var job = new AuditRetentionJob(runtime);
        job.prune();
        assertThat(runtime.queryForObject("SELECT count(*) FROM audit.audit_log", Integer.class)).isEqualTo(2);
        job.prune();
        job.prune();
        assertThat(runtime.queryForList("SELECT action FROM audit.audit_log", String.class))
                .containsExactly("test.young");
        assertThatThrownBy(() -> runtime.execute("DELETE FROM audit.audit_log"))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    private void migrate(DataSource owner, DataSource runtime) {
        var flyway = Flyway.configure().dataSource(owner)
                .placeholders(java.util.Map.of("app_role", runtime == primary ? TEST_USER : writer)).load();
        new MigrationPreflight(runtime, new MockEnvironment()).migrate(flyway);
    }

    private DataSource writerConnection() {
        return source(url(application), writer, WRITER_PASSWORD);
    }

    private void assertNoMigration() {
        assertThat(new JdbcTemplate(primary).queryForObject(
                "SELECT to_regclass('public.flyway_schema_history') IS NULL", Boolean.class)).isTrue();
    }

    private static String url(String database) {
        return TEST_URL.replaceFirst("/[^/?]+(?=\\?|$)", "/" + database);
    }

    private static DataSource source(String url, String role, String password) {
        return new DriverManagerDataSource(url, role, password);
    }
}
