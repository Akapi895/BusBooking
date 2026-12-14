package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A scheduled run of a vehicle on a route. Route and vehicle belong to Catalogue and are referenced by ID;
 * {@code seatCapacity} is the capacity this trip sells, fixed when the vehicle is assigned.
 */
public class Trip {
    private final Long id;
    private final Long routeId;
    private final Long vehicleId;
    private final LocalDateTime departureTime;
    private final LocalDateTime arrivalTime;
    private final BigDecimal price;
    private final int availableSeats;
    private final int seatCapacity;
    private final TripStatus status;

    public Trip(Long id, Long routeId, Long vehicleId, LocalDateTime departureTime, LocalDateTime arrivalTime,
                BigDecimal price, int availableSeats, int seatCapacity, TripStatus status) {
        this.id = id;
        this.routeId = routeId;
        this.vehicleId = vehicleId;
        this.departureTime = departureTime;
        this.arrivalTime = arrivalTime;
        this.price = price;
        this.availableSeats = availableSeats;
        this.seatCapacity = seatCapacity;
        this.status = status;
    }

    public Long getId() { return id; }
    public Long getRouteId() { return routeId; }
    public Long getVehicleId() { return vehicleId; }
    public LocalDateTime getDepartureTime() { return departureTime; }
    public LocalDateTime getArrivalTime() { return arrivalTime; }
    public BigDecimal getPrice() { return price; }
    public int getAvailableSeats() { return availableSeats; }
    public int getSeatCapacity() { return seatCapacity; }
    public TripStatus getStatus() { return status; }

    public TripSnapshot snapshot() {
        return new TripSnapshot(id, routeId, vehicleId, departureTime, arrivalTime, price, availableSeats, status);
    }
}
