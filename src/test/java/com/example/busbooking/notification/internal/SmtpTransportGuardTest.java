package com.example.busbooking.notification.internal;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmtpTransportGuardTest {
    private static MockEnvironment mail(String host, boolean startTls, String... profiles) {
        var environment = new MockEnvironment()
                .withProperty("spring.mail.host", host)
                .withProperty("spring.mail.properties.mail.smtp.starttls.required", Boolean.toString(startTls));
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @Test
    void remoteSmtpWithoutStartTlsIsRefusedOutsideDev() {
        assertThatThrownBy(() -> SmtpTransportGuard.check(mail("smtp.example.com", false, "prod")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SMTP_STARTTLS");
        assertThatThrownBy(() -> SmtpTransportGuard.check(mail("smtp.example.com", false)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void localRelaysTlsAndDevAreAllowed() {
        for (String host : new String[] {"localhost", "127.0.0.1", "::1", "mailpit", "MailPit"}) {
            assertThatCode(() -> SmtpTransportGuard.check(mail(host, false, "prod"))).doesNotThrowAnyException();
        }
        assertThatCode(() -> SmtpTransportGuard.check(mail("smtp.example.com", true, "prod"))).doesNotThrowAnyException();
        assertThatCode(() -> SmtpTransportGuard.check(mail("smtp.example.com", false, "dev"))).doesNotThrowAnyException();
    }
}
