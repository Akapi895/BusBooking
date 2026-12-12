package com.example.busbooking.architecture;

import com.example.busbooking.BusBookingApplication;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural gate (Cổng S): the application must decompose into exactly the six business modules plus the
 * workflows and platform support modules, and every cross-module reference must go through an allowed
 * named interface. A failure here blocks the build.
 */
class ModularityTests {
    static final ApplicationModules MODULES = ApplicationModules.of(BusBookingApplication.class);

    @Test
    void detectsExactlyTheEightAgreedModules() {
        assertThat(MODULES.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .containsExactlyInAnyOrder("core", "catalogue", "discovery", "identity", "notification", "audit",
                        "workflows", "platform");
    }

    @Test
    void modulesOnlyUseAllowedNamedInterfaces() {
        MODULES.verify();
    }

    @Test
    void writesModuleDocumentation() {
        new Documenter(MODULES)
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml()
                .writeModuleCanvases();
    }
}
