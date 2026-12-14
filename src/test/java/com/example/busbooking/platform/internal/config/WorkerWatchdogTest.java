package com.example.busbooking.platform.internal.config;

import com.example.busbooking.platform.api.JobMonitor;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class WorkerWatchdogTest {
    @Test
    void exportsTheMetricUsedByTheStallAlert() {
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            var monitor = new JobMonitor(registry, "mail_delivery", 1000);
            monitor.run(() -> {});
            assertThat(registry.scrape()).contains("background_worker_success_age_seconds{worker=\"mail_delivery\"}");
        } finally {
            registry.close();
        }
    }

    @Test
    void reportsOneOutageAndRecoveryEvenWithNoPendingWork(CapturedOutput output) {
        var clock = new MockClock();
        var registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
        try {
            var monitor = new JobMonitor(registry, "hold_expiry", 1000);
            var watchdog = new WorkerWatchdog(registry);
            clock.add(Duration.ofSeconds(179));
            watchdog.check();
            assertThat(output.getAll()).doesNotContain("WORKER_STALLED");
            assertThat(registry.get("background.worker.lag").gauge().value()).isEqualTo(179);
            assertThatThrownBy(() -> monitor.run(() -> {
                clock.add(Duration.ofSeconds(1));
                throw new IllegalStateException();
            })).isInstanceOf(IllegalStateException.class);
            watchdog.check();
            watchdog.check();
            assertThat(output.getAll()).containsOnlyOnce("WORKER_STALLED worker=hold_expiry");
            assertThat(registry.get("background.worker.failures").counter().count()).isEqualTo(1);
            assertThat(registry.get("background.worker.last.success").gauge().value()).isZero();
            monitor.run(() -> clock.add(Duration.ofSeconds(2)));
            watchdog.check();
            watchdog.check();
            assertThat(output.getAll()).containsOnlyOnce("WORKER_RECOVERED worker=hold_expiry");
            assertThat(registry.get("background.worker.last.success").gauge().value()).isEqualTo(182);
            assertThat(registry.get("background.worker.success.age").gauge().value()).isZero();
            clock.add(Duration.ofSeconds(3));
            assertThat(registry.get("background.worker.lag").gauge().value()).isEqualTo(2);
            assertThat(registry.get("background.worker.duration").timer().totalTime(TimeUnit.SECONDS))
                    .isEqualTo(3);
        } finally {
            registry.close();
        }
    }
}
