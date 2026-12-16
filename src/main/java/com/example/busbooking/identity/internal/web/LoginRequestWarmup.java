package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.IssuedToken;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.security.AuthSessionCookies;
import com.example.busbooking.identity.internal.security.JwtService;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.Validator;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "auth.login-warmup-enabled", havingValue = "true", matchIfMissing = true)
class LoginRequestWarmup implements ApplicationRunner {
    private final ObjectMapper json;
    private final Validator validator;
    private final AuthService auth;
    private final JwtService jwt;
    private final AuthSessionCookies sessionCookies;

    LoginRequestWarmup(ObjectMapper json, @Qualifier("mvcValidator") Validator validator,
                       AuthService auth, JwtService jwt, AuthSessionCookies sessionCookies) {
        this.json = json;
        this.validator = validator;
        this.auth = auth;
        this.jwt = jwt;
        this.sessionCookies = sessionCookies;
    }

    @Override
    public void run(ApplicationArguments args) {
        long start = System.nanoTime();
        var request = json.readValue("""
                {"email":"warmup@example.invalid","password":"warm-up"}
                """, LoginRequest.class);
        var errors = new BeanPropertyBindingResult(request, "loginRequest");
        validator.validate(request, errors);
        if (errors.hasErrors()) throw new IllegalStateException("Login request warm-up failed validation");

        auth.warmUpLogin();
        jwt.warmUpTokenCodec();
        sessionCookies.issueRefresh(new IssuedToken("warm-up", 1)).toString();
        var user = new UserResponse(0L, "", "", "", RoleName.USER, false);
        json.writeValueAsBytes(new LoginResponse("", "Bearer", 0, 0L, user));
        LoggerFactory.getLogger(LoginRequestWarmup.class).info("Login warm-up completed in {} ms",
                (System.nanoTime() - start) / 1_000_000);
    }
}
