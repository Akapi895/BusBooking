package com.example.busbooking.audit.internal;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.catalogue.internal.application.OperatorService;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.catalogue.internal.application.SaveOperatorCommand;
import com.example.busbooking.catalogue.internal.domain.OperatorStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/** An audited change and its audit event commit together: if the event cannot be written, nothing changes. */
@SpringBootTest
@ActiveProfiles("test")
class AuditFailureRollsBackChangeIntegrationTest {
    @MockitoBean AuditRecorder audit;
    @Autowired OperatorService operators;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate jdbc;
    final String name = "Audit rollback " + UUID.randomUUID().toString().substring(0, 8);

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM bus_operators WHERE name LIKE 'Audit rollback %'");
        jdbc.update("DELETE FROM users WHERE email LIKE 'audit-rollback-%@example.test'");
    }

    @Test
    void operatorDeactivationRollsBackWhenItsAuditEventFails() {
        Long id = jdbc.queryForObject("""
                INSERT INTO bus_operators (name, address, phone, email, status) VALUES (?, 'Address', '0901234567',
                       ?, 'ACTIVE') RETURNING id
                """, Long.class, name, UUID.randomUUID() + "@operator.example");
        doThrow(new IllegalStateException("audit log unavailable")).when(audit).record(any());
        String email = jdbc.queryForObject("SELECT email FROM bus_operators WHERE id = ?", String.class, id);

        assertThatThrownBy(() -> operators.update(id, new SaveOperatorCommand(name, "Address", "0901234567", email,
                OperatorStatus.INACTIVE))).isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.queryForObject("SELECT status FROM bus_operators WHERE id = ?", String.class, id))
                .isEqualTo("ACTIVE");
    }

    @Test
    void loginIssuesNoSessionWhenItsAuditEventFails() {
        String email = "audit-rollback-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        Long userId = jdbc.queryForObject("""
                INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified)
                VALUES ('Audit Rollback', ?, ?, '0901234567', (SELECT id FROM roles WHERE name = 'USER'), 'ACTIVE', TRUE)
                RETURNING id
                """, Long.class, email, KNOWN_HASH);
        doThrow(new IllegalStateException("audit log unavailable")).when(audit).record(any());

        assertThatThrownBy(() -> auth.login(new LoginCommand(email, KNOWN_PASSWORD, null)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, userId))
                .isZero();
    }

    // SHA-256 + BCrypt hash of "matkhau123", the password of the development seed accounts.
    static final String KNOWN_PASSWORD = "matkhau123";
    static final String KNOWN_HASH = "$sha256-bcrypt$$2a$10$f6wGWGvkyd4J4VyepINhMuQ3LwUHv9GDDIYAWq6Z2WgDDDZ15f7ke";
}
