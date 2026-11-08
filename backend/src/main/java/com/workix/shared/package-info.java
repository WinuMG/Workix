/**
 * Shared kernel: cross-cutting building blocks used by every business module.
 * <p>
 * Exposed named interfaces: {@code domain} (entity base classes), {@code error} (domain exceptions and
 * error codes) and {@code web} (API path and paging conventions). Everything under {@code internal} is
 * infrastructure wiring and must not be referenced by other modules.
 * <p>
 * Keep this module small: business concepts belong in their owning module, not here.
 */
@ApplicationModule(displayName = "Shared Kernel")
package com.workix.shared;

import org.springframework.modulith.ApplicationModule;
