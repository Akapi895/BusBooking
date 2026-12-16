package com.example.busbooking.api;

import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitFilter;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.notification.internal.EmailDeliveryException;
import com.example.busbooking.notification.internal.EmailVerificationSender;
import com.example.busbooking.identity.internal.security.JwtAuthenticationFilter;
import com.example.busbooking.identity.internal.security.JwtProperties;
import com.example.busbooking.identity.internal.security.JwtService;
import com.example.busbooking.identity.internal.persistence.UserRepositoryAdapter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.test.web.servlet.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.context.ApplicationContext;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "auth.rate-limit.register-limit=500", "auth.rate-limit.login-limit=500", "auth.rate-limit.login-account-limit=500",
        "auth.rate-limit.verify-limit=500", "auth.rate-limit.resend-limit=500",
        "auth.cors.allowed-origins=https://client.example", "auth.session-cookie.secure=true"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(AuthHttpIntegrationTest.FixtureController.class)
class AuthHttpIntegrationTest {
    private static final String EMAIL = "http.phase3.hoang@example.com";
    private static final String REFRESH_COOKIE = "__Host-busbooking-refresh";
    private static final String CSRF_COOKIE = "__Host-busbooking-csrf";
    private static final String CSRF_HEADER = "X-XSRF-TOKEN";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired JwtProperties jwtProperties;
    @Autowired FilterChainProxy securityChain;
    @Autowired ApplicationContext context;
    @MockitoBean EmailVerificationSender sender;
    @MockitoSpyBean UserRepositoryAdapter users;
    @MockitoSpyBean AuthService auth;
    private final AtomicReference<String> otp = new AtomicReference<>();

    @BeforeEach
    void setup() {
        cleanup();
        doAnswer(invocation -> { otp.set(invocation.getArgument(1)); return null; })
                .when(sender).send(anyString(), anyString(), any(), any());
    }

    @AfterEach
    void cleanup() { jdbc.update("DELETE FROM users WHERE email LIKE 'http.phase3.%@example.com'"); }

    @Test
    void registersVerifiesLogsInAndReadsOwnProfileWithoutCreatingSession() throws Exception {
        var registered = register().andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(header().string("Cache-Control", containsString("no-store"))).andReturn();
        assertThat(registered.getRequest().getSession(false)).isNull();
        postJson("/api/auth/login", Map.of("email", EMAIL, "password", "WrongPassword123")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        postJson("/api/auth/login", loginBody()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("EMAIL_NOT_VERIFIED"));
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        var login = postJson("/api/auth/login", loginBody()).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.refreshExpiresIn").value(604800))
                .andExpect(jsonPath("$.user.emailVerified").value(true)).andReturn();
        String token = json.readTree(login.getResponse().getContentAsString()).get("token").asString();
        var me = mvc.perform(get("/api/auth/me").param("id", "999999").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.fullName").value("Nguyễn Văn Huy Hoàng"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(header().doesNotExist("Set-Cookie")).andReturn();
        assertThat(me.getRequest().getSession(false)).isNull();
        assertThat(jwt.verify(token).userId()).isPositive();
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_VERIFICATION_CODE"));
    }

    @Test
    void rotatesHttpOnlyCookieAndLogsOutWithCsrfWithoutAnAccessToken() throws Exception {
        register().andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!")).andExpect(status().isNoContent());
        var login = postJson("/api/auth/login", loginBody()).andExpect(status().isOk())
                .andExpect(cookie().httpOnly(REFRESH_COOKIE, true))
                .andExpect(cookie().secure(REFRESH_COOKIE, true))
                .andExpect(cookie().path(REFRESH_COOKIE, "/"))
                .andExpect(cookie().maxAge(REFRESH_COOKIE, 604800))
                .andExpect(cookie().attribute(REFRESH_COOKIE, "SameSite", "Strict"))
                .andExpect(header().string("Set-Cookie", not(containsString("Domain="))))
                .andReturn().getResponse();
        Cookie refresh = login.getCookie(REFRESH_COOKIE);
        var csrfResponse = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(cookie().httpOnly(CSRF_COOKIE, true))
                .andExpect(cookie().secure(CSRF_COOKIE, true))
                .andExpect(cookie().path(CSRF_COOKIE, "/"))
                .andExpect(cookie().attribute(CSRF_COOKIE, "SameSite", "Strict"))
                .andReturn().getResponse();
        Cookie csrf = csrfResponse.getCookie(CSRF_COOKIE);
        String csrfToken = json.readTree(csrfResponse.getContentAsString()).get("token").asString();
        assertThat(csrfToken).isNotEqualTo(csrf.getValue());
        for (String path : List.of("/api/auth/refresh", "/api/auth/logout")) {
            mvc.perform(post(path).cookie(refresh, csrf)).andExpect(status().isForbidden());
            mvc.perform(post(path).cookie(refresh, csrf).header(CSRF_HEADER, "invalid"))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path).cookie(refresh).header(CSRF_HEADER, csrfToken))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/auth/refresh").cookie(csrf).header(CSRF_HEADER, csrfToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("refreshToken", refresh.getValue()))))
                .andExpect(status().isUnauthorized());
        var refreshed = mvc.perform(post("/api/auth/refresh").cookie(refresh, csrf).header(CSRF_HEADER, csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn().getResponse();
        Cookie rotated = refreshed.getCookie(REFRESH_COOKIE);
        assertThat(rotated.getValue()).isNotEqualTo(refresh.getValue());
        assertThat(rotated.getMaxAge()).isPositive().isLessThanOrEqualTo(refresh.getMaxAge());
        String access = json.readTree(refreshed.getContentAsString()).get("token").asString();
        mvc.perform(post("/api/auth/logout").cookie(rotated, csrf).header("Authorization", "Bearer " + access))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(rotated, csrf).header(CSRF_HEADER, csrfToken))
                .andExpect(status().isNoContent())
                .andExpect(cookie().value(REFRESH_COOKIE, ""))
                .andExpect(cookie().maxAge(REFRESH_COOKIE, 0))
                .andExpect(cookie().path(REFRESH_COOKIE, "/"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").cookie(rotated, csrf).header(CSRF_HEADER, csrfToken))
                .andExpect(status().isUnauthorized()).andExpect(cookie().maxAge(REFRESH_COOKIE, 0));
        mvc.perform(post("/api/auth/logout").cookie(csrf).header(CSRF_HEADER, csrfToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void allowsExplicitBearerLogoutWithoutCookie() throws Exception {
        register().andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!")).andExpect(status().isNoContent());
        var login = postJson("/api/auth/login", loginBody()).andExpect(status().isOk()).andReturn();
        String access = json.readTree(login.getResponse().getContentAsString()).get("token").asString();
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + access)).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access)).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidFieldsUnicodeByteOverflowAndUnsupportedPrivilegeFields() throws Exception {
        for (String key : List.of("role", "status", "id", "emailVerified")) {
            var body = new HashMap<>(registrationBody());
            body.put(key, "ADMIN");
            postJson("/api/auth/register", body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        }
        for (Map<String, Object> body : List.of(
                changed("phone", "+14155552671"), changed("password", "ắ".repeat(129)),
                changed("password", "short"), changed("email", "bad email"), changed("fullName", " "))) {
            postJson("/api/auth/register", body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, EMAIL)).isZero();
        verifyNoInteractions(sender);
    }

    @Test
    void acceptsTrimmedEmailAndBoundaryUnicodePasswordWithoutTrimmingThePassword() throws Exception {
        var body = changed("email", " HTTP.PHASE3.HOANG@EXAMPLE.COM ");
        body.put("password", "ắ".repeat(24) + "A!");
        postJson("/api/auth/register", body).andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "ắ".repeat(24) + "A!")).andExpect(status().isNoContent());
        postJson("/api/auth/login", Map.of("email", EMAIL, "password", "ắ".repeat(24) + "A!")).andExpect(status().isOk());
    }

    @Test
    void malformedOrMissingJsonIs400AndWrongContentTypeIs415() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_XML).content("<login/>"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.error").value("UNSUPPORTED_MEDIA_TYPE"));
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", "12345", "password", "BusTrip2026!"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.code").exists());
    }

    @Test
    void someoneElsesPreRegistrationCannotBeActivatedByTheMailboxOwner() throws Exception {
        var attacker = changed("password", "AttackerPass2026!");
        postJson("/api/auth/register", attacker).andExpect(status().isAccepted());
        // The owner registers, gets no code, asks for a new one and types it with their own password.
        register().andExpect(status().isAccepted());
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - INTERVAL '61 seconds' WHERE user_id = (SELECT id FROM users WHERE email = ?)", EMAIL);
        postJson("/api/auth/resend-verification", Map.of("email", EMAIL)).andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_VERIFICATION_CODE"));
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.password").exists());
        assertThat(jdbc.queryForObject("SELECT email_verified FROM users WHERE email = ?", Boolean.class, EMAIL)).isFalse();
    }

    @Test
    void duplicateRegistrationReturnsSame202AndNotifiesOwner() throws Exception {
        register().andExpect(status().isAccepted()).andExpect(jsonPath("$.message").isString());
        register().andExpect(status().isAccepted()).andExpect(jsonPath("$.message").isString());
        verify(sender, times(1)).send(eq(EMAIL), anyString(), any(), any());
        verify(sender, times(1)).sendDuplicateNotice(EMAIL, null);
    }

    @Test
    void concurrentHttpRegistrationCreatesOneUserAndOneEmail() throws Exception {
        var barrier = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> operation = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return register().andReturn().getResponse().getStatus();
            };
            var first = executor.submit(operation);
            var second = executor.submit(operation);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactly(202, 202);
        } finally { executor.shutdownNow(); executor.awaitTermination(5, TimeUnit.SECONDS); }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, EMAIL)).isEqualTo(1L);
        verify(sender, times(1)).send(eq(EMAIL), anyString(), any(), any());
        verify(sender, times(1)).sendDuplicateNotice(EMAIL, null);
    }

    @Test
    void otpFailureCountCooldownAndResendAreExposedCorrectly() throws Exception {
        register().andExpect(status().isAccepted());
        String correct = otp.get();
        String wrong = correct.equals("00000000") ? "11111111" : "00000000";
        for (int i = 0; i < 5; i++) {
            postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", wrong, "password", "BusTrip2026!"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_VERIFICATION_CODE"));
        }
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", correct, "password", "BusTrip2026!")).andExpect(status().isBadRequest());
        // The cooldown is silent: same 202 as a fresh code, so the response reveals nothing.
        postJson("/api/auth/resend-verification", Map.of("email", EMAIL)).andExpect(status().isAccepted());
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - INTERVAL '61 seconds' WHERE user_id = (SELECT id FROM users WHERE email = ?)", EMAIL);
        postJson("/api/auth/resend-verification", Map.of("email", EMAIL)).andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!")).andExpect(status().isNoContent());
        postJson("/api/auth/resend-verification", Map.of("email", "http.phase3.missing@example.com"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.message").exists());
    }

    @Test
    void expiredOtpIsRejectedAndSmtpFailureLeavesARecoverableAccount() throws Exception {
        doThrow(new EmailDeliveryException()).when(sender).send(anyString(), anyString(), any(), any());
        register().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("EMAIL_DELIVERY_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT email_verified FROM users WHERE email = ?", Boolean.class, EMAIL)).isFalse();
        postJson("/api/auth/login", loginBody()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("EMAIL_NOT_VERIFIED"));
        doAnswer(invocation -> { otp.set(invocation.getArgument(1)); return null; })
                .when(sender).send(anyString(), anyString(), any(), any());
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - INTERVAL '11 minutes', expires_at = expires_at - INTERVAL '11 minutes' WHERE user_id = (SELECT id FROM users WHERE email = ?)", EMAIL);
        postJson("/api/auth/resend-verification", Map.of("email", EMAIL)).andExpect(status().isAccepted());
        jdbc.update("UPDATE email_verifications SET sent_at = sent_at - INTERVAL '11 minutes', expires_at = expires_at - INTERVAL '11 minutes' WHERE user_id = (SELECT id FROM users WHERE email = ?)", EMAIL);
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void jwtErrorsAndMissingTokensUseJson401EvenOnPublicEndpoints() throws Exception {
        mvc.perform(get("/api/auth/me?token=do-not-echo"))
                .andExpect(status().isUnauthorized()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.path").value("/api/auth/me"))
                .andExpect(content().string(not(containsString("do-not-echo"))));
        postJsonWithToken("/api/auth/login", loginBody(), "invalid-token")
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("Location"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer a", "Bearer b"))
                .andExpect(status().isUnauthorized());
        String expired = new JwtService(jwtProperties, Clock.fixed(Instant.now().minusSeconds(86401), ZoneOffset.UTC))
                .issue(42L).value();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
    }

    @Test
    void actualChainEnforcesRolesAndPublicRulesByMethod() throws Exception {
        String token = verifiedToken();
        mvc.perform(get("/api/admin/phase3-check").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
        mvc.perform(get("/api/trips")).andExpect(status().isOk());
        mvc.perform(post("/api/trips").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/not-configured").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE email = ?", EMAIL);
        mvc.perform(get("/api/admin/phase3-check").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        // Simulate a confirmed factor for this HTTP routing test. Enrollment is tested separately.
        jdbc.update("UPDATE users SET totp_enabled = TRUE, totp_secret_encrypted = ? WHERE email = ?",
                new byte[]{1}, EMAIL);
        mvc.perform(get("/api/admin/phase3-check").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        token = jwt.issue(jwt.verify(token).userId(), 1).value();
        mvc.perform(get("/api/admin/phase3-check").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/post-only").header("Authorization", "Bearer " + token))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"));
        mvc.perform(get("/api/admin/unknown").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void tokenCannotBeUsedAfterAccountIsDisabledDeletedOrUnverified() throws Exception {
        String token = verifiedToken();
        jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE email = ?", EMAIL);
        me(token).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE users SET status = 'ACTIVE', email_verified = FALSE WHERE email = ?", EMAIL);
        me(token).andExpect(status().isUnauthorized());
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void infrastructureFailuresInFilterAndMvcAre500WithoutLeakingDetails() throws Exception {
        String token = verifiedToken();
        long id = jwt.verify(token).userId();
        doThrow(new IllegalStateException("secret SQL password hash token")).when(users).findById(id);
        me(token).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret SQL"))));
        doThrow(new IllegalStateException("sensitive provider failure")).when(auth).login(any());
        postJson("/api/auth/login", loginBody()).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"));
    }

    @Test
    void accountRaceBetweenFilterAndMeQueryIs401RatherThanNullPointer() throws Exception {
        String token = verifiedToken();
        doThrow(new com.example.busbooking.identity.internal.domain.InvalidCredentialsException()).when(auth).currentUser(anyLong());
        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void corsPreflightIsAllowlistedAndDeniedOriginsGetJson403() throws Exception {
        mvc.perform(get("/api/locations").header("Origin", "https://client.example"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Date")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Retry-After")));
        mvc.perform(options("/api/auth/login").header("Origin", "https://client.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://client.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(options("/api/auth/login").header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    @Test
    void openApiDeclaresBearerOnlyOnProtectedAuthAndSwaggerIsAvailableInTest() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/api/auth/me'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/auth/logout'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/users/me'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/users/me'].put.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/admin/users/{userId}/role']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/auth/register'].post.responses['202']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/verify-email'].post.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/resend-verification'].post.responses['202']").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void errorDispatchKeepsItsOriginalStatusWhileDirectErrorRouteIsNotPublic() throws Exception {
        mvc.perform(get("/error").with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; })
                        .requestAttr("jakarta.servlet.error.status_code", 500)
                        .requestAttr("jakarta.servlet.error.request_uri", "/api/auth/me"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.path").value("/api/auth/me"));
        mvc.perform(get("/error")).andExpect(status().isUnauthorized());
    }

    @Test
    void filtersAreRegisteredExactlyOnceAndAuthenticationDoesNotLeakToNextRequest() throws Exception {
        var filters = securityChain.getFilterChains().getFirst().getFilters();
        assertThat(filters.stream().filter(JwtAuthenticationFilter.class::isInstance).count()).isEqualTo(1);
        assertThat(filters.stream().filter(AuthRateLimitFilter.class::isInstance).count()).isEqualTo(1);
        assertThat(context.getBeansOfType(JwtAuthenticationFilter.class)).isEmpty();
        assertThat(context.getBeansOfType(AuthRateLimitFilter.class)).isEmpty();
        String token = verifiedToken();
        me(token).andExpect(status().isOk());
        verify(users).findActiveVerifiedPrincipal(anyLong());
        verify(users).findById(anyLong());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    private ResultActions register() throws Exception { return postJson("/api/auth/register", registrationBody()); }
    private ResultActions me(String token) throws Exception { return mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)); }
    private ResultActions postJson(String path, Object body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }
    private ResultActions postJsonWithToken(String path, Object body, String token) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + token).content(json.writeValueAsBytes(body)));
    }
    private String verifiedToken() throws Exception {
        register().andExpect(status().isAccepted());
        postJson("/api/auth/verify-email", Map.of("email", EMAIL, "code", otp.get(), "password", "BusTrip2026!")).andExpect(status().isNoContent());
        var result = postJson("/api/auth/login", loginBody()).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("token").asString();
    }
    private Map<String, Object> registrationBody() {
        return Map.of("fullName", "Nguyễn Văn Huy Hoàng", "email", EMAIL, "password", "BusTrip2026!", "phone", "+84901234567");
    }
    private Map<String, Object> changed(String key, Object value) {
        var body = new HashMap<>(registrationBody()); body.put(key, value); return body;
    }
    private Map<String, Object> loginBody() { return Map.of("email", EMAIL, "password", "BusTrip2026!"); }

    @RestController
    static class FixtureController {
        @GetMapping("/api/admin/phase3-check") Map<String, String> admin() { return Map.of("result", "ok"); }
        @PostMapping("/api/admin/post-only") Map<String, String> postOnly() { return Map.of("result", "ok"); }
        // GET /api/trips is served by the production TripController (permitAll in SecurityConfig).
        // POST /api/trips is denied by security's denyAll() rule before MVC dispatch — no fixture needed.
    }
}
