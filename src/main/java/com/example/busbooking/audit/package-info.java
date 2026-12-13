/** Transactional, append-only audit trail in the audit schema of the application database. */
@ApplicationModule(displayName = "Audit", allowedDependencies = {"platform::api"})
package com.example.busbooking.audit;

import org.springframework.modulith.ApplicationModule;
