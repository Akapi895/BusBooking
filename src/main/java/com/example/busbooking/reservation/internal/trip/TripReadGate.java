package com.example.busbooking.reservation.internal.trip;

import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Work-conserving read limit. A shared search can unblock many HTTP requests.
 * Alternate the two FIFO queues under contention so neither can starve.
 */
final class TripReadGate {
    private final ArrayDeque<CountDownLatch> shared = new ArrayDeque<>();
    private final ArrayDeque<CountDownLatch> ordinary = new ArrayDeque<>();
    private int available;
    private boolean preferShared = true;

    TripReadGate(int capacity) {
        available = capacity;
    }

    boolean acquire(boolean coalesced, long timeout, TimeUnit unit) throws InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        var queue = coalesced ? shared : ordinary;
        CountDownLatch waiter;
        synchronized (this) {
            if (available > 0) {
                available--;
                return true;
            }
            waiter = new CountDownLatch(1);
            queue.addLast(waiter);
        }
        boolean acquired = false;
        try {
            acquired = waiter.await(timeout, unit);
            return acquired;
        } finally {
            if (!acquired) {
                synchronized (this) {
                    // A release may have handed us the slot just as the wait ended.
                    if (!queue.remove(waiter)) release();
                }
            }
        }
    }

    synchronized void release() {
        if (shared.isEmpty() && ordinary.isEmpty()) {
            available++;
            preferShared = true;
            return;
        }
        boolean serveShared = !shared.isEmpty() && (preferShared || ordinary.isEmpty());
        preferShared = !serveShared;
        (serveShared ? shared : ordinary).removeFirst().countDown();
    }
}
