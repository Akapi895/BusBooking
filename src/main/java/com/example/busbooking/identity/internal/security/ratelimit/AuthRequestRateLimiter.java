package com.example.busbooking.identity.internal.security.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.*;
import java.util.*;

/**
 * Fixed windows kept in insertion order. Every window has the same length, so the eldest entry is always the one
 * that ends first: expired windows are removed from the head, and when the table is full the eldest window is
 * dropped rather than refusing every new client (which a flood of distinct addresses could otherwise force).
 */
public final class AuthRequestRateLimiter implements AuthRateLimiter {
    private static final Logger SECURITY = LoggerFactory.getLogger("security.audit");
    private final AuthRateLimitProperties properties;
    private final Clock clock;
    private final LinkedHashMap<Key, Window> windows = new LinkedHashMap<>();
    private Instant nextOverflowLog = Instant.MIN;

    public AuthRequestRateLimiter(AuthRateLimitProperties properties, Clock clock) {
        properties.validate();
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public synchronized Decision consume(String remoteAddress, String path) {
        int quota = properties.quota(path);
        if (quota == 0) { return new Decision(true, 0); }
        Instant now = clock.instant();
        removeExpired(now);
        Key key = new Key(Objects.requireNonNullElse(remoteAddress, "unknown"), path);
        Window window = windows.get(key);
        if (window != null && !now.isBefore(window.endsAt)) {
            // Only reachable if the clock went backwards and broke the head-first order.
            windows.remove(key);
            window = null;
        }
        if (window == null) {
            if (windows.size() >= properties.getMaxKeys()) evictEldest(now);
            windows.put(key, new Window(now.plusSeconds(properties.getWindowSeconds())));
            return new Decision(true, 0);
        }
        if (window.count >= quota) { return new Decision(false, retryAfter(now, window.endsAt)); }
        window.count++;
        return new Decision(true, 0);
    }

    /** Costs one step per expired window: the scan stops at the first live one. */
    private void removeExpired(Instant now) {
        var entries = windows.values().iterator();
        while (entries.hasNext() && !now.isBefore(entries.next().endsAt)) {
            entries.remove();
        }
    }

    private void evictEldest(Instant now) {
        var eldest = windows.keySet().iterator();
        eldest.next();
        eldest.remove();
        if (!now.isBefore(nextOverflowLog)) {
            SECURITY.warn("event=auth.rate_limit_table_full outcome=EVICTED max_keys={}", properties.getMaxKeys());
            nextOverflowLog = now.plusSeconds(properties.getWindowSeconds());
        }
    }

    private long retryAfter(Instant now, Instant end) {
        return Math.max(1, (Duration.between(now, end).toMillis() + 999) / 1000);
    }

    private record Key(String address, String path) { }
    private static final class Window {
        private final Instant endsAt;
        private int count = 1;
        private Window(Instant endsAt) { this.endsAt = endsAt; }
    }
}
