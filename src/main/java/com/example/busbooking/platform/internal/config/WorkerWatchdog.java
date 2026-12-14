package com.example.busbooking.platform.internal.config;

import com.example.busbooking.platform.api.JobMonitor;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/** Independent of the DB, mail pool and maintenance timers. Log once per outage and recovery. */
@Component
final class WorkerWatchdog {
    private static final Logger LOG = LoggerFactory.getLogger(WorkerWatchdog.class);
    private final MeterRegistry registry;
    private final Set<String> stalled = new HashSet<>();

    WorkerWatchdog(MeterRegistry registry) {
        this.registry = registry;
    }

    @Scheduled(scheduler = "watchdogScheduler", fixedDelay = 15_000)
    void check() {
        for (var gauge : registry.find(JobMonitor.SUCCESS_AGE).gauges()) {
            String worker = gauge.getId().getTag("worker");
            double age = gauge.value();
            if (age >= 180) {
                if (stalled.add(worker)) LOG.error("WORKER_STALLED worker={} ageSeconds={}", worker, age);
            } else if (stalled.remove(worker)) {
                LOG.info("WORKER_RECOVERED worker={}", worker);
            }
        }
    }
}
