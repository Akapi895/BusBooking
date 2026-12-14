package com.example.busbooking.workflows.internal.web;

import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.discovery.api.TripViews;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.workflows.internal.trip.TripScheduling;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/admin/trips")
@SecurityRequirement(name = "bearerAuth")
public class AdminTripController {
    private final TripScheduling scheduling;
    private final TripReadQueries trips;
    private final TripViews views;

    public AdminTripController(TripScheduling scheduling, TripReadQueries trips, TripViews views) {
        this.scheduling = scheduling;
        this.trips = trips;
        this.views = views;
    }

    @GetMapping
    @Operation(summary = "List trips in all states with optional admin filters")
    public ResponseEntity<List<TripView>> list(
            @RequestParam(required = false) Long routeId,
            @RequestParam(required = false) TripStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate departureDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = trips.listForAdmin(routeId, status, departureDate, new PageQuery(page, size));
        return ResponseEntity.ok().headers(headers -> result.headers().forEach(headers::set))
                .body(views.describe(result.items()));
    }

    @PostMapping
    @Operation(summary = "Create a scheduled trip using the vehicle capacity")
    @ApiResponse(responseCode = "201", description = "Scheduled trip created")
    public ResponseEntity<TripView> create(@Valid @RequestBody TripRequest request) {
        TripView response = views.describe(scheduling.create(request.toCommand()));
        return ResponseEntity.created(URI.create("/api/trips/" + response.id())).body(response);
    }

    @PutMapping("/{tripId}")
    @Operation(summary = "Update a scheduled trip while preserving confirmed booked seats")
    public TripView update(@PathVariable Long tripId, @Valid @RequestBody TripRequest request) {
        return views.describe(scheduling.update(tripId, request.toCommand()));
    }

    @DeleteMapping("/{tripId}")
    @Operation(summary = "Cancel a trip",
            description = "Held bookings are cancelled, confirmed bookings become refunds owed and each customer is "
                    + "emailed. Repeated cancellation returns the cancelled trip.")
    public TripView cancel(@PathVariable Long tripId) {
        return views.describe(scheduling.cancel(tripId).trip());
    }
}
