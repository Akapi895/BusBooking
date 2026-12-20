package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;
import com.example.busbooking.platform.api.ErrorResponse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.busbooking.platform.api.TravelTime;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping("/api/trips")
public class TripController {
    private final TripDiscovery discovery;
    private final long waitMs;
    private final Counter coalescingTimeouts;
    private final Counter sharedFailures;
    private final Clock clock;
    private final ConcurrentHashMap<PageQuery, CompletableFuture<PageResult<TripView>>> inFlight =
            new ConcurrentHashMap<>();

    public TripController(TripDiscovery discovery, @Value("${discovery.coalescing-wait-ms:500}") long waitMs,
                          Clock clock, MeterRegistry metrics) {
        if (waitMs <= 0) throw new IllegalArgumentException("discovery.coalescing-wait-ms must be positive");
        this.discovery = discovery;
        this.waitMs = waitMs;
        this.clock = clock;
        this.coalescingTimeouts = metrics.counter("trip.read.coalescing.timeouts");
        this.sharedFailures = metrics.counter("trip.read.coalescing.shared.failures");
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "TripView by default, TripListItem when compact=true.",
            content = @Content(mediaType = "application/json", array = @ArraySchema(
                    schema = @Schema(type = "object", anyOf = {TripView.class, TripListItem.class}))))
    @ApiResponse(responseCode = "400", description = "departureDate is outside [yesterday, today + 1 year]",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Timed out waiting for a shared search or database unavailable.",
            headers = @Header(name = "Retry-After", description = "Retry delay in seconds",
                    schema = @Schema(type = "integer")),
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<List<?>> searchTrips(
            @RequestParam(required = false) Long originId,
            @RequestParam(required = false) Long destinationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate departureDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean compact) {
        var pagination = new PageQuery(page, size);
        if (departureDate != null) requireSearchableDate(departureDate);
        var result = originId == null && destinationId == null && departureDate == null
                ? unfiltered(pagination) : discovery.search(originId, destinationId, departureDate, page, size);
        // Project after coalescing so both representations share the same query and exact total.
        List<?> items = compact ? result.items().stream().map(TripListItem::from).toList() : result.items();
        return ResponseEntity.ok().headers(headers -> result.headers().forEach(headers::set)).body(items);
    }

    // Only overlapping public requests for the same unfiltered page can share the
    // expensive exact count. Never retain completed pages or run work on a shared pool.
    private PageResult<TripView> unfiltered(PageQuery page) {
        var request = new CompletableFuture<PageResult<TripView>>();
        var active = inFlight.putIfAbsent(page, request);
        if (active != null) {
            try {
                // A waiter's deadline must not complete or cancel the shared query.
                return active.get(waitMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                coalescingTimeouts.increment();
                throw new SearchUnavailable(ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new SearchUnavailable(ex);
            } catch (ExecutionException ex) {
                sharedFailures.increment();
                if (ex.getCause() instanceof RuntimeException failure) throw failure;
                if (ex.getCause() instanceof Error error) throw error;
                throw new IllegalStateException(ex.getCause());
            }
        }
        try {
            var result = discovery.search(null, null, null, page.page(), page.size());
            inFlight.remove(page, request);
            request.complete(result);
            return result;
        } catch (RuntimeException | Error failure) {
            inFlight.remove(page, request);
            request.completeExceptionally(failure);
            throw failure;
        }
    }

    // Yesterday covers clients in time zones behind Vietnam.
    private void requireSearchableDate(LocalDate date) {
        LocalDate today = TravelTime.now(clock).toLocalDate();
        if (date.isBefore(today.minusDays(1)) || date.isAfter(today.plusYears(1))) {
            throw new DepartureDateOutOfRange();
        }
    }

    public static final class DepartureDateOutOfRange extends ApiException {
        public DepartureDateOutOfRange() {
            super(null, ApiError.of(400, "VALIDATION_ERROR", "Request validation failed")
                    .withDetail("departureDate", "Must be between yesterday and one year from today"));
        }
    }

    private static final class SearchUnavailable extends ApiException {
        SearchUnavailable(Exception cause) {
            super(null, ApiError.of(503, "SERVICE_UNAVAILABLE", "Please retry shortly")
                    .withHeader("Retry-After", "1"), cause);
        }
    }

    @GetMapping("/{tripId}")
    public ResponseEntity<TripView> getTripById(@PathVariable Long tripId) {
        return ResponseEntity.ok(discovery.detail(tripId));
    }
}
