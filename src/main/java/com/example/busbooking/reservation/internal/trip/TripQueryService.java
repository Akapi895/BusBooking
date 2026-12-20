package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.reservation.api.coordination.TripUsageQueries;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.platform.api.TravelTime;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Service
public class TripQueryService implements TripReadQueries, TripUsageQueries {
    private final TripRepository trips;
    private final Clock clock;

    private final TripReadGate publicReads;
    private final Counter readTimeouts;
    private final Timer queueWait;
    private final Timer firstPage;
    private final Timer laterPage;
    private final Timer filtered;
    private final Timer detail;

    public TripQueryService(TripRepository trips, Clock clock,
                            @Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize,
                            MeterRegistry metrics) {
        this.trips = trips;
        this.clock = clock;
        // Bound the search/detail share before opening any transaction. Leave room for writes and jobs.
        this.publicReads = new TripReadGate(Math.max(1, poolSize * 3 / 5));
        this.readTimeouts = metrics.counter("trip.read.queue.timeouts");
        queueWait = metrics.timer("trip.read.queue.wait");
        firstPage = metrics.timer("trip.read.query", "kind", "first");
        laterPage = metrics.timer("trip.read.query", "kind", "later");
        filtered = metrics.timer("trip.read.query", "kind", "filtered");
        detail = metrics.timer("trip.read.query", "kind", "detail");
    }

    @Override
    public PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate departureDate,
                                                   int page, int size) {
        var pagination = new PageQuery(page, size);
        Timer timer = routeIds != null || departureDate != null ? filtered : page == 0 ? firstPage : laterPage;
        return publicRead(timer, routeIds == null && departureDate == null, () -> {
            var now = TravelTime.now(clock);
            return page == 0 ? trips.firstBookable(routeIds, departureDate, now, size)
                    : trips.searchBookable(routeIds, departureDate, now, pagination);
        });
    }

    @Override
    public Optional<TripSnapshot> findTrip(long tripId) {
        return publicRead(detail, false, () -> trips.findSnapshotById(tripId));
    }

    private <T> T publicRead(Timer timer, boolean coalesced, Supplier<T> query) {
        long started = System.nanoTime();
        try {
            if (!publicReads.acquire(coalesced, 1, TimeUnit.SECONDS)) {
                readTimeouts.increment();
                throw new QueryTimeoutException("Trip read queue timed out");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new QueryTimeoutException("Trip read interrupted", interrupted);
        }
        try {
            queueWait.record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
            return timer.record(query);
        } finally {
            publicReads.release();
        }
    }

    @Override
    public List<TripSnapshot> findTrips(Collection<Long> tripIds) {
        return trips.findSnapshotsByIdIn(tripIds);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<TripSnapshot> listForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page) {
        return trips.findForAdmin(routeId, status, departureDate, page);
    }

    @Override
    public boolean vehicleHasAnyTrips(long vehicleId) { return trips.vehicleHasAnyTrips(vehicleId); }

    @Override
    public boolean vehicleHasOperationalTrips(long vehicleId) { return trips.vehicleHasOperationalTrips(vehicleId); }

    @Override
    public boolean routeHasAnyTrips(long routeId) { return trips.routeHasAnyTrips(routeId); }

    @Override
    public boolean routeHasOperationalTrips(long routeId) { return trips.routeHasOperationalTrips(routeId); }

    @Override
    public boolean anyOperationalTrips(Collection<Long> vehicleIds) { return trips.anyOperationalTrips(vehicleIds); }
}
