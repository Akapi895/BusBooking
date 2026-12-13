package com.example.busbooking.catalogue.api.read;

public interface CatalogueStatistics {
    record Counts(long locations, long operators, long routes, long vehicles) {}

    Counts totals();
}
