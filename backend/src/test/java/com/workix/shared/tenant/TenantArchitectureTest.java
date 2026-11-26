package com.workix.shared.tenant;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.workix.identity.internal.auth.AuthenticationService;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * System scope sees every organization's data, so only the classes listed here may use it. Adding a caller needs a
 * reason and a review.
 */
class TenantArchitectureTest {

    static final JavaClasses MAIN_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.workix");

    @Test
    void onlyAllowListedClassesUseSystemScope() {
        noClasses()
                .that().doNotBelongToAnyOf(
                        TenantContext.class,
                        // Login, refresh and logout: look up which organization an email or refresh token belongs to.
                        AuthenticationService.class)
                // Scheduled jobs: list organization ids (ids only, one read-only query; throws inside a request).
                .and().doNotHaveFullyQualifiedName(
                        "com.workix.organization.internal.service.OrganizationDirectoryService")
                .should().callMethod(TenantContext.class, "callAsSystem", TenantContext.Action.class)
                .orShould().callMethod(TenantContext.class, "runAsSystem", TenantContext.VoidAction.class)
                .because("system scope disables the organization filter")
                .check(MAIN_CLASSES);
    }
}
