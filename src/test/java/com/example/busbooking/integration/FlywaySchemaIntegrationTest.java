package com.example.busbooking.integration;

import com.example.busbooking.architecture.TableOwnership;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class FlywaySchemaIntegrationTest {
    @Value("${spring.datasource.url}") String jdbcUrl;
    @Value("${spring.datasource.username}") String username;
    @Value("${spring.datasource.password}") String password;

    @Test
    void installsOnlyModuleTablesAndCanRestartWithoutChanges() throws SQLException {
        withNewDatabase(source -> {
            var app = configure(source).load();
            app.migrate();
            var sql = new JdbcTemplate(source);
            assertThat(sql.queryForList("""
                    SELECT description FROM flyway_schema_history WHERE success ORDER BY installed_rank
                    """, String.class)).startsWith("identity", "catalogue", "core", "notification", "audit");
            assertThat(sql.queryForList("SELECT name FROM roles", String.class)).containsExactlyInAnyOrder("USER", "ADMIN");
            assertThat(sql.queryForObject("SELECT count(*) FROM users", Long.class)).isZero();
            assertThat(sql.queryForObject("SELECT count(*) FROM trips", Long.class)).isZero();
            assertThat(sql.queryForObject("""
                    SELECT count(*) FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = 'bookings' AND column_name LIKE 'notice%'
                    """, Long.class)).isZero();
            assertThat(sql.queryForObject("SELECT to_regclass('audit.audit_log') IS NOT NULL", Boolean.class)).isTrue();
            assertThat(sql.queryForList("""
                    SELECT tablename FROM pg_tables WHERE schemaname IN ('public', 'audit')
                    AND tablename <> 'flyway_schema_history'
                    """, String.class)).containsExactlyInAnyOrderElementsOf(TableOwnership.TABLE_OWNERS.keySet());
            app.validate();
            assertThat(app.migrate().migrationsExecuted).isZero();
        });
    }

    @Test
    void demoBookingsConsumeSeatsOnceAndMatchTripInventory() throws SQLException {
        withNewDatabase(source -> {
            var app = demoAt(source, 0);
            app.migrate();
            var sql = new JdbcTemplate(source);
            assertTimeline(sql);
            String inventory = """
                    SELECT count(*) FROM trips t
                    WHERE t.available_seats + COALESCE((
                        SELECT sum(quantity) FROM bookings b
                        WHERE b.trip_id = t.id AND b.status IN ('HELD', 'CONFIRMED')
                    ), 0) <> t.seat_capacity
                    """;
            long count = sql.queryForObject("SELECT count(*) FROM bookings", Long.class);
            assertThat(count).isPositive();
            assertThat(sql.queryForObject(inventory, Long.class)).isZero();
            assertThat(sql.queryForObject("""
                    SELECT count(*) FROM bookings WHERE total_amount <> quantity * unit_price
                    """, Long.class)).isZero();

            // Simulate a changed repeatable script in this disposable database.
            sql.update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version IS NULL");
            assertThat(app.migrate().migrationsExecuted).isEqualTo(2);
            assertThat(sql.queryForObject("SELECT count(*) FROM bookings", Long.class)).isEqualTo(count);
            assertThat(sql.queryForObject(inventory, Long.class)).isZero();
            assertThat(app.migrate().migrationsExecuted).isZero();
        });
    }

    private void assertTimeline(JdbcTemplate sql) {
        assertThat(sql.queryForObject("""
                SELECT count(*) FROM bookings b JOIN trips t ON t.id = b.trip_id JOIN users u ON u.id = b.user_id
                 WHERE b.booked_at < t.created_at OR b.booked_at >= t.departure_time
                    OR b.booked_at < (u.created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')
                    OR (b.status = 'REFUNDED') <> (b.refunded_at IS NOT NULL)
                    OR b.refunded_at <= (b.booked_at AT TIME ZONE 'Asia/Ho_Chi_Minh')
                """, Long.class)).isZero();
        assertThat(sql.queryForObject("SELECT count(*) FROM trips WHERE created_at > departure_time",
                Long.class)).isZero();
    }

    @Test
    void upgradesExistingDemoWithoutReplacingAccountsOrAdminSessions() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("5").load().migrate();
            var sql = new JdbcTemplate(source);
            sql.execute("""
                    INSERT INTO users (full_name,email,password,phone,role_id,email_verified,token_version)
                    SELECT 'Example', lower(name) || '@busbooking.local', 'hash', '0900000000', id, true, 7 FROM roles;
                    UPDATE users SET email = 'demo@busbooking.local' WHERE email = 'user@busbooking.local';
                    INSERT INTO refresh_tokens (token_hash,user_id,token_version,created_at,expires_at)
                    SELECT 'admin-test',id,token_version,now(),now()+interval '1 day'
                    FROM users WHERE email='admin@busbooking.local';
                    """);
            sql.execute(catalogueSql());
            sql.execute("""
                    UPDATE trips SET created_at = now() AT TIME ZONE 'Asia/Ho_Chi_Minh';
                    INSERT INTO bookings (booking_code,user_id,trip_id,passenger_name,passenger_phone,
                                          quantity,unit_price,total_amount,status,booked_at,refunded_at)
                    SELECT 'BK' || upper(substr(md5(u.email || ':' || t.id),1,16)),u.id,t.id,'Example','0900000000',
                           2,100,200,'REFUNDED',(now() AT TIME ZONE 'Asia/Ho_Chi_Minh') - interval '1 hour',
                           now() - interval '1 day'
                      FROM users u CROSS JOIN trips t
                     WHERE u.email='demo@busbooking.local' AND t.status='CANCELLED'
                       AND t.departure_time > (now() AT TIME ZONE 'Asia/Ho_Chi_Minh') LIMIT 1;
                    """);
            String admin = "SELECT row_to_json(u)::text AS account, row_to_json(r)::text AS session FROM users u JOIN refresh_tokens r ON r.user_id=u.id";
            var original = sql.queryForMap(admin);
            assertThat(configure(source).load().migrate().migrationsExecuted).isEqualTo(2);
            assertThat(sql.queryForMap(admin)).isEqualTo(original);
            assertTimeline(sql);
            assertThat(sql.queryForObject("SELECT count(*) FROM bookings", Long.class)).isOne();
            for (String update : java.util.List.of("total_amount=99", "refunded_at=NULL",
                    "refunded_at=(booked_at AT TIME ZONE 'Asia/Ho_Chi_Minh') - interval '1 second'",
                    "status='CONFIRMED'", "hold_expires_at=booked_at",
                    "status='HELD', refunded_at=NULL")) {
                assertThatThrownBy(() -> sql.update("UPDATE bookings SET " + update))
                        .as(update).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            }
            assertThat(sql.queryForObject("""
                    SELECT tgenabled='O' FROM pg_trigger WHERE tgrelid='users'::regclass
                      AND tgname='trg_users_updated_at'
                    """, Boolean.class)).isTrue();
        });
    }

    private String catalogueSql() {
        try {
            return new org.springframework.core.io.ClassPathResource("db/catalogue/R__demo_catalogue.sql")
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private Flyway demoAt(DataSource source, int days) {
        return configure(source).locations("classpath:db/migration", "classpath:db/catalogue", "classpath:db/seed")
                .initSql("SET busbooking.demo_time = '" + java.time.LocalDate.of(2026, 12, 13).plusDays(days)
                        + " 12:00:00'").load();
    }

    @Test
    void laterSeedWindowsOnlyExtendTheScheduleAndRespectEdits() throws SQLException {
        withNewDatabase(source -> {
            demoAt(source, 0).migrate();
            var sql = new JdbcTemplate(source);
            long id = sql.queryForObject("SELECT min(id) FROM trips WHERE status = 'SCHEDULED'", Long.class);
            sql.update("UPDATE trips SET price = 123456, status = 'CANCELLED' WHERE id = ?", id);
            sql.update("UPDATE vehicles SET seat_capacity = 22 WHERE seat_capacity = 40");
            for (int days : new int[]{1, 7, 30}) {
                var lastDay = sql.queryForObject("SELECT max(departure_time)::date FROM trips", java.sql.Date.class);
                long previous = sql.queryForObject("SELECT count(*) FROM trips", Long.class);
                sql.update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version IS NULL");
                demoAt(source, days).migrate();
                assertThat(sql.queryForObject("SELECT count(*) FROM trips WHERE departure_time::date <= ?",
                        Long.class, lastDay)).isEqualTo(previous);
                assertThat(sql.queryForObject("SELECT count(*) FROM trips WHERE departure_time::date > ?",
                        Long.class, lastDay)).isPositive();
                assertThat(sql.queryForObject("""
                        SELECT count(*) FROM trips t JOIN vehicles v ON t.vehicle_id = v.id
                        WHERE t.departure_time::date > ? AND t.seat_capacity <> v.seat_capacity
                        """, Long.class, lastDay)).isZero();
                assertThat(sql.queryForObject("""
                        SELECT count(*) FROM trips WHERE id = ? AND price = 123456 AND status = 'CANCELLED'
                        """, Long.class, id)).isOne();
                assertThat(sql.queryForObject("""
                        SELECT count(*) FROM trips t WHERE available_seats + COALESCE((
                            SELECT sum(quantity) FROM bookings WHERE trip_id = t.id AND status IN ('HELD','CONFIRMED')
                        ), 0) <> seat_capacity
                        """, Long.class)).isZero();
            }
        });
    }

    @Test
    void refusesAnIncompatibleHistoryWithoutInstallingOtherModules() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("1").load().migrate();
            var sql = new JdbcTemplate(source);
            sql.update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");
            Flyway app = configure(source).load();
            assertThatThrownBy(app::migrate).isInstanceOf(FlywayValidateException.class);
            assertThat(sql.queryForObject("SELECT to_regclass('public.locations') IS NULL", Boolean.class)).isTrue();
            assertThat(sql.queryForObject("SELECT count(*) FROM roles", Long.class)).isEqualTo(2);
        });
    }

    @Test
    void pendingTotpPreservesSessionsAndChangingTheActiveFactorRevokesOnce() throws SQLException {
        withNewDatabase(source -> {
            configure(source).load().migrate();
            var sql = new JdbcTemplate(source);
            sql.update("""
                    INSERT INTO users (full_name,email,password,phone,role_id,email_verified,token_version)
                    VALUES ('Test Admin','admin@example.test','fixture','0901234567',
                            (SELECT id FROM roles WHERE name = 'ADMIN'),TRUE,7)
                    """);
            sql.update("""
                    UPDATE users SET totp_pending_secret_encrypted = decode('0102','hex'),
                                     totp_pending_expires_at = now() + interval '5 minutes'
                    """);
            assertThat(sql.queryForObject("SELECT token_version FROM users", Integer.class)).isEqualTo(7);
            sql.update("""
                    UPDATE users SET totp_enabled = TRUE, totp_secret_encrypted = totp_pending_secret_encrypted,
                                     totp_pending_secret_encrypted = NULL, totp_pending_expires_at = NULL
                    """);
            assertThat(sql.queryForObject("SELECT token_version FROM users", Integer.class)).isEqualTo(8);
            sql.update("""
                    UPDATE users SET totp_enabled = FALSE, totp_secret_encrypted = NULL, token_version = token_version + 1
                    """);
            assertThat(sql.queryForObject("SELECT token_version FROM users", Integer.class)).isEqualTo(9);
        });
    }

    private org.flywaydb.core.api.configuration.FluentConfiguration configure(DataSource source) {
        return Flyway.configure().dataSource(source).placeholders(java.util.Map.of("app_role", username));
    }

    private void withNewDatabase(Consumer<DataSource> operation) throws SQLException {
        // Isolate the public schema, extension and migration history from the application tests.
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
