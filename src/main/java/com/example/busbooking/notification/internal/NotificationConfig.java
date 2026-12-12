package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.platform.api.PayloadCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;

@Configuration
class NotificationConfig {
    @Bean
    EmailVerificationSender emailVerificationSender(JavaMailSender sender, @Value("${auth.mail-from}") String from) {
        return new SmtpEmailVerificationSender(sender, from);
    }

    @Bean
    PasswordResetSender passwordResetSender(JavaMailSender sender, @Value("${auth.mail-from}") String from) {
        return new SmtpPasswordResetSender(sender, from);
    }

    @Bean
    TripCancellationSender tripCancellationSender(JavaMailSender sender, @Value("${auth.mail-from}") String from) {
        return new SmtpTripCancellationSender(sender, from);
    }

    @Configuration
    @ConditionalOnProperty(name = "auth.email-outbox.enabled", havingValue = "true", matchIfMissing = true)
    static class Queued {
        private final PayloadCipher cipher;
        private final NotificationJobs jobs;

        Queued(@Value("${auth.email-outbox.secret}") String secret, JdbcTemplate jdbc) {
            this.cipher = new PayloadCipher(secret);
            this.jobs = new NotificationJobs(jdbc);
        }

        @Bean
        NotificationCommands notificationCommands(Clock clock) {
            return new OutboxNotifications(jobs, cipher, clock);
        }

        @Bean
        NotificationDeliveryWorker notificationDeliveryWorker(NotificationDispatcher dispatcher, Clock clock) {
            return new NotificationDeliveryWorker(jobs, cipher, dispatcher, clock);
        }
    }

    @Configuration
    @ConditionalOnProperty(name = "auth.email-outbox.enabled", havingValue = "false")
    static class Direct {
        @Bean
        NotificationCommands notificationCommands(NotificationDispatcher dispatcher) {
            return new DirectNotifications(dispatcher);
        }
    }
}
