/**
 * Reservation: trips, vehicle schedule, seat inventory, bookings, refunds and idempotency.
 * It owns every write to trips, bookings and booking_idempotency.
 */
@ApplicationModule(displayName = "Reservation", allowedDependencies = {"audit::api", "platform::api"})
package com.example.busbooking.reservation;

import org.springframework.modulith.ApplicationModule;
