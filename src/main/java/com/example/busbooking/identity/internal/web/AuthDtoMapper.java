package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.application.AuthenticatedUser;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.application.LoginResult;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import org.springframework.stereotype.Component;

@Component
public class AuthDtoMapper {
    public RegisterCommand command(RegisterRequest request) {
        return new RegisterCommand(request.fullName(), request.email(), request.password(), request.phone());
    }
    public LoginCommand command(LoginRequest request) { return new LoginCommand(request.email(), request.password(), request.totpCode()); }
    public VerifyEmailCommand command(VerifyEmailRequest request) { return new VerifyEmailCommand(request.email(), request.code(), request.password()); }
    public UserResponse user(AuthenticatedUser user) {
        return new UserResponse(user.id(), user.fullName(), user.email(), user.phone(), user.role(), user.emailVerified());
    }
    public CurrentUserResponse currentUser(AuthenticatedUser user, boolean twoFactorEnabled) {
        return new CurrentUserResponse(user.id(), user.fullName(), user.email(), user.phone(), user.role(), user.emailVerified(),
                twoFactorEnabled);
    }
    public LoginResponse login(LoginResult result) {
        return new LoginResponse(result.token().value(), "Bearer", result.token().expiresInSeconds(),
                result.refreshToken().expiresInSeconds(), user(result.user()));
    }
}
