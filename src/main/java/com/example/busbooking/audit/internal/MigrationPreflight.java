package com.example.busbooking.audit.internal;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Arrays;

final class MigrationPreflight {
    private static final Logger LOG = LoggerFactory.getLogger(MigrationPreflight.class);
    private static final String WRITER_PRIVILEGES = """
            SELECT has_table_privilege('public.audit_log', 'SELECT')
               AND has_table_privilege('public.audit_log', 'INSERT')
            """;

    private MigrationPreflight() { }

    static void migrate(Flyway application, DataSource applicationRuntime, Flyway audit, DataSource writer) {
        var primary = new Database("Application DB migration", application.getConfiguration().getDataSource());
        var auditOwner = new Database("Audit DB migration", audit.getConfiguration().getDataSource());
        var auditWriter = new Database("Audit DB writer", writer);

        checkMigrator(primary, application);
        checkMigrator(auditOwner, audit);
        new Database("Application DB runtime", applicationRuntime).checkConnection();
        auditWriter.checkConnection();

        primary.require("CREATE on the database or the installed btree_gist extension", """
                SELECT has_database_privilege(current_database(), 'CREATE')
                    OR EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'btree_gist')
                """);
        if (Arrays.stream(application.getConfiguration().getLocations())
                .map(location -> location.getDescriptor())
                .anyMatch(location -> location.equals("classpath:db/catalogue") || location.equals("classpath:db/seed"))) {
            primary.require("TEMPORARY on the database for demo seed migrations",
                    "SELECT has_database_privilege(current_database(), 'TEMPORARY')");
        }

        if (auditWriter.read("SELECT to_regclass('public.audit_log') IS NOT NULL", Boolean.class)) {
            auditWriter.require("SELECT and INSERT on public.audit_log", WRITER_PRIVILEGES);
        } else {
            // Fresh databases grant the writer permissions through the migration owner's default ACL.
            String writerRole = auditWriter.read("SELECT current_user", String.class);
            auditOwner.require("default SELECT and INSERT for the audit writer on new public tables", """
                    WITH participants AS (
                        SELECT owner.oid AS owner_id, writer.oid AS writer_id
                        FROM pg_roles owner CROSS JOIN pg_roles writer
                        WHERE owner.rolname = current_user AND writer.rolname = ?
                    ), grants AS (
                        SELECT DISTINCT privilege_type
                        FROM participants
                        LEFT JOIN pg_default_acl global_acl
                            ON global_acl.defaclrole = owner_id AND global_acl.defaclnamespace = 0
                           AND global_acl.defaclobjtype = 'r'
                        LEFT JOIN pg_default_acl schema_acl
                            ON schema_acl.defaclrole = owner_id AND schema_acl.defaclnamespace = 'public'::regnamespace
                           AND schema_acl.defaclobjtype = 'r'
                        CROSS JOIN LATERAL aclexplode(
                            coalesce(global_acl.defaclacl, acldefault('r', owner_id))
                            || coalesce(schema_acl.defaclacl, '{}'::aclitem[])
                        ) AS acl
                        WHERE CASE WHEN acl.grantee = 0 THEN true ELSE pg_has_role(writer_id, acl.grantee, 'USAGE') END
                          AND privilege_type IN ('SELECT', 'INSERT')
                    )
                    SELECT count(*) = 2 FROM grants
                    """, writerRole);
        }

        LOG.info("Database migration preflight passed for application and audit databases");
        // In dev/test the audit tables may live in the primary schema. Create its Flyway history first.
        application.migrate();
        audit.migrate();
        auditWriter.require("SELECT and INSERT on public.audit_log", WRITER_PRIVILEGES);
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
