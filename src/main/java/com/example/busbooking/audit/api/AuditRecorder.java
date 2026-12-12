package com.example.busbooking.audit.api;

public interface AuditRecorder {
    /**
     * Records the event in the caller's transaction, which must exist: it commits with the change it describes,
     * and if it cannot be written the change rolls back.
     */
    void record(AuditEvent event);

    /**
     * Records an event that must outlive the request's own transaction, such as a refused login or an invalid
     * code: written in a separate transaction once the current one has ended (or at once if there is none).
     */
    void recordOutcome(AuditEvent event);
}
