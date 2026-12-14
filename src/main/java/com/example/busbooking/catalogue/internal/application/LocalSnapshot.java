package com.example.busbooking.catalogue.internal.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/** Single-flight refresh per instance. Readers may reuse an expired copy only while a refresh is running. */
final class LocalSnapshot<T> {
    private record Entry<T>(long generation, Instant loadedAt, T data) { }

    private final Clock clock;
    private final Duration ttl;
    private final Supplier<T> loader;
    private final AtomicLong generation = new AtomicLong();
    private final ReentrantLock reload = new ReentrantLock();
    private volatile Entry<T> entry;
    private final Counter hits, misses, stale, failures, invalidations;
    private final Timer duration;

    LocalSnapshot(String name, Clock clock, Duration ttl, MeterRegistry registry,
                  Supplier<T> loader, ToIntFunction<T> size) {
        this.clock = clock;
        this.ttl = ttl;
        this.loader = loader;
        hits = registry.counter("catalogue.cache.requests", "cache", name, "result", "hit");
        misses = registry.counter("catalogue.cache.requests", "cache", name, "result", "miss");
        stale = registry.counter("catalogue.cache.requests", "cache", name, "result", "stale");
        failures = registry.counter("catalogue.cache.failures", "cache", name);
        invalidations = registry.counter("catalogue.cache.invalidations", "cache", name);
        duration = registry.timer("catalogue.cache.reload", "cache", name);
        Gauge.builder("catalogue.cache.size", this, cache -> {
            var current = cache.entry;
            return current == null ? 0 : size.applyAsInt(current.data());
        }).tag("cache", name).register(registry);
    }

    Optional<T> current(Instant verifiedAt) {
        if (ttl.isZero() || ttl.isNegative()) return Optional.empty();
        var seen = entry;
        if (fresh(seen, verifiedAt)) return hit(seen);
        if (seen != null && seen.generation() == generation.get()) {
            if (!reload.tryLock()) {
                stale.increment();
                return Optional.of(seen.data());
            }
        } else {
            reload.lock();
        }
        try {
            var latest = entry;
            if (fresh(latest, verifiedAt)) return hit(latest);
            misses.increment();
            long version = generation.get();
            T data = duration.record(loader);
            // An invalidation during loading makes this copy ineligible for the next read.
            entry = new Entry<>(version, clock.instant(), data);
            return Optional.of(data);
        } catch (RuntimeException failure) {
            failures.increment();
            throw failure;
        } finally {
            reload.unlock();
        }
    }

    void invalidate() {
        generation.incrementAndGet();
        invalidations.increment();
    }

    private boolean fresh(Entry<T> candidate, Instant verifiedAt) {
        if (candidate == null || candidate.generation() != generation.get()) return false;
        // A successful revision check renews unchanged snapshots without reloading the full catalogue.
        Instant confirmed = verifiedAt.isAfter(candidate.loadedAt()) ? verifiedAt : candidate.loadedAt();
        return confirmed.plus(ttl).isAfter(clock.instant());
    }

    private Optional<T> hit(Entry<T> current) {
        hits.increment();
        return Optional.of(current.data());
    }
}
