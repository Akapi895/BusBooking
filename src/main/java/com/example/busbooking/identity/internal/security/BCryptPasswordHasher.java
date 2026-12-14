package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

@Component
public class BCryptPasswordHasher implements PasswordHasher {
    private static final int MAX_WAIT_MS = 300;
    private static final String PREHASH_PREFIX = "$sha256-bcrypt$";
    private static final Pattern BCRYPT_HASH = Pattern.compile("\\A\\$2[aby]\\$(0[4-9]|[12][0-9]|3[01])\\$[./A-Za-z0-9]{53}\\z");
    private final PasswordEncoder encoder;
    private final String dummyHash;
    private final Semaphore slots;
    private final Semaphore waiting;
    private final Counter rejected;

    public BCryptPasswordHasher(PasswordEncoder encoder, MeterRegistry metrics,
                                @Value("${auth.bcrypt.max-concurrent}") int configuredLimit) {
        if (configuredLimit < 0) throw new IllegalArgumentException("auth.bcrypt.max-concurrent must be non-negative");
        int limit = configuredLimit == 0 ? Math.max(1, Runtime.getRuntime().availableProcessors() - 1) : configuredLimit;
        // Two additional batches at most. Never let password work queue the whole HTTP pool.
        int maxWaiting = Math.min(limit, 8) * 2;
        this.slots = new Semaphore(limit, true);
        this.waiting = new Semaphore(maxWaiting);
        this.rejected = metrics.counter("auth.bcrypt.rejected");
        metrics.gauge("auth.bcrypt.waiting", waiting, pool -> maxWaiting - pool.availablePermits());
        metrics.gauge("auth.bcrypt.active", slots, pool -> limit - pool.availablePermits());
        metrics.gauge("auth.bcrypt.limit", slots, pool -> limit);
        this.encoder = encoder;
        this.dummyHash = encoder.encode(prehash("dummy-password-comparison-only"));
    }

    @Override
    public String hash(String rawPassword) {
        if (!validLength(rawPassword)) {
            throw new InvalidAuthInputException("password", "Password must contain 1 to 128 characters");
        }
        return PREHASH_PREFIX + compute(() -> encoder.encode(prehash(rawPassword)));
    }

    @Override
    public boolean matches(String rawPassword, String passwordHash) {
        if (!validLength(rawPassword)) {
            return false;
        }
        String bcrypt = passwordHash != null && passwordHash.startsWith(PREHASH_PREFIX)
                ? passwordHash.substring(PREHASH_PREFIX.length()) : "";
        // Missing accounts and unsupported hashes must do the same work as a normal login.
        boolean supported = BCRYPT_HASH.matcher(bcrypt).matches();
        boolean matched = compute(() -> encoder.matches(prehash(rawPassword), supported ? bcrypt : dummyHash));
        return supported && matched;
    }

    // All password operations share one budget. The timed zero-wait form respects queued callers.
    private boolean acquire() {
        try {
            if (slots.tryAcquire(0, TimeUnit.MILLISECONDS)) return true;
            if (!waiting.tryAcquire()) return false;
            try {
                return slots.tryAcquire(MAX_WAIT_MS, TimeUnit.MILLISECONDS);
            } finally {
                waiting.release();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private <T> T compute(Supplier<T> operation) {
        if (!acquire()) {
            rejected.increment();
            throw new PasswordServiceBusy();
        }
        try {
            return operation.get();
        } finally {
            slots.release();
        }
    }

    private static final class PasswordServiceBusy extends ApiException {
        PasswordServiceBusy() {
            super(null, ApiError.of(503, "SERVICE_UNAVAILABLE", "Please retry shortly")
                    .withHeader("Retry-After", "1"));
        }
    }

    private static String prehash(String rawPassword) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private boolean validLength(String value) {
        return value != null && !value.isEmpty()
                && value.codePointCount(0, value.length()) <= AuthInputPolicy.MAX_PASSWORD_CODE_POINTS;
    }
}
