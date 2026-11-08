package com.workix;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the modular-monolith structure (NFR-06). Fails the build when a module:
 * <ul>
 *   <li>uses another module's internal (non-API) types,</li>
 *   <li>takes part in a dependency cycle between modules, or</li>
 *   <li>is renamed or removed without updating the agreed module list.</li>
 * </ul>
 */
class ModularityTests {

    static final ApplicationModules modules = ApplicationModules.of(WorkixApplication.class);

    @Test
    void modulesRespectBoundariesAndHaveNoCycles() {
        modules.verify();
    }

    @Test
    void containsExactlyTheDocumentedModules() {
        assertThat(modules.stream().map(ApplicationModule::getIdentifier).map(Object::toString))
                .containsExactlyInAnyOrder(
                        "shared",
                        "organization", "identity", "equipment", "maintenance", "workorder",
                        "failureanalysis", "priority", "inventory", "analytics", "recommendation",
                        "notification", "audit");
    }

    @Test
    void sharedKernelExposesOnlyItsNamedInterfaces() {
        ApplicationModule shared = modules.getModuleByName("shared").orElseThrow();

        assertThat(shared.getNamedInterfaces().stream().map(ni -> ni.getName()))
                .contains("domain", "error", "web");
        assertThat(shared.getNamedInterfaces().getByName("internal")).isEmpty();
    }

    /** Writes module diagrams and a module canvas to target/spring-modulith-docs for the technical docs. */
    @Test
    void writeDocumentation() {
        new Documenter(modules)
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml()
                .writeModuleCanvases();
    }
}
