package com.example.busbooking.platform.internal.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the modules' timers; each module keeps its jobs in its own scheduling classes. */
@Configuration
class SchedulingConfig {
    @Bean
    ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.threadNamePrefix("maintenance-").build();
    }

    // Slow SMTP must never occupy the timer threads that release seats.
    @Bean
    ThreadPoolTaskScheduler deliveryScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.poolSize(2).threadNamePrefix("delivery-").build();
    }

    @Bean
    ThreadPoolTaskScheduler watchdogScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.poolSize(1).threadNamePrefix("watchdog-").build();
    }

    /** The one-shot migrate job (app.migrate-only) exits after Flyway and must not start any job. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "app.migrate-only", havingValue = "false", matchIfMissing = true)
    static class Timers { }
}
