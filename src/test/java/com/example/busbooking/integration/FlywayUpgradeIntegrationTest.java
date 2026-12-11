package com.example.busbooking.integration;

import org.flywaydb.core.Flyway;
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
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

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
    void upgradesV29AdminAccountWithoutLosingOwnershipAndRevokesOldSessions() throws SQLException {
        withNewDatabase(source -> {
            Flyway.configure().dataSource(source).target("16").load().migrate();
            new ResourceDatabasePopulator(new ClassPathResource("fixtures/v16-migration.sql")).execute(source);
            Flyway.configure().dataSource(source).target("29").load().migrate();
            var sql = new JdbcTemplate(source);
            Long id = sql.queryForObject("SELECT id FROM users WHERE email = 'upgrade-test@example.com'", Long.class);
            sql.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'SUPER_ADMIN'), token_version = 7, totp_enabled = TRUE, totp_secret_encrypted = ? WHERE id = ?", new byte[]{1,2,3}, id);
            sql.update("INSERT INTO refresh_tokens(token_hash, user_id, token_version, created_at, expires_at) VALUES (?, ?, 7, now(), now() + interval '7 days')", "a".repeat(64), id);
            var before = sql.queryForMap("SELECT password, email_verified, created_at FROM users WHERE id = ?", id);
            var latest = Flyway.configure().dataSource(source).load();
            assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);
            latest.validate();
            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("30");
            assertThat(sql.queryForList("SELECT name FROM roles", String.class)).containsExactlyInAnyOrder("ADMIN", "USER");
            assertThat(sql.queryForObject("SELECT r.name FROM users u JOIN roles r ON r.id = u.role_id WHERE u.id = ?", String.class, id)).isEqualTo("ADMIN");
            assertThat(sql.queryForObject("SELECT token_version FROM users WHERE id = ?", Integer.class, id)).isEqualTo(8);
            assertThat(sql.queryForObject("SELECT revoked_at IS NOT NULL FROM refresh_tokens WHERE user_id = ?", Boolean.class, id)).isTrue();
            assertThat(sql.queryForMap("SELECT password, email_verified, created_at FROM users WHERE id = ?", id)).isEqualTo(before);
            assertThat(sql.queryForObject("SELECT totp_enabled FROM users WHERE id = ?", Boolean.class, id)).isTrue();
            assertThat(sql.queryForObject("SELECT totp_secret_encrypted FROM users WHERE id = ?", byte[].class, id)).containsExactly(1,2,3);
            assertThat(sql.queryForObject("SELECT user_id FROM bookings WHERE booking_code = 'V16-FIXTURE'", Long.class)).isEqualTo(id);
            assertThat(sql.queryForObject("SELECT total_amount FROM bookings WHERE booking_code = 'V16-FIXTURE'", BigDecimal.class)).isEqualByComparingTo("300000.00");
            assertThat(sql.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = 'uk_users_single_super_admin'", Long.class)).isZero();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> sql.update("INSERT INTO roles(name) VALUES ('SUPER_ADMIN')"))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(latest.migrate().migrationsExecuted).isZero();
        });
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
