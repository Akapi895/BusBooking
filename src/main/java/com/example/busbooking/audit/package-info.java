/**
 * Durable audit trail. Modules record events through {@code audit.api}; events are staged in the application
 * database inside the caller's transaction and shipped to a separate, append-only audit database by a worker.
 */
@ApplicationModule(displayName = "Audit", allowedDependencies = {"platform::api"})
package com.example.busbooking.audit;

import org.springframework.modulith.ApplicationModule;
