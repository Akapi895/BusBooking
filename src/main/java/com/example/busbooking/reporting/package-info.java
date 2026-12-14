/** Read-only composition of the administrative dashboard. */
@ApplicationModule(displayName = "Reporting", allowedDependencies = {"reservation::reporting", "catalogue::read"})
package com.example.busbooking.reporting;

import org.springframework.modulith.ApplicationModule;
