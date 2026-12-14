package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.read.TripStatus;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "trips")
public class TripEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "route_id", nullable = false)
    private Long routeId;

    @Column(name = "vehicle_id", nullable = false)
    private Long vehicleId;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "departure_time", nullable = false)
    private LocalDateTime departureTime;

    @Column(name = "arrival_time", nullable = false)
    private LocalDateTime arrivalTime;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "available_seats", nullable = false)
    private int availableSeats;

    @Column(name = "seat_capacity", nullable = false)
    private int seatCapacity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TripStatus status;

    public TripEntity() {
    }

    public void updateDetails(Long routeId, Long vehicleId, LocalDateTime departureTime,
                              LocalDateTime arrivalTime, BigDecimal price, int availableSeats, int seatCapacity,
                              TripStatus status) {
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
    public TripStatus getStatus() { return status; }
    public int getSeatCapacity() { return seatCapacity; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
