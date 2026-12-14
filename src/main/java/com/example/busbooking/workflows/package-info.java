/**
 * Use cases that span modules (trip scheduling against the catalogue, trip cancellation with refunds and
 * notices, catalogue changes guarded by trip usage). Workflows call module APIs; no module calls Workflows.
 */
@ApplicationModule(displayName = "Workflows", allowedDependencies = {
        "reservation::commands", "reservation::read", "reservation::coordination",
        "catalogue::read", "catalogue::coordination",
        "discovery::api", "identity::api", "notification::api", "audit::api", "platform::api"})
package com.example.busbooking.workflows;

import org.springframework.modulith.ApplicationModule;
