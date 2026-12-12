package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.platform.api.PageQuery;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/trips")
public class TripController {
    private final TripDiscovery discovery;

    public TripController(TripDiscovery discovery) {
        this.discovery = discovery;
    }

    @GetMapping
    public ResponseEntity<List<TripView>> searchTrips(
            @RequestParam(required = false) Long originId,
            @RequestParam(required = false) Long destinationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate departureDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var pagination = new PageQuery(page, size);
        var result = discovery.search(originId, destinationId, departureDate, pagination.page(), pagination.size());
        return ResponseEntity.ok().headers(headers -> result.headers().forEach(headers::set))
                .body(result.items());
    }

    @GetMapping("/{tripId}")
    public ResponseEntity<TripView> getTripById(@PathVariable Long tripId) {
        return ResponseEntity.ok(discovery.detail(tripId));
    }
}
