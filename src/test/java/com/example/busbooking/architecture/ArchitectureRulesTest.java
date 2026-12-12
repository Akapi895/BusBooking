package com.example.busbooking.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/** Rules Spring Modulith does not check by itself (Cổng S, MM06–MM10). */
class ArchitectureRulesTest {
    static final String ROOT = "com.example.busbooking";
    static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    @Test
    void publishedContractsHoldNoPersistence() {
        noClasses().that().resideInAPackage(ROOT + ".*.api..")
                .should().beAnnotatedWith(Entity.class)
                .orShould().beAssignableTo(Repository.class)
                .orShould().dependOnClassesThat().areAssignableTo(JdbcTemplate.class)
                .orShould().dependOnClassesThat().resideInAPackage("..internal..")
                .check(MAIN);
    }

    /** The root package is bootstrap only: business code belongs to a module (spec §6.6). */
    static com.tngtech.archunit.lang.ArchRule rootHoldsOnly(String root, String bootstrapClass) {
        return classes().that().resideInAPackage(root)
                .should().haveNameMatching(Pattern.quote(root + "." + bootstrapClass) + "(\\$.*)?")
                .as("the root package " + root + " holds only " + bootstrapClass);
    }

    @Test
    void rootPackageHoldsOnlyTheApplicationClass() {
        rootHoldsOnly(ROOT, "BusBookingApplication").check(MAIN);
    }

    @Test
    void platformDependsOnNoBusinessModule() {
        noClasses().that().resideInAPackage(ROOT + ".platform..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".core..", ROOT + ".catalogue..", ROOT + ".discovery..", ROOT + ".identity..",
                        ROOT + ".notification..", ROOT + ".audit..", ROOT + ".workflows..")
                .check(MAIN);
    }

    @Test
    void controllersDoNotOwnTransactions() {
        classes().that().areAnnotatedWith(RestController.class)
                .should().notBeAnnotatedWith(Transactional.class).check(MAIN);
        methods().that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .should().notBeAnnotatedWith(Transactional.class).check(MAIN);
    }

    static final com.tngtech.archunit.lang.ArchRule NO_NESTED_TRANSACTIONS = methods()
            .that().areAnnotatedWith(Transactional.class)
            .should(new ArchCondition<JavaMethod>("not use REQUIRES_NEW") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    if (method.getAnnotationOfType(Transactional.class).propagation() == Propagation.REQUIRES_NEW) {
                        events.add(SimpleConditionEvent.violated(method, method.getFullName() + " uses REQUIRES_NEW"));
                    }
                }
            });

    @Test
    void noStepRunsInItsOwnNestedTransaction() {
        NO_NESTED_TRANSACTIONS.check(MAIN);
    }

    /** Owner of every table; a module's SQL may only name its own tables (FKs across modules are allowed). */
    static final Map<String, String> TABLE_OWNERS = Map.ofEntries(
            Map.entry("trips", "core"), Map.entry("bookings", "core"), Map.entry("booking_idempotency", "core"),
            Map.entry("locations", "catalogue"), Map.entry("routes", "catalogue"), Map.entry("vehicles", "catalogue"),
            Map.entry("bus_operators", "catalogue"),
            Map.entry("users", "identity"), Map.entry("roles", "identity"), Map.entry("email_verifications", "identity"),
            Map.entry("password_resets", "identity"), Map.entry("refresh_tokens", "identity"),
            Map.entry("notification_jobs", "notification"),
            Map.entry("audit_delivery_state", "audit"), Map.entry("audit_events", "audit"), Map.entry("audit_log", "audit"));

    static List<String> sqlOwnershipViolations(Path sources) throws IOException {
        var violations = new ArrayList<String>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String module = sources.relativize(file).getName(0).toString();
                String code = Files.readString(file);
                TABLE_OWNERS.forEach((table, owner) -> {
                    if (owner.equals(module)) return;
                    var sql = Pattern.compile("(?i)\\b(from|join|into|update|exists\\s*\\(\\s*select\\s+1\\s+from)\\s+"
                            + table + "\\b");
                    if (sql.matcher(code).find()) violations.add(file.getFileName() + " (" + module + ") -> " + table);
                });
            }
        }
        return violations;
    }

    @Test
    void sqlOnlyNamesTablesOfItsOwnModule() throws IOException {
        assertThat(sqlOwnershipViolations(Path.of("src/main/java/com/example/busbooking"))).isEmpty();
    }
}
