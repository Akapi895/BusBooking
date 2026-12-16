package com.example.busbooking.identity.internal.config;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.application.UserService;
import com.example.busbooking.notification.api.NotificationCommands;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

/** ADMIN accounts are granted outside the application (operations runbook); there is no role-change API. */
@Configuration
public class UserConfig {
    @Bean public UserService userService(UserRepository users, PasswordHasher passwords, AuditRecorder audit,
                                         PlatformTransactionManager transactions, NotificationCommands notifications,
                                         Clock clock) {
        return new UserService(users, passwords, audit, new TransactionTemplate(transactions), notifications, clock);
    }
}
