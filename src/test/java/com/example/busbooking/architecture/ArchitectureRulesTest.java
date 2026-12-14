package com.example.busbooking.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.example.busbooking.architecture.TableOwnership.TABLE_OWNERS;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/** Module rules Spring Modulith does not check by itself. */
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

    /** The root package is bootstrap only: business code belongs to a module. */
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
                        ROOT + ".reservation..", ROOT + ".reporting..", ROOT + ".catalogue..", ROOT + ".discovery..", ROOT + ".identity..",
                        ROOT + ".notification..", ROOT + ".audit..", ROOT + ".workflows..")
                .check(MAIN);
    }

    @Test
    void reservationUsesInventoryContractsBetweenTripAndBooking() {
        String domain = ROOT + ".reservation.internal.";
        for (String side : java.util.List.of("trip", "booking", "inventory")) {
            var others = java.util.stream.Stream.of("trip", "booking", "persistence", "web", "scheduling")
                    .filter(name -> !name.equals(side)).map(name -> domain + name + "..").toArray(String[]::new);
            noClasses().that().resideInAPackage(domain + side + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(others).check(MAIN);
        }
    }

    @Test
    void controllersDoNotOwnTransactions() {
        classes().that().areAnnotatedWith(RestController.class)
                .should().notBeAnnotatedWith(Transactional.class).check(MAIN);
        methods().that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                .should().notBeAnnotatedWith(Transactional.class).check(MAIN);
    }

    static final com.tngtech.archunit.lang.ArchRule NO_NESTED_TRANSACTIONS = classes()
            .should(new ArchCondition<JavaClass>("not nest business transactions") {
                @Override
                public void check(JavaClass type, ConditionEvents events) {
                    type.tryGetAnnotationOfType(Transactional.class)
                            .ifPresent(tx -> checkPropagation(tx, type.getName(), events));
                    for (var method : type.getMethods()) {
                        method.tryGetAnnotationOfType(Transactional.class)
                                .ifPresent(tx -> checkPropagation(tx, method.getFullName(), events));
                    }
                    // Propagation constants are inlined in bytecode. Guard configuration sites instead.
                    for (var call : type.getConstructorCallsFromSelf()) {
                        if (call.getTargetOwner().getName().equals("org.springframework.transaction.support.DefaultTransactionDefinition")
                                && call.getTarget().getRawParameterTypes().stream().anyMatch(p -> p.isEquivalentTo(int.class))) {
                            events.add(SimpleConditionEvent.violated(call, call.getDescription()));
                        }
                    }
                    for (var call : type.getMethodCallsFromSelf()) {
                        if (!call.getTargetOwner().getPackageName().startsWith("org.springframework.transaction.")) continue;
                        String name = call.getName();
                        if (type.getName().equals(ROOT + ".audit.internal.JdbcAuditRecorder")
                                && call.getOrigin().getName().equals("<init>") && name.equals("setPropagationBehavior")) {
                            continue; // ADR-006: only recordOutcome after completion.
                        }
                        if (name.startsWith("setPropagationBehavior") || name.equals("withPropagation")) {
                            events.add(SimpleConditionEvent.violated(call, call.getDescription()));
                        }
                    }
                }

                private void checkPropagation(Transactional tx, String subject, ConditionEvents events) {
                    if (tx.propagation() == Propagation.REQUIRES_NEW) {
                        events.add(SimpleConditionEvent.violated(subject, subject + " uses REQUIRES_NEW"));
                    }
                }
            });

    @Test
    void noStepRunsInItsOwnNestedTransaction() {
        NO_NESTED_TRANSACTIONS.check(MAIN);
    }

    @Test
    void deliveryAndWatchdogRunSeparatelyFromMaintenance() {
        for (JavaClass type : MAIN) {
            boolean delivery = type.getPackageName().startsWith(ROOT + ".notification.");
            boolean watchdog = type.getName().equals(ROOT + ".platform.internal.config.WorkerWatchdog");
            for (var method : type.getMethods()) {
                method.tryGetAnnotationOfType(Scheduled.class).ifPresent(timer ->
                        assertThat(timer.scheduler()).as(method.getFullName())
                                .isEqualTo(watchdog ? "watchdogScheduler" : delivery ? "deliveryScheduler" : ""));
            }
        }
    }

    static void checkEntityOwner(JavaClass type) {
        String module = type.getPackageName().substring(ROOT.length() + 1).split("\\.")[0];
        String table = type.getAnnotationOfType(Table.class).name();
        assertThat(TABLE_OWNERS.get(table)).as("%s maps %s", type.getName(), table).isEqualTo(module);
    }

    @Test
    void entitiesMapOnlyOwnedTables() {
        MAIN.stream().filter(type -> type.isAnnotatedWith(Entity.class)).forEach(ArchitectureRulesTest::checkEntityOwner);
    }

    // Match unqualified, quoted and schema-qualified SQL, including escaped quotes in Java strings.
    private static final Pattern SQL_TABLE = Pattern.compile(
            "(?i)\\b(?:from|join|into|update|truncate(?:\\s+table)?|using)\\s+(?:only\\s+)?"
            + "(?:\"?\\w+\"?\\s*\\.\\s*)?\"?(\\w+)\"?");

    static List<String> sqlOwnershipViolations(Path sources) throws IOException {
        var violations = new ArrayList<String>();
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String module = sources.relativize(file).getName(0).toString();
                var matches = SQL_TABLE.matcher(Files.readString(file).replace("\\\"", "\""));
                while (matches.find()) {
                    String table = matches.group(1).toLowerCase(java.util.Locale.ROOT);
                    String owner = TABLE_OWNERS.get(table);
                    if (owner != null && !owner.equals(module)) {
                        violations.add(file.getFileName() + " (" + module + ") -> " + table);
                    }
                }
            }
        }
        return violations;
    }

    @Test
    void sqlOnlyNamesTablesOfItsOwnModule() throws IOException {
        assertThat(sqlOwnershipViolations(Path.of("src/main/java/com/example/busbooking"))).isEmpty();
    }
}
