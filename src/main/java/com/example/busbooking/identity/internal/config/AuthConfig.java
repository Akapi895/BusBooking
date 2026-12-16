package com.example.busbooking.identity.internal.config;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.security.CurrentUserLoader;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.security.JwtProperties;
import com.example.busbooking.identity.internal.security.JwtService;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.port.TotpProvider;
import com.example.busbooking.identity.internal.port.TotpRepository;
import com.example.busbooking.identity.internal.application.TotpService;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.platform.api.PayloadCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class AuthConfig {
    @Bean
    public JwtService jwtService(JwtProperties properties, Clock clock) {
        return new JwtService(properties, clock);
    }

    @Bean
    public CurrentUserLoader currentUserLoader(UserRepository users) { return new CurrentUserLoader(users); }

    @Bean
    public TotpProvider totpProvider(@Value("${auth.email-outbox.enabled:true}") boolean outboxEnabled,
                                     @Value("${auth.email-outbox.secret:}") String outboxSecret,
                                     JwtProperties jwtProperties) {
        // Stored TOTP secrets are encrypted with this key, so it must stay stable: OTP_OUTBOX_SECRET when the
        // email queue is on, otherwise a key derived from the JWT signing key.
        PayloadCipher cipher = outboxEnabled ? new PayloadCipher(outboxSecret) : deriveTotpCipher(jwtProperties);
        return new Rfc6238TotpProvider(cipher, jwtProperties.getIssuer());
    }

    @Bean
    public TotpService totpService(UserRepository users, TotpRepository repository, TotpProvider provider,
                                   PasswordHasher passwords, Clock clock, AuditRecorder audit,
                                   RefreshTokenRepository refreshTokens, NotificationCommands notifications,
                                   PlatformTransactionManager transactions) {
        return new TotpService(users, repository, provider, passwords, clock, audit, refreshTokens, notifications,
                new TransactionTemplate(transactions));
    }

    @Bean
    public AuthService authService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                                   TokenProvider tokens, EmailVerificationService verification,
                                   RefreshTokenRepository refreshTokens, TotpService totp,
                                   Clock clock, JwtProperties jwtProperties, AuditRecorder audit,
                                   PlatformTransactionManager transactions,
                                   @Value("${auth.admin-session.idle:30m}") Duration adminIdle,
                                   @Value("${auth.admin-session.absolute:12h}") Duration adminAbsolute) {
        return new AuthService(users, roles, passwords, tokens, verification, refreshTokens, totp, clock,
                jwtProperties.getRefreshExpirationMs() / 1000, audit, new TransactionTemplate(transactions),
                adminIdle, adminAbsolute);
    }

    private static PayloadCipher deriveTotpCipher(JwtProperties jwtProperties) {
        try {
            byte[] key = MessageDigest.getInstance("SHA-256").digest(jwtProperties.validatedSigningKey().getEncoded());
            return new PayloadCipher(Base64.getEncoder().encodeToString(key));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
