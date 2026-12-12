/**
 * M01 Trip &amp; Booking Core: trips, vehicle schedule, seat inventory, bookings, refunds and idempotency.
 * It owns every write to trips, bookings and booking_idempotency_keys.
 */
@ApplicationModule(displayName = "Trip & Booking Core", allowedDependencies = {"notification::api", "audit::api", "platform::api"})
package com.example.busbooking.core;

import org.springframework.modulith.ApplicationModule;
