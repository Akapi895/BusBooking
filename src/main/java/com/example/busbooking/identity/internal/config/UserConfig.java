package com.example.busbooking.identity.internal.config;

import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.application.UserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** ADMIN accounts are granted outside the application (operations runbook); there is no role-change API. */
@Configuration
public class UserConfig {
    @Bean public UserService userService(UserRepository users, PasswordHasher passwords,
                                         com.example.busbooking.audit.api.AuditRecorder audit,
                                         PlatformTransactionManager transactions) {
        return new UserService(users, passwords, audit, new TransactionTemplate(transactions));
    }
}
