package com.example.busbooking.integration;

import com.example.busbooking.architecture.TableOwnership;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
                    """, String.class)).containsExactly("identity", "catalogue", "core", "notification", "audit",
                            "booking cancellation policy", "trip notice recovery", "catalogue revision",
                            "reservation search indexes", "notification claim index", "identity hardening",
                            "notification security alert", "notification notice throttle", "admin enrollment code");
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
    void rejectsInconsistentBookingAmountsAndTimestamps() throws SQLException {
        withNewDatabase(source -> {
            demoAt(source, 0).migrate();
            var sql = new JdbcTemplate(source);
            long id = sql.queryForObject("SELECT min(id) FROM bookings WHERE status = 'REFUNDED'", Long.class);
            for (String update : java.util.List.of("total_amount=99", "refunded_at=NULL",
                    "refunded_at=(booked_at AT TIME ZONE 'Asia/Ho_Chi_Minh') - interval '1 second'",
                    "status='CONFIRMED'", "hold_expires_at=booked_at",
                    "status='HELD', refunded_at=NULL")) {
                assertThatThrownBy(() -> sql.update("UPDATE bookings SET " + update + " WHERE id = ?", id))
                        .as(update).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            }
        });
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
    void v9AddsAdminIndexesWithoutReplacingPublicSearchIndexes() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("8").load().migrate();
            var latest = configure(source).target("9").load();
            assertThat(latest.migrate().migrationsExecuted).isOne();
            assertThat(new JdbcTemplate(source).queryForList("""
                    SELECT indexname FROM pg_indexes WHERE schemaname = 'public'
                    AND tablename IN ('bookings', 'trips')
                    """, String.class)).contains("idx_bookings_recent", "idx_bookings_status_recent",
                    "idx_trips_route_schedule", "idx_trips_vehicle", "idx_trips_schedule",
                    "idx_trips_bookable_departure", "idx_trips_bookable_route_departure");
            assertThat(latest.migrate().migrationsExecuted).isZero();
        });
    }

    @Test
    void v8SharesOnlyCommittedRevisionsWithOtherConnections() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("7").load().migrate();
            var sql = new JdbcTemplate(source);
            sql.update("INSERT INTO locations(name, province, address) VALUES ('A','B','C')");
            assertThat(configure(source).target("8").load().migrate().migrationsExecuted).isOne();
            var other = new JdbcTemplate(new DriverManagerDataSource(
                    ((DriverManagerDataSource) source).getUrl(), username, password));
            String revision = "SELECT trips || '/' || locations FROM catalogue_revision";
            new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(tx -> {
                sql.update("UPDATE locations SET name = 'D'");
                assertThat(sql.queryForObject(revision, String.class)).isEqualTo("1/1");
                assertThat(other.queryForObject(revision, String.class)).isEqualTo("0/0");
                tx.setRollbackOnly();
            });
            assertThat(other.queryForObject(revision, String.class)).isEqualTo("0/0");
            sql.update("UPDATE locations SET name = 'E'");
            assertThat(other.queryForObject(revision, String.class)).isEqualTo("1/1");
            sql.update("UPDATE routes SET status = 'ACTIVE'");
            sql.update("UPDATE vehicles SET status = 'ACTIVE'");
            sql.update("UPDATE bus_operators SET status = 'ACTIVE'");
            assertThat(other.queryForObject(revision, String.class)).isEqualTo("4/1");
        });
    }

    @Test
    void upgradeFromV5PreservesExistingBookingPolicy() throws SQLException {
        withNewDatabase(source -> {
            String[] locations = {"classpath:db/migration", "classpath:db/catalogue", "classpath:db/seed"};
            configure(source).locations(locations).target("5").load().migrate();
            var sql = new JdbcTemplate(source);
            var count = sql.queryForObject("SELECT count(*) FROM bookings", Long.class);
            assertThat(count).isPositive();
            var upgraded = configure(source).locations(locations).load();
            upgraded.migrate();
            assertThat(sql.queryForObject("SELECT count(*) FROM bookings WHERE cancellation_notice_minutes = 30",
                    Long.class)).isEqualTo(count);
            assertThat(upgraded.migrate().migrationsExecuted).isZero();
        });
    }

    @Test
    void v11KeepsExistingAccountsAndStartsTheirTotpCountersAtZero() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("10").load().migrate();
            var sql = new JdbcTemplate(source);
            var id = sql.queryForObject("""
                    INSERT INTO users (full_name, email, password, phone, role_id, email_verified)
                    VALUES ('Existing', 'existing@example.test', 'hash', '0901234567',
                            (SELECT id FROM roles WHERE name = 'ADMIN'), TRUE) RETURNING id
                    """, Long.class);
            assertThat(configure(source).target("11").load().migrate().migrationsExecuted).isOne();
            assertThat(sql.queryForObject("""
                    SELECT totp_failed_attempts = 0 AND totp_locked_until IS NULL FROM users WHERE id = ?
                    """, Boolean.class, id)).isTrue();
            assertThat(sql.queryForList("""
                    SELECT tgname FROM pg_trigger WHERE tgrelid = 'public.users'::regclass AND NOT tgisinternal
                    """, String.class)).contains("trg_users_guard_role", "trg_users_audit_role_change");
        });
    }

    @Test
    void migrationAndRestartDoNotRequeueTripNotices() throws SQLException {
        withNewDatabase(source -> {
            configure(source).target("6").load().migrate();
            var sql = new JdbcTemplate(source);
            var id = sql.queryForObject("""
                    INSERT INTO notification_jobs(kind, payload, attempts, created_at, next_attempt_at)
                    VALUES ('TRIP_CANCELLED', 'test', 8, now() - interval '8 days', now() + interval '1 day')
                    RETURNING id
                    """, Long.class);
            var app = configure(source).load();
            assertThat(app.migrate().migrationsExecuted).isEqualTo(8);
            assertThat(sql.queryForObject("SELECT to_regclass('public.idx_notification_jobs_claim_codes') IS NOT NULL",
                    Boolean.class)).isTrue();
            assertThat(sql.queryForObject("SELECT to_regclass('public.idx_notification_jobs_claim_other') IS NOT NULL",
                    Boolean.class)).isTrue();
            assertThat(sql.queryForObject("SELECT to_regclass('public.idx_notification_jobs_due') IS NULL",
                    Boolean.class)).isTrue();
            assertThat(sql.queryForList("SELECT * FROM public.retry_trip_notice(?)", id)).isEmpty();
            assertThat(sql.queryForObject("""
                    SELECT failed_at IS NULL AND attempts = 8 AND next_attempt_at > now()
                    FROM notification_jobs WHERE id = ?
                    """, Boolean.class, id)).isTrue();
            sql.update("UPDATE notification_jobs SET failed_at = now() WHERE id = ?", id);
            assertThat(app.migrate().migrationsExecuted).isZero();
            assertThat(sql.queryForObject("SELECT failed_at IS NOT NULL FROM notification_jobs WHERE id = ?",
                    Boolean.class, id)).isTrue();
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
