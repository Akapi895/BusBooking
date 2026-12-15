package com.example.busbooking.notification.internal;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Refuses to start outside the dev profile when mail would go to a remote SMTP server without STARTTLS, which
 * would send verification and reset codes in clear text. Loopback and the compose Mailpit host are local.
 */
@Component
class SmtpTransportGuard {
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]", "mailpit");

    SmtpTransportGuard(Environment environment) {
        check(environment);
    }

    static void check(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("dev"))) return;
        String host = environment.getProperty("spring.mail.host", "localhost").strip().toLowerCase(Locale.ROOT);
        boolean startTls = environment.getProperty("spring.mail.properties.mail.smtp.starttls.required",
                Boolean.class, false);
        if (!startTls && !LOCAL_HOSTS.contains(host) && !host.startsWith("127.")) {
            throw new IllegalStateException("SMTP_STARTTLS must be true for a remote SMTP host outside the dev profile");
        }
    }
}
