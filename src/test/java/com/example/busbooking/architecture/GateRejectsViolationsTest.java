package com.example.busbooking.architecture;

import com.example.busbooking.architecture.violation.ViolatingApplication;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.modulith.core.ApplicationModules;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proves the structural gate fails the build on a forbidden dependency, not just that the real code passes. */
class GateRejectsViolationsTest {
    @Test
    void modulithRejectsAccessToAnotherModulesInternals() {
        // The fixture lives in test classes, which Modulith skips by default.
        var modules = ApplicationModules.of(ViolatingApplication.class, location -> true);
        assertThatThrownBy(modules::verify)
                .hasMessageContaining("Module 'shipping' depends on module 'billing'")
                .hasMessageContaining("billing.internal.Invoice");
    }

    @Test
    void requiresNewRuleCatchesANestedTransaction() {
        var classes = new ClassFileImporter().importPackages("com.example.busbooking.architecture.violation");
        assertThatThrownBy(() -> ArchitectureRulesTest.NO_NESTED_TRANSACTIONS.check(classes))
                .hasMessageContaining("Shipment.ship() uses REQUIRES_NEW");
    }

    @Test
    void sqlOwnershipScanFlagsAnotherModulesTable(@TempDir Path sources) throws Exception {
        Path file = sources.resolve("catalogue/internal/Leak.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Leak { String sql = \"SELECT 1 FROM trips t JOIN bookings b ON b.trip_id = t.id\"; }");
        assertThat(ArchitectureRulesTest.sqlOwnershipViolations(sources))
                .containsExactlyInAnyOrder("Leak.java (catalogue) -> trips", "Leak.java (catalogue) -> bookings");
    }
}
