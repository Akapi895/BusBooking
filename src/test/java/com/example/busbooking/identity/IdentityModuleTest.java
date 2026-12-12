package com.example.busbooking.identity;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.api.IdentityQueries;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationKind;
import com.example.busbooking.platform.api.ApiErrorWriter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

@ApplicationModuleTest
@ActiveProfiles("test")
class IdentityModuleTest {
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @MockitoBean AuditRecorder audit;
    @MockitoBean NotificationCommands notifications;
    @MockitoBean ApiErrorWriter errors;
    @Autowired AuthService auth;
    @Autowired IdentityQueries identities;

    @Test
    @Transactional
    void registrationPublishesAContactAndRequestsVerification() {
        String email = UUID.randomUUID() + "@identity.example";
        long id = auth.register(new RegisterCommand("New User", email, "ExamplePass123!", "0901234567"))
                .orElseThrow().id();
        assertThat(identities.contactEmails(List.of(id, -1L))).containsOnly(Map.entry(id, email));
        verify(notifications).enqueue(argThat(request -> request.kind() == NotificationKind.VERIFY_EMAIL
                && request.recipient().equals(email)));
    }
}
