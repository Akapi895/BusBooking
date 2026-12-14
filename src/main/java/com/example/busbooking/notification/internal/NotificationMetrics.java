package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationKind;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/** Sample shared DB state once per interval. Scraping a meter never opens a connection. */
final class NotificationMetrics {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationMetrics.class);
    private static final NotificationJobs.Backlog EMPTY = new NotificationJobs.Backlog(0, 0, 0);
    private final MeterRegistry registry;
    private final Counter expired;
    private final Map<NotificationKind, Counter> exhausted = new EnumMap<>(NotificationKind.class);
    private volatile Map<NotificationKind, NotificationJobs.Backlog> snapshot = Map.of();

    NotificationMetrics(MeterRegistry registry) {
        this.registry = registry;
        expired = registry.counter("notification.queue.expired");
        for (var kind : NotificationKind.values()) {
            if (kind != NotificationKind.TRIP_CANCELLED) {
                exhausted.put(kind, registry.counter("notification.queue.exhausted", "kind", kind.name()));
            }
            Gauge.builder("notification.queue.pending", this, m -> m.backlog(kind).pending())
                    .tag("kind", kind.name()).register(registry);
            Gauge.builder("notification.queue.oldest", this, m -> m.backlog(kind).oldestSeconds())
                    .baseUnit("seconds").tag("kind", kind.name()).register(registry);
            Gauge.builder("notification.queue.failed", this, m -> m.backlog(kind).failed())
                    .tag("kind", kind.name()).register(registry);
        }
    }

    private NotificationJobs.Backlog backlog(NotificationKind kind) {
        return snapshot.getOrDefault(kind, EMPTY);
    }

    void update(Map<NotificationKind, NotificationJobs.Backlog> next) {
        for (var kind : NotificationKind.values()) {
            var current = next.getOrDefault(kind, EMPTY);
            if ((kind == NotificationKind.VERIFY_EMAIL || kind == NotificationKind.PASSWORD_RESET)
                    && current.oldestSeconds() >= 60 && backlog(kind).oldestSeconds() < 60) {
                LOG.warn("NOTIFICATION_CODE_DELAYED kind={} pending={} oldestSeconds={}",
                        kind, current.pending(), current.oldestSeconds());
            }
        }
        snapshot = next;
    }

    void retried(NotificationKind kind) {
        registry.counter("notification.delivery.retries", "kind", kind.name()).increment();
    }

    void retired(NotificationJobs.Retirement retirement) {
        var counter = retirement.expired() ? expired : exhausted.get(retirement.kind());
        counter.increment(retirement.count());
    }

    void delivered(NotificationJobs.Job job, Instant now) {
        Timer.builder("notification.delivery.latency").tag("kind", job.kind().name())
                .serviceLevelObjectives(Duration.ofSeconds(1), Duration.ofSeconds(5),
                        Duration.ofSeconds(15), Duration.ofSeconds(30), Duration.ofMinutes(1),
                        Duration.ofMinutes(2), Duration.ofMinutes(10))
                .register(registry).record(Duration.between(job.createdAt(), now));
    }
}
