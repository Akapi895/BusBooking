package com.example.busbooking.platform.internal.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the modules' timers; each module keeps its jobs in its own scheduling classes. */
@Configuration
@EnableScheduling
class SchedulingConfig { }
