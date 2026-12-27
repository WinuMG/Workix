package com.workix.failureanalysis;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Read access to the current organization's failure investigations for other modules, for example a recommendation
 * that follows the investigation it led to (US-13.2). Another organization's ids are simply not found.
 */
public interface InvestigationDirectory {

    /** The investigations with these ids; ids that are not found are left out. */
    Map<UUID, InvestigationSummary> findAll(Collection<UUID> ids);

    /** @param numberLabel for example {@code INV-000042} */
    record InvestigationSummary(UUID id, String numberLabel, InvestigationStatus status, UUID equipmentId) {
    }
}
