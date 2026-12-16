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
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** ADMIN session limits and TOTP lockout over HTTP. */
@SpringBootTest(properties = {"auth.rate-limit.login-account-limit=100", "auth.rate-limit.login-limit=100",
        "auth.rate-limit.verify-limit=100"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminSessionHardeningIntegrationTest {
    private static final Instant START = Instant.parse("2026-12-13T01:00:00Z");
    private static final String PASSWORD = "VerifiedAdmin2026!";
    private static final String REFRESH_COOKIE = "busbooking-refresh";
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordHasher passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean Clock clock;

    private final String email = "hardening-" + UUID.randomUUID() + "@example.test";
    private Long id;
    private String secret;

    @BeforeEach
    void enrolledAdmin() throws Exception {
        at(START);
        id = jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,phone,role_id,status,email_verified)
                VALUES ('Hardening Admin', ?, ?, '0901234567', (SELECT id FROM roles WHERE name = 'USER'),
                        'ACTIVE', TRUE) RETURNING id
                """, Long.class, email, passwords.hash(PASSWORD));
        grantAdmin();
        String pending = token(loginRequest(null).andExpect(status().isOk()));
        secret = json.readTree(mvc.perform(post("/api/auth/2fa/setup").header("Authorization", "Bearer " + pending)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("currentPassword", PASSWORD, "setupCode", "A1B2C3D4E5F6A1B2C3D4E5F6"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("secret").asString();
        mvc.perform(post("/api/auth/2fa/enable").header("Authorization", "Bearer " + pending)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("code", code(START)))))
                .andExpect(status().isNoContent());
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE id = ?", id);
    }

    @Test
    void fiveWrongCodesLockTotpLoginsForAnHourEvenForTheCorrectCode() throws Exception {
        Instant now = START.plusSeconds(60);
        at(now);
        String wrong = wrongCode(now);
        for (int attempt = 0; attempt < 4; attempt++) {
            loginRequest(wrong).andExpect(status().isUnauthorized());
        }
        // A correct code before the limit resets the counter.
        loginRequest(code(now)).andExpect(status().isOk());
        assertThat(failedAttempts()).isZero();

        now = now.plusSeconds(60);
        at(now);
        wrong = wrongCode(now);
        for (int attempt = 0; attempt < 5; attempt++) {
            loginRequest(wrong).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        }
        loginRequest(code(now)).andExpect(status().isUnauthorized());
        // The UI still learns that a code is needed.
        loginRequest(null).andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("TOTP_REQUIRED"));
        assertThat(auditCount("auth.totp_locked", "user", id.toString())).isOne();
        assertThat(loginDenials("totp_locked")).isOne();
        assertThat(loginDenials("totp_locked_out")).isOne();

        at(now.plus(Duration.ofMinutes(59)));
        loginRequest(code(now.plus(Duration.ofMinutes(59)))).andExpect(status().isUnauthorized());

        Instant later = now.plus(Duration.ofHours(1)).plusSeconds(30);
        at(later);
        loginRequest(code(later)).andExpect(status().isOk());
        assertThat(failedAttempts()).isZero();
    }

    @Test
    void adminSessionEndsAfterThirtyIdleMinutesAndAtMostTwelveHoursAfterLogin() throws Exception {
        Instant login = START.plusSeconds(60);
        at(login);
        var response = loginRequest(code(login)).andExpect(status().isOk()).andReturn().getResponse();
        Cookie refresh = response.getCookie(REFRESH_COOKIE);
        assertThat(refresh.getMaxAge()).isEqualTo((int) Duration.ofHours(12).toSeconds());

        at(login.plus(Duration.ofMinutes(29)));
        var rotated = refresh(refresh).andExpect(status().isOk()).andReturn().getResponse().getCookie(REFRESH_COOKIE);
        // The absolute limit is kept across rotations.
        assertThat(rotated.getMaxAge()).isEqualTo((int) Duration.ofHours(12).minusMinutes(29).toSeconds());

        at(login.plus(Duration.ofMinutes(29 + 31)));
        refresh(rotated).andExpect(status().isUnauthorized());
        assertThat(auditCount("auth.token_refreshed", "user", id.toString(), "idle_timeout")).isOne();
    }

    private void grantAdmin() {
        String script;
        try { script = Files.readString(Path.of("deploy/admin-account.sql")); }
        catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        String operation = script.substring(script.indexOf("DO $admin_operation$"), script.lastIndexOf("COMMIT;"));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.queryForMap("""
                    SELECT set_config('busbooking.admin_action', 'grant', true) AS action,
                           set_config('busbooking.account_email', ?, true) AS account,
                           set_config('busbooking.change_ref', 'WP-test', true) AS change_ref,
                           set_config('busbooking.setup_code', 'A1B2C3D4E5F6A1B2C3D4E5F6', true) AS setup_code
                    """, email);
            jdbc.execute(operation);
        });
    }

    private ResultActions loginRequest(String code) throws Exception {
        var body = code == null ? Map.of("email", email, "password", PASSWORD)
                : Map.of("email", email, "password", PASSWORD, "totpCode", code);
        return mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }

    private ResultActions refresh(Cookie refresh) throws Exception {
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        return mvc.perform(post("/api/auth/refresh").cookie(refresh, csrf.getCookie("busbooking-csrf"))
                .header("X-XSRF-TOKEN", json.readTree(csrf.getContentAsString()).get("token").asString()));
    }

    private String token(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("token").asString();
    }

    private int failedAttempts() {
        return jdbc.queryForObject("SELECT totp_failed_attempts FROM users WHERE id = ?", Integer.class, id);
    }

    private int auditCount(String action, String subjectType, String subjectId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit.audit_log WHERE action = ? AND subject_type = ? AND subject_id = ?
                """, Integer.class, action, subjectType, subjectId);
    }

    private int auditCount(String action, String subjectType, String subjectId, String reason) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit.audit_log
                WHERE action = ? AND subject_type = ? AND subject_id = ? AND metadata ->> 'reason' = ?
                """, Integer.class, action, subjectType, subjectId, reason);
    }

    private int loginDenials(String reason) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit.audit_log
                WHERE action = 'auth.login' AND outcome = 'DENIED' AND subject_id = ? AND metadata ->> 'reason' = ?
                """, Integer.class, accountRef(), reason);
    }

    /** Same pseudonym as AccountRef: first 12 hex digits of SHA-256 of the normalized email. */
    private String accountRef() {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(email.toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void at(Instant instant) {
        doReturn(instant).when(clock).instant();
    }

    private String code(Instant at) {
        return Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(secret), at.getEpochSecond() / 30);
    }

    /** A six-digit code outside the whole verification window around {@code at}. */
    private String wrongCode(Instant at) {
        long step = at.getEpochSecond() / 30;
        byte[] key = Rfc6238TotpProvider.decodeBase32(secret);
        Set<String> valid = Set.of(Rfc6238TotpProvider.generateCode(key, step - 1),
                Rfc6238TotpProvider.generateCode(key, step), Rfc6238TotpProvider.generateCode(key, step + 1));
        for (int candidate = 0; ; candidate++) {
            String code = String.format("%06d", candidate);
            if (!valid.contains(code)) return code;
        }
    }
}
