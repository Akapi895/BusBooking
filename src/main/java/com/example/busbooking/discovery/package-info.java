/** M03 Discovery: public trip search and trip detail, read-only over Core and Catalogue read contracts. */
@ApplicationModule(displayName = "Discovery", allowedDependencies = {"core::read", "catalogue::read", "platform::api"})
package com.example.busbooking.discovery;

import org.springframework.modulith.ApplicationModule;
