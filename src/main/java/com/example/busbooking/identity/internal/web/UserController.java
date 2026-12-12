package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitProperties;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimiter;
import com.example.busbooking.identity.internal.security.AuthenticatedPrincipal;
import com.example.busbooking.platform.api.ErrorResponse;
import com.example.busbooking.identity.internal.security.ratelimit.LoginThrottledException;
import com.example.busbooking.identity.internal.application.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users/me")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "User profile")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid profile fields", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "401", description = "Authentication required", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "500", description = "Internal error", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
public class UserController {
    private final UserService users;
    private final UserDtoMapper mapper;
    private final AuthRateLimiter limiter;
    public UserController(UserService users, UserDtoMapper mapper, AuthRateLimiter limiter) {
        this.users = users; this.mapper = mapper; this.limiter = limiter;
    }

    @GetMapping
    @Operation(summary = "Read your own profile")
    @ApiResponse(responseCode = "200", description = "Success", content = @Content(schema = @Schema(implementation = UserResponse.class)))
    public ResponseEntity<UserResponse> profile(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(mapper.user(users.getProfile(principal.userId())));
    }

    @PutMapping
    @Operation(summary = "Replace your full name and Vietnamese contact phone")
    @ApiResponse(responseCode = "200", description = "Success", content = @Content(schema = @Schema(implementation = UserResponse.class)))
    public ResponseEntity<UserResponse> update(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                               @Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(mapper.user(users.updateProfile(principal.userId(), mapper.command(request))));
    }

    @PutMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponse(responseCode = "429", description = "Too many attempts", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @Operation(summary = "Change your password; every existing access token, including this one, is revoked")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedPrincipal principal,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        // Same per-account quota as login, so a stolen token cannot be used to guess the current password.
        var decision = limiter.consume("change-password:" + principal.userId(), AuthRateLimitProperties.LOGIN_ACCOUNT);
        if (!decision.allowed()) { throw new LoginThrottledException(decision.retryAfterSeconds()); }
        users.changePassword(principal.userId(), request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
