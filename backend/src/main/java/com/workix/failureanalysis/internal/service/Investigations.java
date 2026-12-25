package com.workix.failureanalysis.internal.service;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * What the failure report lifecycle needs to know about investigations: which are complete. Failure investigations
 * arrive with US-10.2, which implements this from its own records and updates the report's status when one completes.
 */
interface Investigations {

    /** Of these failure reports, the ones whose investigation is complete. */
    Set<UUID> completed(Collection<UUID> failureReportIds);
}
