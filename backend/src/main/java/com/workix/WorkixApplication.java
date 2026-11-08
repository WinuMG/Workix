package com.workix;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

/**
 * Workix modular monolith.
 * <p>
 * Every direct sub-package of {@code com.workix} is an application module. A module's top-level package is
 * its public API; its sub-packages are internal and cannot be used by other modules (verified by
 * {@code ModularityTests}). The {@code shared} module holds cross-cutting building blocks and is always
 * bootstrapped in module tests.
 */
@Modulithic(systemName = "Workix", sharedModules = "shared")
@SpringBootApplication
public class WorkixApplication {

    public static void main(String[] args) {
        SpringApplication.run(WorkixApplication.class, args);
    }
}
