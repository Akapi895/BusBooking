package com.example.busbooking.architecture;

import java.util.Map;

public final class TableOwnership {
    private TableOwnership() { }

    /** Owner of every table; a module's SQL may only name its own tables (FKs across modules are allowed). */
    public static final Map<String, String> TABLE_OWNERS = Map.ofEntries(
            Map.entry("trips", "core"), Map.entry("bookings", "core"), Map.entry("booking_idempotency", "core"),
            Map.entry("locations", "catalogue"), Map.entry("routes", "catalogue"), Map.entry("vehicles", "catalogue"),
            Map.entry("bus_operators", "catalogue"),
            Map.entry("users", "identity"), Map.entry("roles", "identity"), Map.entry("email_verifications", "identity"),
            Map.entry("password_resets", "identity"), Map.entry("refresh_tokens", "identity"),
            Map.entry("notification_jobs", "notification"),
            Map.entry("verification_outbox", "retired"), Map.entry("audit_events", "audit"), Map.entry("audit_log", "audit"));
}
