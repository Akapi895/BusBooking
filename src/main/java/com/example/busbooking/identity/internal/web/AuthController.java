package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitProperties;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimiter;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.security.AuthSessionCookies;
import com.example.busbooking.identity.internal.security.AuthenticatedPrincipal;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.platform.api.ErrorResponse;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.application.LoginResult;
import com.example.busbooking.identity.internal.security.ratelimit.LoginThrottledException;
import com.example.busbooking.platform.api.MessageResponse;
import com.example.busbooking.identity.internal.application.PasswordResetService;
import com.example.busbooking.identity.internal.application.TotpService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
        @ApiResponse(responseCode = "500", description = "Internal error", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
public class AuthController {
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
    @RateLimitedResponses
    @Operation(summary = "Register a USER and request an email verification code",
            description = "With synchronous mail delivery, SMTP failure can also return 503 EMAIL_DELIVERY_UNAVAILABLE.")
    public ResponseEntity<MessageResponse> register(@Valid @RequestBody RegisterRequest request) {
        auth.register(mapper.command(request));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the email is eligible, a verification code has been sent"));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RateLimitedResponses
    @ApiResponse(responseCode = "200", description = "Access JWT and account details",
            headers = @Header(name = HttpHeaders.SET_COOKIE, description = "HttpOnly refresh cookie",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = LoginResponse.class)))
    @ApiResponse(responseCode = "403", description = "Email verification or 2FA code required", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Login and receive an access JWT and an HttpOnly refresh cookie")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        throttleAccount(request.email());
        return sessionResponse(auth.login(mapper.command(request)));
    }

    @GetMapping("/csrf")
    @Operation(summary = "Get a CSRF token for refresh and logout using the session cookie")
    @ApiResponse(responseCode = "200", description = "Send the token in X-XSRF-TOKEN together with the CSRF cookie",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = CsrfResponse.class)))
    public ResponseEntity<CsrfResponse> csrf(@Parameter(hidden = true) CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CsrfResponse(csrf.getToken()));
    }

    @PostMapping("/refresh")
    @RateLimitedResponses
    @SecurityRequirement(name = "refreshCookie")
    @ApiResponse(responseCode = "200", description = "New access JWT and account details",
            headers = @Header(name = HttpHeaders.SET_COOKIE, description = "Rotated HttpOnly refresh cookie",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = LoginResponse.class)))
    @ApiResponse(responseCode = "403", description = "Missing or invalid CSRF token", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Refresh the access JWT and rotate the HttpOnly session cookie",
            description = "Send the refresh cookie, the CSRF cookie and the X-XSRF-TOKEN header from GET /api/auth/csrf. "
                    + "Rotation preserves the existing session deadline. refreshExpiresIn is the remaining time in seconds.")
    public ResponseEntity<LoginResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        try {
            return sessionResponse(auth.refresh(sessionCookies.refreshToken(request)));
        } catch (InvalidCredentialsException failed) {
            response.addHeader(HttpHeaders.SET_COOKIE, sessionCookies.clearRefresh().toString());
            throw failed;
        }
    }

    private ResponseEntity<LoginResponse> sessionResponse(LoginResult result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookies.issueRefresh(result.refreshToken()).toString())
                .body(mapper.login(result));
    }

    @PostMapping("/verify-email")
    @RateLimitedResponses
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Activate an account with the emailed code and the registration password; does not issue a JWT")
    public ResponseEntity<Void> verify(@Valid @RequestBody VerifyEmailRequest request) {
        verification.verify(mapper.command(request));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @RateLimitedResponses
    @Operation(summary = "Request another code if the account is eligible",
            description = "With synchronous mail delivery, SMTP failure can also return 503 EMAIL_DELIVERY_UNAVAILABLE.")
    public ResponseEntity<MessageResponse> resend(@Valid @RequestBody ResendVerificationRequest request) {
        verification.resend(request.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the account is eligible, a verification email has been requested"));
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @RateLimitedResponses
    @Operation(summary = "Email a password-reset code if the account is eligible",
            description = "With synchronous mail delivery, SMTP failure can also return 503 EMAIL_DELIVERY_UNAVAILABLE.")
    public ResponseEntity<MessageResponse> forgotPassword(@Valid @RequestBody ResendVerificationRequest request) {
        passwordReset.request(request.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new MessageResponse("If the account is eligible, a password reset email has been sent"));
    }

    @PostMapping("/reset-password")
    @RateLimitedResponses
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Set a new password with the emailed code; every existing access token is revoked")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordReset.reset(request.email(), request.code(), request.newPassword());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponse(responseCode = "403", description = "Missing or invalid CSRF token for cookie logout", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Revoke the current account's sessions and clear its refresh cookie",
            security = {@SecurityRequirement(name = "bearerAuth"), @SecurityRequirement(name = "refreshCookie")},
            description = "Use a Bearer JWT without a refresh cookie. When a refresh cookie is present, "
                    + "send the CSRF cookie and X-XSRF-TOKEN from GET /api/auth/csrf, even with a Bearer JWT.")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedPrincipal principal, HttpServletRequest request) {
        String refreshToken = sessionCookies.refreshToken(request);
        if (refreshToken == null && principal != null) {
            auth.logout(principal.userId());
        } else {
            auth.logoutWithRefreshToken(refreshToken);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookies.clearRefresh().toString()).build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Read the current authenticated account")
    @ApiResponse(responseCode = "200", description = "Success", content = @Content(schema = @Schema(implementation = CurrentUserResponse.class)))
    public ResponseEntity<CurrentUserResponse> me(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(mapper.currentUser(auth.currentUser(principal.userId()), principal.twoFactorEnabled()));
    }

    @GetMapping("/2fa")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Read the current ADMIN authenticator status")
    @ApiResponse(responseCode = "200", description = "Success", content = @Content(schema = @Schema(implementation = TotpService.Status.class)))
    public ResponseEntity<TotpService.Status> totpStatus(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(totp.status(principal.userId(), principal.tokenVersion()));
    }

    @PostMapping("/2fa/setup")
    @RateLimitedResponses
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponse(responseCode = "200", description = "Pending TOTP secret and authenticator enrollment URI",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = TotpSetupResponse.class)))
    @Operation(summary = "Start TOTP enrollment for an administrator",
            description = "Requires the current password. The first enrolment also requires the setup code issued by the "
                    + "operator; replacing an active factor requires its TOTP code instead. "
                    + "Confirm the new code within 10 minutes.")
    public ResponseEntity<TotpSetupResponse> setupTotp(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                                      @Valid @RequestBody TotpSetupRequest proof) {
        throttleTotp(principal);
        var result = totp.setup(principal.userId(), principal.tokenVersion(), proof.currentPassword(), proof.code(),
                proof.setupCode());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new TotpSetupResponse(result.secret(), result.otpauthUri()));
    }

    @PostMapping("/2fa/enable")
    @RateLimitedResponses
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Verify TOTP code and enable 2FA for an ADMIN account")
    public ResponseEntity<Void> enableTotp(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                           @Valid @RequestBody TotpEnableRequest request) {
        throttleTotp(principal);
        totp.enable(principal.userId(), principal.tokenVersion(), request.code());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, sessionCookies.clearRefresh().toString()).build();
    }

    private void throttleTotp(AuthenticatedPrincipal principal) {
        var decision = limiter.consume(sha256(principal.email()), AuthRateLimitProperties.TOTP_ACCOUNT);
        if (!decision.allowed()) {
            throw new LoginThrottledException(decision.retryAfterSeconds());
        }
    }

    // The per-IP filter cannot stop one account being guessed from many addresses.
    private void throttleAccount(String rawEmail) {
        String email;
        try { email = AuthInputPolicy.email(rawEmail); }
        catch (InvalidAuthInputException invalid) { return; } // login rejects it without touching an account
        String key = sha256(email);
        var decision = limiter.consume(key, AuthRateLimitProperties.LOGIN_ACCOUNT);
        if (!decision.allowed()) {
            auth.loginThrottled(email);
            throw new LoginThrottledException(decision.retryAfterSeconds());
        }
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
