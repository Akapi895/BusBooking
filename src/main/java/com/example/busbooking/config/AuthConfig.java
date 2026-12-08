package com.example.busbooking.config;

import com.example.busbooking.business.port.repository.RefreshTokenRepository;
import com.example.busbooking.business.port.repository.RoleRepository;
import com.example.busbooking.business.port.repository.TotpRepository;
import com.example.busbooking.business.port.repository.UserRepository;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.business.port.security.TokenProvider;
import com.example.busbooking.business.port.security.TotpProvider;
import com.example.busbooking.business.service.AuthService;
import com.example.busbooking.business.service.EmailVerificationService;
import com.example.busbooking.business.service.TotpService;
import com.example.busbooking.security.CurrentUserLoader;
import com.example.busbooking.security.JwtProperties;
import com.example.busbooking.security.JwtService;
import com.example.busbooking.security.Rfc6238TotpProvider;
import com.example.busbooking.security.VerificationPayloadCipher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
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
    public TotpProvider totpProvider(ObjectProvider<VerificationPayloadCipher> cipherProvider, JwtProperties jwtProperties) {
        VerificationPayloadCipher cipher = cipherProvider.getIfAvailable(() -> deriveTotpCipher(jwtProperties));
        return new Rfc6238TotpProvider(cipher, jwtProperties.getIssuer());
    }

    @Bean
    public TotpService totpService(UserRepository users, TotpRepository repository, TotpProvider provider,
                                   PasswordHasher passwords, Clock clock) {
        return new TotpService(users, repository, provider, passwords, clock);
    }

    @Bean
    public AuthService authService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                                   TokenProvider tokens, EmailVerificationService verification,
                                   RefreshTokenRepository refreshTokens, TotpService totp,
                                   Clock clock, JwtProperties jwtProperties) {
        return new AuthService(users, roles, passwords, tokens, verification, refreshTokens, totp, clock,
                jwtProperties.getRefreshExpirationMs() / 1000);
    }

    private static VerificationPayloadCipher deriveTotpCipher(JwtProperties jwtProperties) {
        try {
            byte[] key = MessageDigest.getInstance("SHA-256").digest(jwtProperties.validatedSigningKey().getEncoded());
            return new VerificationPayloadCipher(Base64.getEncoder().encodeToString(key));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
