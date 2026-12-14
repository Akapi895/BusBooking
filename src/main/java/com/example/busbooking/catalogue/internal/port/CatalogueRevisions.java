package com.example.busbooking.catalogue.internal.port;

public interface CatalogueRevisions {
    record Revision(long trips, long locations) { }

    Revision read();
}
