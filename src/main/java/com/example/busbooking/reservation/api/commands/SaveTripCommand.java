package com.example.busbooking.reservation.api.commands;

import com.example.busbooking.platform.api.BusinessException;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record SaveTripCommand(Long routeId, Long vehicleId, LocalDateTime departureTime,
                              LocalDateTime arrivalTime, BigDecimal price) {
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");

    /** Field rules only; references and schedule are checked under lock by the use case. */
    public void validate() {
        if (routeId == null || routeId <= 0 || vehicleId == null || vehicleId <= 0
                || departureTime == null || arrivalTime == null || !arrivalTime.isAfter(departureTime)
                || price == null || price.signum() < 0 || price.scale() > 2 || price.compareTo(MAX_PRICE) > 0) {
            throw new BusinessException("Invalid trip times, price or references");
        }
    }
}
