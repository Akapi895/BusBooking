package com.example.busbooking.api.controller;

import com.example.busbooking.api.dto.auth.*;
import com.example.busbooking.api.mapper.AuthDtoMapper;
import com.example.busbooking.business.service.AuthInputPolicy;
import com.example.busbooking.business.service.AuthService;
import com.example.busbooking.business.service.EmailVerificationService;
import com.example.busbooking.business.service.PasswordResetService;
import com.example.busbooking.business.service.TotpService;
import com.example.busbooking.business.result.LoginResult;
import com.example.busbooking.security.AuthenticatedPrincipal;
import com.example.busbooking.security.AuthSessionCookies;
import com.example.busbooking.security.ratelimit.AuthRateLimitProperties;
import com.example.busbooking.security.ratelimit.AuthRateLimiter;
import com.example.busbooking.security.ratelimit.LoginThrottledException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.media.*;
import com.example.busbooking.exception.ErrorResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.example.busbooking.domain.exception.EmailNotVerifiedException;
import com.example.busbooking.domain.exception.InvalidAuthInputException;
import com.example.busbooking.domain.exception.InvalidVerificationCodeException;
import com.example.busbooking.domain.exception.InvalidCredentialsException;
import com.example.busbooking.domain.exception.TotpRequiredException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "Email OTP registration and JWT access")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid request or verification code", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "401", description = "Authentication failed", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "429", description = "Request limit or resend cooldown", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "500", description = "Internal error", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
public class AuthController {
    private static final org.slf4j.Logger AUDIT = org.slf4j.LoggerFactory.getLogger("security.audit");
    private final AuthService auth;
    private final EmailVerificationService verification;
    private final AuthDtoMapper mapper;
    private final AuthRateLimiter limiter;
    private final PasswordResetService passwordReset;
    private final TotpService totp;
    private final AuthSessionCookies sessionCookies;

    public AuthController(AuthService auth, EmailVerificationService verification, AuthDtoMapper mapper,
                          AuthRateLimiter limiter, PasswordResetService passwordReset, TotpService totp,
                          AuthSessionCookies sessionCookies) {
        this.auth = auth;
        this.verification = verification;
        this.mapper = mapper;
        this.limiter = limiter;
        this.passwordReset = passwordReset;
        this.totp = totp;
        this.sessionCookies = sessionCookies;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @ApiResponse(responseCode = "503", description = "Verification request temporarily unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Register a USER and request an email verification code")
    public ResponseEntity<MessageResponse> register(@Valid @RequestBody RegisterRequest request) {
        auth.register(mapper.command(request));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the email is eligible, a verification code has been sent"));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "403", description = "Email verification or 2FA code required", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Login and receive an access JWT and an HttpOnly refresh cookie")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        String account = throttleAccount(request.email());
        try {
            var result = auth.login(mapper.command(request));
            AUDIT.info("event=login_succeeded userId={}", result.user().id());
            return sessionResponse(result);
        } catch (EmailNotVerifiedException unverified) {
            AUDIT.warn("event=login_unverified account={}", account);
            throw unverified;
        } catch (TotpRequiredException required) {
            AUDIT.info("event=login_totp_required account={}", account);
            throw required;
        } catch (InvalidCredentialsException failed) {
            AUDIT.warn("event=login_failed account={}", account);
            throw failed;
        }
    }

    @GetMapping("/csrf")
    @Operation(summary = "Get a CSRF token for refresh and logout using the session cookie")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("token", csrf.getToken()));
    }

    @PostMapping("/refresh")
    @ApiResponse(responseCode = "403", description = "Missing or invalid CSRF token", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Refresh the access JWT and rotate the HttpOnly session cookie",
            description = "Send the session cookie and the X-XSRF-TOKEN header from GET /api/auth/csrf. "
                    + "Rotation preserves the existing session deadline. refreshExpiresIn is the remaining time in seconds.")
    public ResponseEntity<LoginResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            var result = auth.refresh(sessionCookies.refreshToken(request));
            AUDIT.info("event=token_refreshed userId={}", result.user().id());
            return sessionResponse(result);
        } catch (InvalidCredentialsException failed) {
            response.addHeader(HttpHeaders.SET_COOKIE, sessionCookies.clearRefresh().toString());
            AUDIT.warn("event=token_refresh_failed");
            throw failed;
        }
    }

    private ResponseEntity<LoginResponse> sessionResponse(LoginResult result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookies.issueRefresh(result.refreshToken()).toString())
                .body(mapper.login(result));
    }

    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Verify a six-digit email code; does not issue a JWT")
    public ResponseEntity<Void> verify(@Valid @RequestBody VerifyEmailRequest request) {
        verification.verify(mapper.command(request));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @ApiResponse(responseCode = "503", description = "Verification request temporarily unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Request another code if the account is eligible")
    public ResponseEntity<MessageResponse> resend(@Valid @RequestBody ResendVerificationRequest request) {
        verification.resend(request.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the account is eligible, a verification email has been requested"));
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @ApiResponse(responseCode = "503", description = "SMTP unavailable", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Email a password-reset code if the account is eligible")
    public ResponseEntity<MessageResponse> forgotPassword(@Valid @RequestBody ResendVerificationRequest request) {
        passwordReset.request(request.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the account is eligible, a password reset email has been sent"));
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Set a new password with the emailed code; every existing access token is revoked")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        try {
            passwordReset.reset(request.email(), request.code(), request.newPassword());
        } catch (InvalidVerificationCodeException failed) {
            AUDIT.warn("event=password_reset_failed account={}", accountId(request.email()));
            throw failed;
        }
        AUDIT.info("event=password_reset account={}", accountId(request.email()));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponse(responseCode = "403", description = "Missing or invalid CSRF token for cookie logout", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Revoke the current account's sessions and clear its refresh cookie",
            description = "Send the cookie and X-XSRF-TOKEN, or use a Bearer token without a cookie.")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedPrincipal principal, HttpServletRequest request) {
        String refreshToken = sessionCookies.refreshToken(request);
        if (refreshToken == null && principal != null) {
            auth.logout(principal.userId());
            AUDIT.info("event=logout userId={}", principal.userId());
        } else {
            auth.logoutWithRefreshToken(refreshToken).ifPresent(userId -> AUDIT.info("event=logout userId={}", userId));
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookies.clearRefresh().toString()).build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Read the current authenticated account")
    public ResponseEntity<CurrentUserResponse> me(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(mapper.currentUser(auth.currentUser(principal.userId())));
    }

    @PostMapping("/2fa/setup")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Start TOTP enrollment for an administrator",
            description = "Initial setup can omit the body. Replacing an active factor requires the current password "
                    + "and TOTP code. The new factor takes effect only after confirmation within 10 minutes.")
    public ResponseEntity<TotpSetupResponse> setupTotp(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                                      @Valid @RequestBody(required = false) TotpDisableRequest proof) {
        var result = totp.setup(principal.userId(), proof == null ? null : proof.currentPassword(),
                proof == null ? null : proof.code());
        AUDIT.info("event=totp_setup userId={}", principal.userId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new TotpSetupResponse(result.secret(), result.otpauthUri()));
    }

    @PostMapping("/2fa/enable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Verify TOTP code and enable 2FA for an ADMIN or SUPER_ADMIN account")
    public ResponseEntity<Void> enableTotp(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                           @Valid @RequestBody TotpEnableRequest request) {
        totp.enable(principal.userId(), request.code());
        AUDIT.info("event=totp_enabled userId={}", principal.userId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/2fa/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Disable TOTP 2FA for an ADMIN or SUPER_ADMIN account")
    public ResponseEntity<Void> disableTotp(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                            @Valid @RequestBody TotpDisableRequest request) {
        totp.disable(principal.userId(), request.currentPassword(), request.code());
        AUDIT.info("event=totp_disabled userId={}", principal.userId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    // The per-IP filter cannot stop one account being guessed from many addresses.
    private String throttleAccount(String rawEmail) {
        String email;
        try { email = AuthInputPolicy.email(rawEmail); }
        catch (InvalidAuthInputException invalid) { return "invalid"; } // login rejects it without touching an account
        String key = sha256(email);
        var decision = limiter.consume(key, AuthRateLimitProperties.LOGIN_ACCOUNT);
        if (!decision.allowed()) {
            AUDIT.warn("event=login_throttled account={}", key.substring(0, 12));
            throw new LoginThrottledException(decision.retryAfterSeconds());
        }
        return key.substring(0, 12);
    }

    // Pseudonymous account reference for the audit log: correlates events without storing the email.
    private static String accountId(String rawEmail) {
        try { return sha256(AuthInputPolicy.email(rawEmail)).substring(0, 12); }
        catch (InvalidAuthInputException invalid) { return "invalid"; }
    }

    // Keeps raw emails out of limiter keys stored in Redis.
    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
