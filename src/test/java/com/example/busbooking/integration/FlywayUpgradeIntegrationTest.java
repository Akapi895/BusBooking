package com.example.busbooking.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class FlywayUpgradeIntegrationTest {
    @Value("${spring.datasource.url}") String jdbcUrl;
    @Value("${spring.datasource.username}") String username;
    @Value("${spring.datasource.password}") String password;

    @Test
    void upgradesV16DataAndPreservesBookingRelationshipsAndAmounts() throws SQLException {
        withNewDatabase(source -> {
            Flyway throughV16 = Flyway.configure().dataSource(source).target("16").load();
            throughV16.migrate();
            assertThat(throughV16.info().current().getVersion().getVersion()).isEqualTo("16");
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/v16-migration.sql")).execute(source);

            Flyway latest = Flyway.configure().dataSource(source).load();
            assertThat(latest.migrate().migrationsExecuted).isPositive();
            latest.validate();
            var sql = new JdbcTemplate(source);
            assertThat(sql.queryForObject("""
                    SELECT b.total_amount
                    FROM bookings b
                    JOIN users u ON u.id = b.user_id
                    JOIN trips t ON t.id = b.trip_id
                    JOIN roles r ON r.id = u.role_id
                    WHERE b.booking_code = 'V16-FIXTURE'
                        AND u.email = 'upgrade-test@example.com' AND u.email_verified
                        AND r.name = 'USER' AND t.status = 'SCHEDULED' AND t.available_seats = 8
                        AND b.quantity = 2 AND b.status = 'CONFIRMED'
                    """, BigDecimal.class)).isEqualByComparingTo("300000.00");
            assertThat(latest.migrate().migrationsExecuted).isZero();
            assertThat(sql.queryForObject("SELECT count(*) FROM bookings", Long.class)).isEqualTo(1L);
            assertThat(latest.info().pending()).isEmpty();
        });
    }

    @Test
    void installsAndValidatesEveryMigrationOnAnEmptyDatabase() throws SQLException {
        withNewDatabase(source -> {
            Flyway flyway = Flyway.configure().dataSource(source).load();
            assertThat(flyway.migrate().migrationsExecuted).isPositive();
            flyway.validate();
            assertThat(flyway.info().pending()).isEmpty();
            assertThat(new JdbcTemplate(source).queryForObject("SELECT count(*) FROM bookings", Long.class)).isZero();
        });
    }

    @Test
    void consolidatedPhase2MigrationsBuildTheSameSchemaAsTheOldOnes() throws SQLException {
        String[] schemas = new String[2];
        withNewDatabase(source -> {
            installOldPhase2Layout(source);
            schemas[0] = schemaSnapshot(source);
        });
        withNewDatabase(source -> {
            Flyway.configure().dataSource(source).load().migrate();
            schemas[1] = schemaSnapshot(source);
        });
        assertThat(schemas[1]).contains("idx_trips_bookable_departure").isEqualTo(schemas[0]);
    }

    @Test
    void realignScriptLetsADatabaseAtOldV29RunTheConsolidatedMigrations() throws SQLException {
        withNewDatabase(source -> {
            installOldPhase2Layout(source);
            String before = schemaSnapshot(source);
            runScript(source, REALIGN_SCRIPT);

            Flyway latest = Flyway.configure().dataSource(source).load();
            latest.validate();
            assertThat(latest.migrate().migrationsExecuted).isZero();
            assertThat(latest.info().pending()).isEmpty();
            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("20");
            assertThat(schemaSnapshot(source)).isEqualTo(before);
            assertThat(new JdbcTemplate(source).queryForObject(
                    "SELECT count(*) FROM flyway_schema_history_backup_phase2", Long.class)).isEqualTo(13L);

            // A second run is refused by the pre-check and changes nothing.
            assertThatThrownBy(() -> runScript(source, REALIGN_SCRIPT))
                    .hasMessageContaining("Not a database with the old Phase 2 migrations");
            latest.validate();
        });
    }

    @Test
    void realignScriptChecksumsMatchTheConsolidatedFiles() throws Exception {
        String script = new String(Files.readAllBytes(REALIGN_SCRIPT), StandardCharsets.UTF_8);
        Matcher row = Pattern.compile("\\(\\d+, '(\\d+)', '([^']+)', '([^']+)', (-?\\d+)\\)").matcher(script);
        Map<String, String> inScript = new TreeMap<>();
        while (row.find()) inScript.put(row.group(1), row.group(2) + "|" + row.group(3) + "|" + row.group(4));

        Map<String, String> resolved = new TreeMap<>();
        withNewDatabase(source -> {
            for (MigrationInfo info : Flyway.configure().dataSource(source).load().info().all()) {
                if (info.getVersion() != null && Integer.parseInt(info.getVersion().getVersion()) >= 17) {
                    resolved.put(info.getVersion().getVersion(),
                            info.getDescription() + "|" + info.getScript() + "|" + info.getChecksum());
                }
            }
        });
        assertThat(resolved).hasSize(4);
        assertThat(inScript).isEqualTo(resolved);
    }

    private static final Path REALIGN_SCRIPT = Path.of("deploy", "flyway", "realign-phase2-history.sql");

    /** V1–V16 plus the thirteen Phase 2 files as they were before consolidation. */
    private static void installOldPhase2Layout(DataSource source) {
        Flyway.configure().dataSource(source).target("16").load().migrate();
        Flyway legacy = Flyway.configure().dataSource(source)
                .locations("classpath:db/legacy-phase2").ignoreMigrationPatterns("*:missing").load();
        assertThat(legacy.migrate().migrationsExecuted).isEqualTo(13);
    }

    private static void runScript(DataSource source, Path script) {
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute(new String(Files.readAllBytes(script), StandardCharsets.UTF_8));
        } catch (SQLException | java.io.IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /** Every schema object Flyway creates, as sorted text; Flyway's own tables are left out. */
    private static String schemaSnapshot(DataSource source) {
        var sql = new JdbcTemplate(source);
        String ownTables = "('flyway_schema_history', 'flyway_schema_history_backup_phase2')";
        List<String> lines = new ArrayList<>();
        lines.addAll(sql.queryForList("""
                SELECT 'column ' || c.relname || '.' || a.attnum || ' ' || a.attname || ' '
                       || format_type(a.atttypid, a.atttypmod) || CASE WHEN a.attnotnull THEN ' not null' ELSE '' END
                       || coalesce(' default ' || pg_get_expr(d.adbin, d.adrelid), '') || ' identity=' || a.attidentity::text
                  FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid
                  LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                 WHERE c.relnamespace = 'public'::regnamespace AND c.relkind = 'r' AND a.attnum > 0
                   AND NOT a.attisdropped AND c.relname NOT IN """ + ownTables, String.class));
        lines.addAll(sql.queryForList("""
                SELECT 'constraint ' || conrelid::regclass || ' ' || conname || ' ' || pg_get_constraintdef(oid)
                  FROM pg_constraint WHERE connamespace = 'public'::regnamespace
                   AND conrelid::regclass::text NOT IN """ + ownTables, String.class));
        lines.addAll(sql.queryForList("""
                SELECT 'index ' || indexdef FROM pg_indexes
                 WHERE schemaname = 'public' AND tablename NOT IN """ + ownTables, String.class));
        lines.addAll(sql.queryForList("""
                SELECT 'trigger ' || pg_get_triggerdef(t.oid) FROM pg_trigger t
                  JOIN pg_class c ON c.oid = t.tgrelid
                 WHERE NOT t.tgisinternal AND c.relnamespace = 'public'::regnamespace""", String.class));
        lines.addAll(sql.queryForList("""
                SELECT 'function ' || pg_get_functiondef(p.oid) FROM pg_proc p
                  LEFT JOIN pg_depend dep ON dep.objid = p.oid AND dep.deptype = 'e'
                 WHERE p.pronamespace = 'public'::regnamespace AND dep.objid IS NULL""", String.class));
        lines.addAll(sql.queryForList("SELECT 'extension ' || extname FROM pg_extension", String.class));
        Collections.sort(lines);
        return String.join("\n", lines);
    }

    private void withNewDatabase(Consumer<DataSource> operation) throws SQLException {
        // Some legacy migrations refer to public explicitly, so a sibling schema is not isolated.
        String name = "bb_migration_" + UUID.randomUUID().toString().replace("-", "");
        String scratchUrl = jdbcUrl.replaceFirst("/[^/?]+(?=\\?|$)", "/" + name);
        if (scratchUrl.equals(jdbcUrl)) {
            throw new IllegalStateException("TEST_DB_URL must include the PostgreSQL database name");
        }
        try (var admin = DriverManager.getConnection(jdbcUrl, username, password);
             var ddl = admin.createStatement()) {
            ddl.execute("CREATE DATABASE " + name + " TEMPLATE template0");
            try {
                operation.accept(new DriverManagerDataSource(scratchUrl, username, password));
            } finally {
                ddl.execute("DROP DATABASE " + name + " WITH (FORCE)");
            }
        }
    }
}
