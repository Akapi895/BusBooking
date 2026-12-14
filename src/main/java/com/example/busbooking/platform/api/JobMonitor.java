package com.example.busbooking.platform.api;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.concurrent.TimeUnit;

/** Fixed-delay job health. Gauges age on read even when the monitored scheduler is blocked. */
public final class JobMonitor {
    public static final String SUCCESS_AGE = "background.worker.success.age";
    private final Clock clock;
    private final long delay;
    private final Timer duration;
    private final Counter failures;
    private volatile long lastSuccess;
    private volatile long lastSuccessEpoch;
    private volatile long nextStart;
    private volatile boolean running;

    public JobMonitor(MeterRegistry registry, String worker, long delayMs) {
        if (delayMs < 1) throw new IllegalArgumentException("Worker delay must be positive");
        clock = registry.config().clock();
        delay = TimeUnit.MILLISECONDS.toNanos(delayMs);
        nextStart = lastSuccess = clock.monotonicTime();
        duration = registry.timer("background.worker.duration", "worker", worker);
        failures = registry.counter("background.worker.failures", "worker", worker);
        Gauge.builder("background.worker.last.success", this, m -> m.lastSuccessEpoch)
                .tag("worker", worker).baseUnit("seconds").register(registry);
        Gauge.builder(SUCCESS_AGE, this, m -> m.elapsed(m.lastSuccess))
                .tag("worker", worker).baseUnit("seconds").register(registry);
        Gauge.builder("background.worker.lag", this, m -> m.running ? 0 : m.elapsed(m.nextStart))
                .tag("worker", worker).baseUnit("seconds").register(registry);
    }

    private double elapsed(long since) {
        return Math.max(0, clock.monotonicTime() - since) / 1_000_000_000.0;
    }

    public void run(Runnable job) {
        running = true;
        try {
            duration.record(job);
            lastSuccessEpoch = clock.wallTime() / 1000;
            lastSuccess = clock.monotonicTime();
        } catch (RuntimeException | Error failure) {
            failures.increment();
            throw failure;
        } finally {
            nextStart = clock.monotonicTime() + delay;
            running = false;
        }
    }
}
