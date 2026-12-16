package com.example.busbooking.integration;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.security.AuthenticatedPrincipal;
import com.example.busbooking.identity.internal.security.CurrentUserLoader;
import com.example.busbooking.identity.internal.domain.EmailNotVerifiedException;
import com.example.busbooking.notification.internal.EmailVerificationSender;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.security.JwtAuthenticationFilter;
import com.example.busbooking.identity.internal.security.JwtService;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.persistence.RefreshTokenRepositoryAdapter;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.application.TotpService;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class JwtAuthIntegrationTest {
    private static final String EMAIL = "jwt.phase2.hoang@example.com";
    @Autowired private AuthService auth;
    @Autowired private EmailVerificationService verification;
    @Autowired private UserRepository users;
    @Autowired private JwtService jwt;
    @Autowired private TokenProvider tokenProvider;
    @Autowired private CurrentUserLoader loader;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ApplicationContext context;
    @MockitoBean private EmailVerificationSender sender;
    @MockitoSpyBean private RefreshTokenRepositoryAdapter refreshTokens;
    @Autowired private TotpService totp;
    @MockitoSpyBean private Clock clock;
    private final AtomicReference<String> otp = new AtomicReference<>();

    @BeforeEach
    void setup() {
        cleanup();
        doAnswer(invocation -> {
            otp.set(invocation.getArgument(1));
            return null;
        }).when(sender).send(eq(EMAIL), anyString(), any(), any());
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE email LIKE 'jwt.phase2.%@example.com'");
        SecurityContextHolder.clearContext();
    }

    @Test
    void productionWiringIssuesRealJwtOnlyAfterEmailVerification() {
        var registered = auth.register(registration()).orElseThrow();
        assertThat(registered.emailVerified()).isFalse();
        assertThatThrownBy(() -> auth.login(login())).isInstanceOf(EmailNotVerifiedException.class);
        verification.verify(new VerifyEmailCommand(EMAIL, otp.get(), "BusTrip2026!"));
        var result = auth.login(login());
        assertThat(tokenProvider).isSameAs(jwt);
        assertThat(jwt.verify(result.token().value()).userId()).isEqualTo(registered.id());
        assertThat(result.token().expiresInSeconds()).isEqualTo(900);
        assertThat(users.findById(registered.id()).orElseThrow().getPasswordHash()).startsWith("$sha256-bcrypt$$2a$10$");
    }

    @Test
    void filterUsesDatabaseIdentityAndAppliesRoleChangesToTheSameToken() throws Exception {
        String token = verifiedToken();
        assertThat(authenticate(token).role()).isEqualTo(RoleName.USER);
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE email = ?", EMAIL);
        var principal = authenticate(token);
        assertThat(principal.role()).isEqualTo(RoleName.ADMIN);
        assertThat(principal.email()).isEqualTo(EMAIL);
    }

    @Test
    void logoutRevokesEarlierTokensButNotLaterLogins() throws Exception {
        String before = verifiedToken();
        var principal = authenticate(before);
        auth.logout(principal.userId());
        assertDenied(before);
        String after = auth.login(login()).token().value();
        assertThat(authenticate(after).userId()).isEqualTo(principal.userId());
        assertThat(jwt.verify(after).tokenVersion()).isEqualTo(1);
    }

    @Test
    void validTokenCannotAuthenticateAfterAccountIsDisabled() throws Exception {
        String token = verifiedToken();
        jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE email = ?", EMAIL);
        assertDenied(token);
        assertThatThrownBy(() -> auth.login(login())).isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void validTokenCannotAuthenticateAfterAccountDeletion() throws Exception {
        String token = verifiedToken();
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
        assertDenied(token);
        assertThat(jwt.verify(token).userId()).isPositive(); // Cryptographic validity is not account eligibility.
    }

    @Test
    void validTokenCannotAuthenticateAfterEmailVerificationIsRevoked() throws Exception {
        String token = verifiedToken();
        jdbc.update("UPDATE users SET email_verified = FALSE WHERE email = ?", EMAIL);
        assertDenied(token);
    }

    @Test
    void changingTheStoredEmailIsReflectedWithoutTrustingTokenClaims() throws Exception {
        String token = verifiedToken();
        jdbc.update("UPDATE users SET email = 'jwt.phase2.changed@example.com' WHERE email = ?", EMAIL);
        assertThat(authenticate(token).email()).isEqualTo("jwt.phase2.changed@example.com");
    }

    @Test
    void filterIsNotAutoRegisteredAsAServletOrSecurityBean() {
        assertThat(context.getBeansOfType(JwtAuthenticationFilter.class)).isEmpty();
        assertThat(context.getBeansOfType(AuthService.class)).hasSize(1);
        assertThat(context.getBeansOfType(TokenProvider.class)).hasSize(1);
    }

    @Test
    void replacingAnExistingFactorKeepsItEnabledUntilTheNewCodeIsVerified() {
        doReturn(Instant.parse("2026-12-11T00:00:00Z")).when(clock).instant();
        String token = verifiedToken();
        long id = jwt.verify(token).userId();
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", id);
        issueSetupCode(id);
        var enrollment = totp.setup(id, 0, login().password(), null, "A1B2C3D4E5F6A1B2C3D4E5F6");
        totp.enable(id, 0, totpCode(enrollment.secret(), 0));

        assertThatThrownBy(() -> totp.setup(id, 1, null, null, null)).isInstanceOf(InvalidCredentialsException.class);
        byte[] active = jdbc.queryForObject("SELECT totp_secret_encrypted FROM users WHERE id = ?", byte[].class, id);
        var replacement = totp.setup(id, 1, login().password(), totpCode(enrollment.secret(), 1), null);

        assertThat(jdbc.queryForObject("SELECT totp_enabled FROM users WHERE id = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT totp_secret_encrypted FROM users WHERE id = ?", byte[].class, id))
                .containsExactly(active);
        assertThatThrownBy(() -> auth.login(login()))
                .isInstanceOf(com.example.busbooking.identity.internal.domain.TotpRequiredException.class);
        totp.enable(id, 1, totpCode(replacement.secret(), 0));
        assertThat(jdbc.queryForObject("SELECT totp_pending_secret_encrypted IS NULL FROM users WHERE id = ?",
                Boolean.class, id)).isTrue();
        assertThat(auth.login(new LoginCommand(EMAIL, login().password(), totpCode(replacement.secret(), 1))).token())
                .isNotNull();
    }

    @Test
    void refreshRollsBackFailedReplacementAndRetainsTheOriginalExpiry() throws Exception {
        long id = jwt.verify(verifiedToken()).userId();
        var original = auth.login(login()).refreshToken();
        var expiry = Timestamp.from(clock.instant().plusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        jdbc.update("UPDATE refresh_tokens SET expires_at = ? WHERE user_id = ?", expiry, id);

        doThrow(new IllegalStateException("Simulated write failure")).doCallRealMethod()
                .when(refreshTokens).save(anyString(), eq(id), anyInt(), any(), any());
        assertThatThrownBy(() -> auth.refresh(original.value())).hasMessageContaining("Simulated write failure");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NOT NULL",
                Long.class, id)).isZero();

        var rotated = auth.refresh(original.value());
        assertThat(rotated.refreshToken().expiresInSeconds()).isBetween(1L, 120L);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT expires_at) FROM refresh_tokens WHERE user_id = ?",
                Long.class, id)).isEqualTo(1L);

        assertThatThrownBy(() -> auth.refresh(original.value())).isInstanceOf(InvalidCredentialsException.class);
        assertDenied(rotated.token().value());

        // A replay from an already revoked session does not revoke a later login.
        var later = auth.login(login());
        assertThatThrownBy(() -> auth.refresh(original.value())).isInstanceOf(InvalidCredentialsException.class);
        assertThat(jwt.verify(later.token().value()).tokenVersion()).isEqualTo(
                users.findById(id).orElseThrow().getTokenVersion());
    }

    @Test
    void cleanupRemovesExpiredTokensAndRetainsActiveOnes() {
        long id = jwt.verify(verifiedToken()).userId();
        var expired = clock.instant().minusSeconds(60);
        jdbc.update("UPDATE refresh_tokens SET created_at = ?, expires_at = ? WHERE user_id = ?",
                Timestamp.from(expired.minusSeconds(60)), Timestamp.from(expired), id);
        auth.login(login());
        auth.expireRefreshTokens();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, id))
                .isEqualTo(1L);
    }

    private String totpCode(String secret, long offset) {
        long step = Math.floorDiv(clock.instant().getEpochSecond(), 30) + offset;
        return Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(secret), step);
    }

    private String verifiedToken() {
        auth.register(registration());
        verification.verify(new VerifyEmailCommand(EMAIL, otp.get(), "BusTrip2026!"));
        return auth.login(login()).token().value();
    }

    private AuthenticatedPrincipal authenticate(String token) throws Exception {
        var captured = new AtomicReference<AuthenticatedPrincipal>();
        var response = new MockHttpServletResponse();
        filter().doFilter(request(token), response, (request, res) -> {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            var principal = (AuthenticatedPrincipal) authentication.getPrincipal();
            assertThat(authentication.getAuthorities()).extracting("authority")
                    .containsExactly("ROLE_" + principal.role().name());
            assertThat(authentication.getCredentials()).isNull();
            captured.set(principal);
        });
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(captured.get()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        return captured.get();
    }

    private void assertDenied(String token) throws Exception {
        var response = new MockHttpServletResponse();
        filter().doFilter(request(token), response, (request, res) -> { throw new AssertionError("Controller reached"); });
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private JwtAuthenticationFilter filter() {
        return new JwtAuthenticationFilter(jwt, loader, (request, response, failure) -> response.setStatus(401));
    }

    private MockHttpServletRequest request(String token) {
        var request = new MockHttpServletRequest("GET", "/fixture/protected");
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    private RegisterCommand registration() {
        return new RegisterCommand("Nguyễn Văn Huy Hoàng", EMAIL, "BusTrip2026!", "0901234567");
    }

    private LoginCommand login() { return new LoginCommand(EMAIL, "BusTrip2026!"); }
    private void issueSetupCode(long userId) {
        jdbc.update("""
                UPDATE users SET totp_setup_code_hash = encode(sha256(convert_to('A1B2C3D4E5F6A1B2C3D4E5F6', 'UTF8')), 'hex'),
                                 totp_setup_code_expires_at = now() + interval '1 day' WHERE id = ?
                """, userId);
    }
}
