package com.example.busbooking.audit.internal;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Arrays;

@Component
final class MigrationPreflight implements FlywayMigrationStrategy {
    private static final Logger LOG = LoggerFactory.getLogger(MigrationPreflight.class);
    private final DataSource runtime;
    private final boolean requireSeparateRole;

    MigrationPreflight(DataSource runtime, Environment environment) {
        this.runtime = runtime;
        this.requireSeparateRole = !environment.matchesProfiles("dev", "test");
    }

    @Override
    public void migrate(Flyway application) {
        var primary = new Database("Migration role", application.getConfiguration().getDataSource());
        var writer = new Database("Application role", runtime);
        checkMigrator(primary, application);
        writer.checkConnection();
        String role = writer.read("SELECT current_user", String.class);
        if (!role.matches("[a-zA-Z_][a-zA-Z0-9_]*")
                || !role.equals(application.getConfiguration().getPlaceholders().get("app_role"))) {
            throw new IllegalStateException("Flyway app_role must match the application database username");
        }
        boolean separate = !role.equals(primary.read("SELECT current_user", String.class));
        if (!separate && requireSeparateRole) {
            throw new IllegalStateException("Configure a separate DB_MIGRATION_USERNAME outside dev and test");
        }
        if (separate) {
            primary.require("an independent application role without owner privileges",
                    "SELECT NOT pg_has_role(CAST(? AS name), current_user, 'MEMBER')", role);
        }
        primary.require("CREATE on the database to initialize the audit schema and btree_gist", """
                SELECT has_database_privilege(current_database(), 'CREATE')
                    OR (to_regclass('audit.audit_log') IS NOT NULL AND
                        EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'btree_gist'))
                """);
        if (Arrays.stream(application.getConfiguration().getLocations())
                .map(location -> location.getDescriptor())
                .anyMatch(location -> location.equals("classpath:db/catalogue") || location.equals("classpath:db/seed"))) {
            primary.require("TEMPORARY on the database for demo seed migrations",
                    "SELECT has_database_privilege(current_database(), 'TEMPORARY')");
        }

        LOG.info("Database migration preflight passed");
        application.migrate();
        writer.require("read and append access to audit.audit_log and EXECUTE on audit.prune_expired()", """
                SELECT has_schema_privilege('audit', 'USAGE')
                   AND has_table_privilege('audit.audit_log', 'SELECT')
                   AND has_table_privilege('audit.audit_log', 'INSERT')
                   AND has_function_privilege('audit.prune_expired()', 'EXECUTE')
                """);
        if (separate) {
            writer.require("an append-only application role", """
                    SELECT NOT has_table_privilege('audit.audit_log', 'UPDATE, DELETE, TRUNCATE, TRIGGER')
                       AND NOT has_schema_privilege('audit', 'CREATE')
                    """);
            // Admin rights are granted out of band (ADR-007): the runtime role must not be able to change a role.
            writer.require("no UPDATE privilege on users.role_id", """
                    SELECT NOT has_column_privilege('public.users', 'role_id', 'UPDATE')
                    """);
        }
    }

    private static void checkMigrator(Database database, Flyway flyway) {
        database.checkConnection();
        database.require("CREATE on schema public", "SELECT has_schema_privilege('public', 'CREATE')");
        database.require("ownership of the existing Flyway history table", """
                SELECT NOT EXISTS (
                    SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE n.nspname = 'public' AND c.relname = ? AND NOT pg_has_role(c.relowner, 'USAGE')
                )
                """, flyway.getConfiguration().getTable());
    }

    private static final class Database {
        private final String purpose;
        private final JdbcTemplate sql;

        Database(String purpose, DataSource source) {
            this.purpose = purpose;
            this.sql = new JdbcTemplate(source);
            sql.setQueryTimeout(5);
        }

        void checkConnection() {
            require("a writable connection with USAGE on schema public and public as the active schema", """
                    SELECT NOT pg_is_in_recovery() AND current_setting('transaction_read_only') = 'off'
                       AND current_schema() = 'public' AND has_schema_privilege('public', 'USAGE')
                    """);
        }

        void require(String permission, String statement, Object... arguments) {
            if (!Boolean.TRUE.equals(read(statement, Boolean.class, arguments))) {
                throw new IllegalStateException(purpose + " preflight failed: requires " + permission);
            }
        }

        <T> T read(String statement, Class<T> resultType, Object... arguments) {
            try {
                return sql.queryForObject(statement, resultType, arguments);
            } catch (DataAccessException failure) {
                // Driver errors may contain connection details. Report only the failing role and SQLSTATE.
                Throwable cause = failure.getMostSpecificCause();
                String state = cause instanceof SQLException error && error.getSQLState() != null
                        ? " (SQLSTATE " + error.getSQLState() + ")" : "";
                throw new IllegalStateException(purpose + " preflight failed: database check could not complete" + state);
            }
        }
    }
}
