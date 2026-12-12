package com.example.busbooking.platform;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@ApplicationModuleTest
@ActiveProfiles("test")
class PlatformModuleTest {
    @Autowired @Qualifier("taskScheduler") ThreadPoolTaskScheduler maintenance;
    @Autowired @Qualifier("deliveryScheduler") ThreadPoolTaskScheduler delivery;

    @Test
    void maintenanceRunsEvenWhenBothDeliveryThreadsAreBusy() throws Exception {
        var busy = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try {
            for (int i = 0; i < 2; i++) {
                delivery.submit(() -> {
                    busy.countDown();
                    release.await();
                    return null;
                });
            }
            assertThat(busy.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(maintenance.submit(() -> "ready").get(5, TimeUnit.SECONDS)).isEqualTo("ready");
        } finally {
            release.countDown();
        }
    }
}
