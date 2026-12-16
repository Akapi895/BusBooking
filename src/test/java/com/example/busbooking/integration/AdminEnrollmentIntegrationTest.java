package com.example.busbooking.integration;

import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"auth.rate-limit.login-account-limit=6", "auth.rate-limit.login-limit=30"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminEnrollmentIntegrationTest {
    private static final Instant START = Instant.parse("2026-12-13T01:00:00Z");
    private static final String PASSWORD = "VerifiedAdmin2026!";
    private static final String SETUP_CODE = "A1B2C3D4E5F6A1B2C3D4E5F6";
    private static final String REFRESH_COOKIE = "busbooking-refresh";
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordHasher passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean Clock clock;

    private final String email = "mfa-" + UUID.randomUUID() + "@example.test";
    private Long id;

    @BeforeEach
    void seedVerifiedUser() {
        atStep(0);
        id = jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,phone,role_id,status,email_verified)
                VALUES ('Admin Enrollment', ?, ?, '0901234567', (SELECT id FROM roles WHERE name = 'USER'),
                        'ACTIVE', TRUE) RETURNING id
                """, Long.class, email, passwords.hash(PASSWORD));
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE id = ?", id);
    }

    @Test
    void operatorGrantEnrollmentRecoveryAndRevocationAllInvalidateEarlierSessions() throws Exception {
        Session customer = login(null);
        setup(customer, PASSWORD).andExpect(status().isForbidden());

        operate("grant");
        assertOperationRecorded("admin.role_granted");
        assertRevoked(customer);
        Session setupSession = login(null);
        admin(setupSession).andExpect(status().isForbidden());
        mvc.perform(get("/api/bookings/1").header("Authorization", bearer(setupSession)))
                .andExpect(status().isForbidden());
        profile(setupSession).andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.twoFactorEnabled").value(false));
        setup(setupSession, "IncorrectPassword").andExpect(status().isUnauthorized());
        String initialSecret = json(setup(setupSession, PASSWORD).andExpect(status().isOk())).get("secret").asString();
        admin(setupSession).andExpect(status().isForbidden());
        String initialCode = code(initialSecret, 0);
        confirm(setupSession, initialCode).andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(REFRESH_COOKIE, 0));
        assertRevoked(setupSession);
        loginRequest(null).andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("TOTP_REQUIRED"));
        loginRequest(initialCode).andExpect(status().isUnauthorized());

        atStep(2);
        Session enrolled = login(code(initialSecret, 2));
        admin(enrolled).andExpect(status().isOk());
        profile(enrolled).andExpect(jsonPath("$.twoFactorEnabled").value(true));
        mvc.perform(post("/api/auth/2fa/disable").header("Authorization", bearer(enrolled)))
                .andExpect(status().isForbidden());

        operate("recover");
        assertOperationRecorded("admin.totp_recovered");
        assertRevoked(enrolled);
        Session recoverySession = login(null);
        admin(recoverySession).andExpect(status().isForbidden());
        String recoveredSecret = json(setup(recoverySession, PASSWORD).andExpect(status().isOk())).get("secret").asString();
        assertThat(recoveredSecret).isNotEqualTo(initialSecret);
        confirm(recoverySession, code(recoveredSecret, 2)).andExpect(status().isNoContent());
        assertRevoked(recoverySession);

        int nextStep = 4;
        // Compare the factors at a time when their codes differ across the entire verification window.
        while (code(initialSecret, nextStep).equals(code(recoveredSecret, nextStep - 1))
                || code(initialSecret, nextStep).equals(code(recoveredSecret, nextStep))
                || code(initialSecret, nextStep).equals(code(recoveredSecret, nextStep + 1))) {
            nextStep++;
        }
        atStep(nextStep);
        loginRequest(code(initialSecret, nextStep)).andExpect(status().isUnauthorized());
        Session recovered = login(code(recoveredSecret, nextStep));
        admin(recovered).andExpect(status().isOk());

        operate("revoke");
        assertOperationRecorded("admin.role_revoked");
        assertRevoked(recovered);
        Session regularAgain = login(null);
        admin(regularAgain).andExpect(status().isForbidden());
        profile(regularAgain).andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.twoFactorEnabled").value(false));
    }

    @Test
    void passwordAloneCannotEnrolAnAuthenticator() throws Exception {
        operate("grant");
        Session admin = login(null);
        for (var body : java.util.List.of(Map.of("currentPassword", PASSWORD),
                Map.of("currentPassword", PASSWORD, "setupCode", "0".repeat(24)))) {
            enrol(admin, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("INVALID_VERIFICATION_CODE"));
        }
        jdbc.update("UPDATE users SET totp_setup_code_expires_at = ? WHERE id = ?", java.sql.Timestamp.from(START), id);
        setup(admin, PASSWORD).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT totp_pending_secret_encrypted IS NULL FROM users WHERE id = ?",
                Boolean.class, id)).isTrue();

        // Recovery issues a fresh code for an ADMIN that never enrolled, and enabling spends it.
        operate("recover");
        Session again = login(null);
        String secret = json(setup(again, PASSWORD).andExpect(status().isOk())).get("secret").asString();
        confirm(again, code(secret, 0)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT totp_setup_code_hash IS NULL FROM users WHERE id = ?",
                Boolean.class, id)).isTrue();
    }

    private ResultActions enrol(Session session, Map<String, String> body) throws Exception {
        return mvc.perform(post("/api/auth/2fa/setup").header("Authorization", bearer(session))
                .contentType(APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }

    @Test
    void limitsRepeatedEnrollmentAttemptsPerAccount() throws Exception {
        operate("grant");
        Session admin = login(null);
        for (int attempt = 0; attempt < 6; attempt++) {
            setup(admin, "IncorrectPassword").andExpect(status().isUnauthorized());
        }
        setup(admin, PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        admin(admin).andExpect(status().isForbidden());
    }

    @Test
    void auditSearchRequiresEnrolledAdminAndLimitsReturnedFields() throws Exception {
        String path = "/api/admin/audit-logs";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", bearer(login(null)))).andExpect(status().isForbidden());
        operate("grant");
        Session pending = login(null);
        mvc.perform(get(path).header("Authorization", bearer(pending))).andExpect(status().isForbidden());
        String secret = json(setup(pending, PASSWORD)).get("secret").asString();
        confirm(pending, code(secret, 0)).andExpect(status().isNoContent());
        atStep(2);
        String auth = bearer(login(code(secret, 2)));
        mvc.perform(get(path).header("Authorization", auth).param("size", "1")
                        .param("action", "admin.role_granted").param("outcome", "SUCCEEDED")
                        .param("subjectType", "user").param("subjectId", id.toString()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].changeRef").value("MFA-test"))
                .andExpect(jsonPath("$[0].eventId").isNotEmpty())
                .andExpect(jsonPath("$[0].metadata").doesNotExist())
                .andExpect(jsonPath("$[0].dbRole").doesNotExist());
        mvc.perform(get(path).header("Authorization", auth).param("size", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization", auth).param("actorId", id.toString())
                        .param("requestId", "missing-" + id))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));
    }

    @Test
    void auditRangeUsesEventTimeWithInclusiveStartAndExclusiveEnd() throws Exception {
        operate("grant");
        Session pending = login(null);
        String secret = json(setup(pending, PASSWORD)).get("secret").asString();
        confirm(pending, code(secret, 0)).andExpect(status().isNoContent());
        atStep(2);
        String auth = bearer(login(code(secret, 2)));
        String path = "/api/admin/audit-logs";
        String requestId = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO audit.audit_log(event_id, occurred_at, action, outcome, request_id)
                SELECT gen_random_uuid(), timestamptz '2026-12-13 00:00:00+07' + minutes * interval '1 minute',
                       'auth.login', 'SUCCEEDED', ?
                FROM generate_series(-1, 1) AS minutes
                """, requestId);
        String start = "2026-12-13T00:00:00+07:00";
        String end = "2026-12-12T17:01:00Z";
        mvc.perform(get(path).header("Authorization", auth).param("requestId", requestId)
                        .param("from", start).param("to", end).param("action", "auth.login"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].occurredAt").value("2026-12-12T17:00:00Z"));
        mvc.perform(get(path).header("Authorization", auth).param("requestId", requestId)
                        .param("from", start).param("page", "1").param("size", "1"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"))
                .andExpect(jsonPath("$[0].occurredAt").value("2026-12-12T17:00:00Z"));
        mvc.perform(get(path).header("Authorization", auth).param("requestId", requestId).param("to", start))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"));
        for (String invalid : new String[]{end, "2026-12-13T00:02:00+07:00", "invalid", "2026-12-13T00:00:00"}) {
            mvc.perform(get(path).header("Authorization", auth).param("from", invalid).param("to", end))
                    .andExpect(status().isBadRequest());
        }
    }

    private void operate(String action) throws Exception {
        // Use the same SQL block as psql. Bind fixture values through the transaction settings.
        String script = Files.readString(Path.of("deploy/admin-account.sql"));
        String operation = script.substring(script.indexOf("DO $admin_operation$"), script.lastIndexOf("COMMIT;"));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.queryForMap("""
                    SELECT set_config('busbooking.admin_action', ?, true) AS action,
                           set_config('busbooking.account_email', ?, true) AS account,
                           set_config('busbooking.change_ref', ?, true) AS change_ref,
                           set_config('busbooking.setup_code', ?, true) AS setup_code
                    """, action, email, "MFA-test", SETUP_CODE);
            jdbc.execute(operation);
        });
    }

    private void assertOperationRecorded(String action) {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit.audit_log
                WHERE subject_type = 'user' AND subject_id = ? AND action = ?
                  AND metadata::jsonb ->> 'change_ref' = 'MFA-test'
                """, Integer.class, id.toString(), action)).isOne();
    }

    private void assertRevoked(Session session) throws Exception {
        profile(session).andExpect(status().isUnauthorized());
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        mvc.perform(post("/api/auth/refresh").cookie(session.refresh(), csrf.getCookie("busbooking-csrf"))
                        .header("X-XSRF-TOKEN", json.readTree(csrf.getContentAsString()).get("token").asString()))
                .andExpect(status().isUnauthorized());
    }

    private Session login(String code) throws Exception {
        var response = loginRequest(code).andExpect(status().isOk()).andReturn().getResponse();
        return new Session(json.readTree(response.getContentAsString()).get("token").asString(),
                response.getCookie(REFRESH_COOKIE));
    }

    private ResultActions loginRequest(String code) throws Exception {
        var body = code == null ? Map.of("email", email, "password", PASSWORD)
                : Map.of("email", email, "password", PASSWORD, "totpCode", code);
        return mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }

    private ResultActions setup(Session session, String password) throws Exception {
        return mvc.perform(post("/api/auth/2fa/setup").header("Authorization", bearer(session))
                .contentType(APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("currentPassword", password, "setupCode", SETUP_CODE))));
    }

    private ResultActions confirm(Session session, String code) throws Exception {
        return mvc.perform(post("/api/auth/2fa/enable").header("Authorization", bearer(session))
                .contentType(APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("code", code))));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private ResultActions profile(Session session) throws Exception {
        return mvc.perform(get("/api/auth/me").header("Authorization", bearer(session)));
    }

    private ResultActions admin(Session session) throws Exception {
        return mvc.perform(get("/api/admin/locations").header("Authorization", bearer(session)));
    }

    private void atStep(int step) {
        doReturn(START.plusSeconds(30L * step)).when(clock).instant();
    }

    private static String code(String secret, int offset) {
        return Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(secret),
                START.getEpochSecond() / 30 + offset);
    }

    private static String bearer(Session session) {
        return "Bearer " + session.token();
    }

    private record Session(String token, Cookie refresh) { }
}
