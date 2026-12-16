package com.example.busbooking.identity.internal.config;

import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.application.PasswordResetService;
import com.example.busbooking.identity.internal.port.EmailVerificationRepository;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.PasswordResetRepository;
import com.example.busbooking.identity.internal.port.VerificationCodeProvider;
import com.example.busbooking.identity.internal.security.HmacVerificationCodeProvider;
import com.example.busbooking.notification.api.NotificationCommands;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Clock;

@Configuration
public class EmailVerificationConfig {
    @Bean
    public VerificationCodeProvider verificationCodeProvider(@Value("${auth.email-otp-secret}") String secret) {
        return new HmacVerificationCodeProvider(secret);
    }

    @Bean
    public EmailVerificationService emailVerificationService(EmailVerificationRepository repository,
            VerificationCodeProvider codes, NotificationCommands notifications, Clock clock, PasswordHasher passwords) {
        return new EmailVerificationService(repository, codes, notifications, clock, passwords);
    }

    @Bean
    public PasswordResetService passwordResetService(PasswordResetRepository repository, VerificationCodeProvider codes,
            NotificationCommands notifications, PasswordHasher passwords, Clock clock,
            com.example.busbooking.audit.api.AuditRecorder audit, PlatformTransactionManager transactions) {
        return new PasswordResetService(repository, codes, notifications, passwords, clock, audit,
                new TransactionTemplate(transactions));
    }
}
