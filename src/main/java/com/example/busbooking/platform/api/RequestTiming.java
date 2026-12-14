package com.example.busbooking.platform.api;

import java.util.LinkedHashMap;
import java.util.Map;

/** Non-overlapping intervals for the synchronous benchmark request, measured on one thread. */
public final class RequestTiming {
    private static final ThreadLocal<RequestTiming> CURRENT = new ThreadLocal<>();
    private final Map<String, Long> nanos = new LinkedHashMap<>();
    private String phase = "filters";
    private long since = System.nanoTime();

    private RequestTiming() {}

    public static void begin() {
        CURRENT.set(new RequestTiming());
    }

    public static void phase(String next) {
        var timer = CURRENT.get();
        if (timer != null) timer.change(next);
    }

    private void change(String next) {
        long now = System.nanoTime();
        nanos.merge(phase, now - since, Long::sum);
        since = now;
        phase = next;
    }

    public static String acquiringConnection() {
        var timer = CURRENT.get();
        if (timer == null) return null;
        String previous = timer.phase;
        timer.change(previous + "_pool");
        return previous;
    }

    public static Map<String, Long> finish() {
        var timer = CURRENT.get();
        CURRENT.remove();
        timer.change("done");
        return timer.nanos;
    }
}
