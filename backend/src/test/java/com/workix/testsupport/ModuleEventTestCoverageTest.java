package com.workix.testsupport;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.workix.shared.tenant.OrganizationScopedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.events.ApplicationModuleListener;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the US-01.3 acceptance criterion "each module has a module test for the events it publishes and consumes"
 * true as modules grow:
 * <ul>
 *   <li>every event in a module's public API is referenced by a {@link WorkixModuleTest} in that module's test
 *       package (publishing side), and</li>
 *   <li>the event of every {@code @ApplicationModuleListener} method is referenced by a {@link WorkixModuleTest} of
 *       the listening module (consuming side).</li>
 * </ul>
 * "Referenced" means the module test uses the event class, for example in
 * {@code scenario...andWaitForEventOfType(WorkOrderCreated.class)} or {@code scenario.publish(new FailureReported(...))}.
 */
class ModuleEventTestCoverageTest {

    static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.workix");

    static final JavaClasses TESTS = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("com.workix");

    @Test
    void everyPublishedEventIsCoveredByItsModulesModuleTest() {
        List<JavaClass> events = MAIN.stream()
                .filter(type -> type.isAssignableTo(OrganizationScopedEvent.class) && !type.isInterface())
                .toList();
        assertThat(events).as("module events found (the check must not be empty)").isNotEmpty();

        List<String> uncovered = new ArrayList<>();
        for (JavaClass event : events) {
            if (!coveredByModuleTest(module(event), event)) {
                uncovered.add(event.getName() + " (published by module " + module(event) + ")");
            }
        }
        assertThat(uncovered).as("events without a @WorkixModuleTest in their module's test package").isEmpty();
    }

    @Test
    void everyConsumedEventIsCoveredByTheListeningModulesModuleTest() {
        List<String> uncovered = new ArrayList<>();
        for (JavaClass type : MAIN) {
            for (JavaMethod method : type.getMethods()) {
                if (!method.isMetaAnnotatedWith(ApplicationModuleListener.class)
                        && !method.isAnnotatedWith(ApplicationModuleListener.class)) {
                    continue;
                }
                JavaClass event = method.getRawParameterTypes().getFirst();
                if (!coveredByModuleTest(module(type), event)) {
                    uncovered.add(type.getSimpleName() + "." + method.getName() + " consumes " + event.getSimpleName()
                            + " (module " + module(type) + ")");
                }
            }
        }
        assertThat(uncovered).as("listeners without a @WorkixModuleTest in their module's test package").isEmpty();
    }

    /** Whether a {@link WorkixModuleTest} in {@code modulePackage} (or below) uses {@code event}. */
    private static boolean coveredByModuleTest(String modulePackage, JavaClass event) {
        return TESTS.stream()
                .filter(test -> test.isAnnotatedWith(WorkixModuleTest.class))
                .filter(test -> test.getPackageName().equals(modulePackage)
                        || test.getPackageName().startsWith(modulePackage + "."))
                .flatMap(test -> test.getDirectDependenciesFromSelf().stream())
                // By name: main and test classes come from two separate imports, so the same class is two objects.
                .map(dependency -> dependency.getTargetClass().getName())
                .anyMatch(event.getName()::equals);
    }

    /** The module's top-level package, for example {@code com.workix.equipment}. */
    private static String module(JavaClass type) {
        String[] parts = type.getPackageName().split("\\.");
        return parts[0] + "." + parts[1] + "." + parts[2];
    }
}
