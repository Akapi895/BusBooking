package com.example.busbooking.architecture.violation.shipping.internal;

import com.example.busbooking.architecture.violation.billing.internal.Invoice;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Deliberately forbidden: reaches into another module's internals and nests a transaction. */
public class Shipment {
    private Invoice invoice;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ship() { }

    static final String SQL = "SELECT id FROM trips WHERE id = ?";
}
