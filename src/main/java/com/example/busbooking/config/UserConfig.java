package com.example.busbooking.config;

import com.example.busbooking.business.command.RegisterCommand;
import com.example.busbooking.business.port.repository.*;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.business.service.*;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(BootstrapAdminProperties.class)
public class UserConfig {
    @Bean public UserService userService(UserRepository users, PasswordHasher passwords) {
        return new UserService(users, passwords);
    }
    @Bean public BootstrapAdminService bootstrapAdminService(UserRepository users, RoleRepository roles,
            PasswordHasher passwords, EmailVerificationService verification) {
        return new BootstrapAdminService(users, roles, passwords, verification);
    }

    @Bean
    public ApplicationRunner adminBootstrapRunner(BootstrapAdminProperties properties,
            Environment environment, BootstrapAdminService service) {
        return arguments -> {
            if (!properties.isEnabled()) { return; }
            properties.requireAllowedProfiles(environment.getActiveProfiles());
            var result = service.bootstrap(new RegisterCommand(properties.getFullName(), properties.getEmail(),
                    properties.getPassword(), properties.getPhone()));
            var logger = LoggerFactory.getLogger(UserConfig.class);
            if (result == BootstrapAdminService.Result.CREATED_EMAIL_PENDING) {
                logger.warn("Admin is pending email verification; request another code after the resend cooldown");
            } else {
                logger.info("Admin provisioning completed: {}. Email verification is required before login", result);
            }
        };
    }
}
