package com.example.busbooking.architecture.violation;

/** Deliberately misplaced: business logic in the root package instead of a module. */
public class Pricing {
    public long total(long unitPrice, int quantity) { return unitPrice * quantity; }
}
