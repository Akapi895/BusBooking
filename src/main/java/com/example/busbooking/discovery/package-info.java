/** Discovery: public trip search and trip detail, read-only over Reservation and Catalogue read contracts. */
@ApplicationModule(displayName = "Discovery", allowedDependencies = {"reservation::read", "catalogue::read", "platform::api"})
package com.example.busbooking.discovery;

import org.springframework.modulith.ApplicationModule;
