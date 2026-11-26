package com.workix.organization;

import java.util.List;
import java.util.UUID;

/**
 * Which organizations exist, for scheduled jobs that work through every organization one at a time (preventive
 * work orders, digests, recommendations, checks). Use it with {@code OrganizationJobs.forEach}.
 * <p>
 * It returns ids only, never organization data, and it can only be called from a job thread: inside a request (or
 * any organization scope) it throws, so it cannot be used to look across organizations from the API.
 */
public interface OrganizationDirectory {

    /** The ids of all organizations, in a stable order. */
    List<UUID> organizationIds();
}
