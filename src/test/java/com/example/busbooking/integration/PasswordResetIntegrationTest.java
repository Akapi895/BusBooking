package com.example.busbooking.integration;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.notification.internal.EmailVerificationSender;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.notification.internal.PasswordResetSender;
import com.example.busbooking.identity.internal.application.PasswordResetService;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"auth.rate-limit.resend-limit=500", "auth.rate-limit.verify-limit=500"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PasswordResetIntegrationTest {
    private static final String EMAIL = "reset.phase2.hoang@example.com";
    @Autowired AuthService auth;
    @Autowired EmailVerificationService verification;
    @Autowired PasswordResetService reset;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean EmailVerificationSender verificationSender;
    @MockitoBean PasswordResetSender resetSender;
    private final Map<String, String> verifyCodes = new ConcurrentHashMap<>();
    private final Map<String, String> resetCodes = new ConcurrentHashMap<>();

    @BeforeEach
    void setup() {
        cleanup();
        doAnswer(call -> { verifyCodes.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(verificationSender).send(anyString(), anyString(), any(), any());
        doAnswer(call -> { resetCodes.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(resetSender).send(anyString(), anyString(), any(), any());
    }

    @AfterEach
    void cleanup() { jdbc.update("DELETE FROM users WHERE email LIKE 'reset.phase2.%@example.com'"); }

    @Test
    void codeResetsPasswordOnceAndRevokesEarlierTokens() throws Exception {
        String oldToken = verifiedLogin();
        reset.request(EMAIL);
        String code = resetCodes.get(EMAIL);
        String wrong = code.equals("00000000") ? "11111111" : "00000000";

        assertThatThrownBy(() -> reset.reset(EMAIL, wrong, "NewPassword456!")).isInstanceOf(InvalidVerificationCodeException.class);
        reset.reset(EMAIL, code, "NewPassword456!");

        assertThatThrownBy(() -> reset.reset(EMAIL, code, "Another789xyz!")).isInstanceOf(InvalidVerificationCodeException.class);
        assertThatThrownBy(() -> auth.login(new LoginCommand(EMAIL, "BusTrip2026!"))).isInstanceOf(InvalidCredentialsException.class);
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + oldToken)).andExpect(status().isUnauthorized());
        String fresh = auth.login(new LoginCommand(EMAIL, "NewPassword456!")).token().value();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + fresh)).andExpect(status().isOk());
    }

    @Test
    void codeLocksAfterFiveWrongAttemptsAndResendHasACooldown() {
        verifiedLogin();
        reset.request(EMAIL);
        String code = resetCodes.get(EMAIL);
        String wrong = code.equals("00000000") ? "11111111" : "00000000";
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> reset.reset(EMAIL, wrong, "NewPassword456!")).isInstanceOf(InvalidVerificationCodeException.class);
        }
        assertThatThrownBy(() -> reset.reset(EMAIL, code, "NewPassword456!")).isInstanceOf(InvalidVerificationCodeException.class);
        reset.request(EMAIL);
        verify(resetSender, times(1)).send(eq(EMAIL), anyString(), any(), any());
    }

    @Test
    void cooldownKeepsTheSamePublicResponseAndTheOriginalCode() throws Exception {
        verifiedLogin();
        String first = requestCode(EMAIL);
        String code = resetCodes.get(EMAIL);
        assertThat(requestCode(EMAIL)).isEqualTo(first);
        assertThat(requestCode("reset.phase2.absent@example.com")).isEqualTo(first);
        verify(resetSender, times(1)).send(eq(EMAIL), anyString(), any(), any());
        reset.reset(EMAIL, code, "NewPassword456!");
    }

    private String requestCode(String email) throws Exception {
        return mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isAccepted()).andExpect(header().doesNotExist("Retry-After"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void ineligibleAccountsGetTheSameAcceptedResponseAndNoEmail() throws Exception {
        auth.register(new RegisterCommand("Hoang", "reset.phase2.inactive@example.com", "BusTrip2026!", "0901234567"));
        jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE email = 'reset.phase2.inactive@example.com'");
        for (String email : new String[] {"reset.phase2.inactive@example.com", "reset.phase2.nobody@example.com"}) {
            mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\"}")).andExpect(status().isAccepted());
        }
        verifyNoInteractions(resetSender);
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"reset.phase2.nobody@example.com\",\"code\":\"12345678\",\"newPassword\":\"NewPassword456!\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_VERIFICATION_CODE"));
    }

    /** Someone registers the victim's address first; the mailbox owner takes it back through password reset. */
    @Test
    void unverifiedPreRegistrationIsTakenOverByTheMailboxOwner() throws Exception {
        String victim = "reset.phase2.victim@example.com";
        auth.register(new RegisterCommand("Attacker", victim, "AttackerPass2026!", "0901234567"));
        String attackerVerifyCode = verifyCodes.get(victim);
        assertThat(auth.register(new RegisterCommand("Victim", victim, "VictimPass2026!", "0907654321"))).isEmpty();

        requestCode(victim);
        String code = resetCodes.get(victim);
        assertThat(code).isNotNull();
        mvc.perform(post("/api/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + victim + "\",\"code\":\"" + code
                                + "\",\"newPassword\":\"VictimPass2026!\"}"))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT email_verified FROM users WHERE email = ?", Boolean.class, victim)).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM email_verifications v JOIN users u ON u.id = v.user_id WHERE u.email = ?
                """, Integer.class, victim)).isZero();
        assertThatThrownBy(() -> auth.login(new LoginCommand(victim, "AttackerPass2026!")))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> verification.verify(new VerifyEmailCommand(victim, attackerVerifyCode, "AttackerPass2026!")))
                .isInstanceOf(InvalidVerificationCodeException.class);
        String token = auth.login(new LoginCommand(victim, "VictimPass2026!")).token().value();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void unverifiedAccountsArePurgedAfterSevenDaysOnly() {
        String insert = """
                INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified, created_at)
                VALUES ('Hoang', ?, 'hash', '0901234567', (SELECT id FROM roles WHERE name = 'USER'), 'ACTIVE', ?,
                        now() - CAST(? AS interval))
                """;
        jdbc.update(insert, "reset.phase2.stale@example.com", false, "8 days");
        jdbc.update(insert, "reset.phase2.recent@example.com", false, "6 days");
        jdbc.update(insert, "reset.phase2.verified@example.com", true, "30 days");

        auth.deleteStaleUnverifiedAccounts();

        assertThat(jdbc.queryForList("SELECT email FROM users WHERE email LIKE 'reset.phase2.%@example.com'", String.class))
                .containsExactlyInAnyOrder("reset.phase2.recent@example.com", "reset.phase2.verified@example.com");
    }

    private String verifiedLogin() {
        auth.register(new RegisterCommand("Hoang", EMAIL, "BusTrip2026!", "0901234567"));
        verification.verify(new VerifyEmailCommand(EMAIL, verifyCodes.get(EMAIL), "BusTrip2026!"));
        return auth.login(new LoginCommand(EMAIL, "BusTrip2026!")).token().value();
    }
}
