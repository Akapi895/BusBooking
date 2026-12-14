package com.example.busbooking.architecture;

import com.example.busbooking.architecture.commands.CommandsApplication;
import com.example.busbooking.architecture.cycle.CycleApplication;
import com.example.busbooking.architecture.violation.ViolatingApplication;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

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
    void modulithRejectsAReadOnlyModuleUsingCommands() {
        // Mirrors discovery -> reservation::commands: search may only use inventory::read.
        var modules = ApplicationModules.of(CommandsApplication.class, location -> true);
        assertThatThrownBy(modules::verify)
                .hasMessageContaining("Module 'search' depends on")
                .hasMessageContaining("inventory.api.commands.Reserve");
    }

    @Test
    void modulithRejectsACycleEvenWhenEachEdgeIsAllowed() {
        var modules = ApplicationModules.of(CycleApplication.class, location -> true);
        assertThatThrownBy(modules::verify).hasMessageContaining("Cycle detected");
    }

    @Test
    void rootRuleCatchesBusinessCodeInTheRootPackage() {
        var classes = new ClassFileImporter().importPackages("com.example.busbooking.architecture.violation");
        assertThatThrownBy(() -> ArchitectureRulesTest
                .rootHoldsOnly("com.example.busbooking.architecture.violation", "ViolatingApplication").check(classes))
                .hasMessageContaining("violation.Pricing");
    }

    @Test
    void requiresNewRuleCatchesANestedTransaction() {
        var classes = new ClassFileImporter().importPackages("com.example.busbooking.architecture.violation");
        assertThatThrownBy(() -> ArchitectureRulesTest.NO_NESTED_TRANSACTIONS.check(classes))
                .hasMessageContaining("Shipment.ship() uses REQUIRES_NEW");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    static class Nested {
        void configure(TransactionTemplate template) {
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }

        TransactionDefinition definition() {
            return new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        }
    }

    @Test
    void rejectsClassAndTemplatePropagationOverrides() {
        var classes = new ClassFileImporter().importClasses(Nested.class);
        assertThatThrownBy(() -> ArchitectureRulesTest.NO_NESTED_TRANSACTIONS.check(classes))
                .hasMessageContaining("Nested uses REQUIRES_NEW").hasMessageContaining("setPropagationBehavior")
                .hasMessageContaining("DefaultTransactionDefinition");
    }

    @jakarta.persistence.Table(name = "trips")
    static class ForeignTrip { }

    @Test
    void rejectsForeignEntityMapping() {
        var type = new ClassFileImporter().importClasses(ForeignTrip.class).get(ForeignTrip.class);
        assertThatThrownBy(() -> ArchitectureRulesTest.checkEntityOwner(type)).hasMessageContaining("maps trips");
    }

    @Test
    void sqlOwnershipScanFlagsAnotherModulesTable(@TempDir Path sources) throws Exception {
        Path file = sources.resolve("catalogue/internal/Leak.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "class Leak { String sql = \"SELECT 1 FROM public.trips t JOIN \\\"public\\\".\\\"bookings\\\" b ON b.trip_id = t.id\"; }");
        assertThat(ArchitectureRulesTest.sqlOwnershipViolations(sources))
                .containsExactlyInAnyOrder("Leak.java (catalogue) -> trips", "Leak.java (catalogue) -> bookings");
    }
}
