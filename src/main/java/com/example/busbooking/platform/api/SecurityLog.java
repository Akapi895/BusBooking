package com.example.busbooking.platform.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * Structured log lines for frequent security events (rejected logins, 401, 403, 429). Written to the
 * {@code security.audit} log only, never to the database, so an attacker cannot turn denials into database writes.
 */
public final class SecurityLog {
    private static final Logger LOG = LoggerFactory.getLogger("security.audit");

    private SecurityLog() { }

    public static void denied(String event) {
        if (!LOG.isInfoEnabled()) return;
        LOG.info("event={} outcome=DENIED ip={}", event, safe(MDC.get(RequestCorrelationFilter.CLIENT_IP_MDC_KEY)));
    }

    public static void denied(String event, String method, String path) {
        if (!LOG.isInfoEnabled()) return;
        LOG.info("event={} outcome=DENIED ip={} method={} path={}", event,
                safe(MDC.get(RequestCorrelationFilter.CLIENT_IP_MDC_KEY)), safe(method), safe(path));
    }

    /** Keeps a value on one log line and bounded in length. */
    static String safe(String value) {
        if (value == null || value.isEmpty()) return "-";
        var clean = new StringBuilder(Math.min(value.length(), 200));
        for (int i = 0; i < value.length() && clean.length() < 200; i++) {
            char c = value.charAt(i);
            clean.append(c < 0x21 || c == 0x7f ? '_' : c);
        }
        return clean.toString();
    }
}
