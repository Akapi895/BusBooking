/**
 * Contracts only the Workflows module uses: locking catalogue rows a trip depends on, and the usage guard that
 * Workflows provide so Catalogue can refuse to change entries that trips still use.
 */
@NamedInterface("coordination")
package com.example.busbooking.catalogue.api.coordination;

import org.springframework.modulith.NamedInterface;
