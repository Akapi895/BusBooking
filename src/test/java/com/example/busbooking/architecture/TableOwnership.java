package com.example.busbooking.architecture;

import java.util.Map;

public final class TableOwnership {
    private TableOwnership() { }

    /** Owner of every table; a module's SQL may only name its own tables (FKs across modules are allowed). */
    public static final Map<String, String> TABLE_OWNERS = Map.ofEntries(
            Map.entry("trips", "reservation"), Map.entry("bookings", "reservation"), Map.entry("booking_idempotency", "reservation"),
            Map.entry("locations", "catalogue"), Map.entry("routes", "catalogue"), Map.entry("vehicles", "catalogue"),
            Map.entry("bus_operators", "catalogue"), Map.entry("catalogue_revision", "catalogue"),
            Map.entry("users", "identity"), Map.entry("roles", "identity"), Map.entry("email_verifications", "identity"),
            Map.entry("password_resets", "identity"), Map.entry("refresh_tokens", "identity"),
            Map.entry("notification_jobs", "notification"),
            Map.entry("audit_log", "audit"));
}
