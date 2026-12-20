package com.example.busbooking.reservation.internal.trip;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class TripReadGateTest {
    private final TripReadGate gate = new TripReadGate(1);
    private final List<String> order = new CopyOnWriteArrayList<>();

    private Thread enqueue(String name, boolean shared) {
        Thread thread = Thread.ofPlatform().daemon().start(() -> {
            try {
                if (gate.acquire(shared, 10, TimeUnit.SECONDS)) {
                    order.add(name);
                    gate.release();
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        await().until(() -> thread.getState() == Thread.State.TIMED_WAITING);
        return thread;
    }

    @Test
    void alternatesQueuesAndSkipsCancelledWaiters() throws Exception {
        assertThat(gate.acquire(false, 0, TimeUnit.SECONDS)).isTrue();
        enqueue("detail", false);
        Thread cancelled = enqueue("cancelled", true);
        cancelled.interrupt();
        cancelled.join(2000);
        assertThat(cancelled.isAlive()).isFalse();
        enqueue("first", true);
        enqueue("later", true);
        enqueue("filtered", false);
        assertThat(gate.acquire(true, 1, TimeUnit.MILLISECONDS)).isFalse();
        gate.release();
        await().untilAsserted(() -> assertThat(order).containsExactly("first", "detail", "later", "filtered"));
        assertThat(gate.acquire(true, 1, TimeUnit.SECONDS)).isTrue();
        assertThat(gate.acquire(false, 0, TimeUnit.SECONDS)).isFalse();
        gate.release();
    }
}
