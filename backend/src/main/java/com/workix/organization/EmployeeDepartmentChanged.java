package com.workix.organization;

import com.workix.shared.tenant.OrganizationScopedEvent;

import java.util.UUID;

/**
 * An employee was assigned to a department, moved to another one or taken out of it (US-03.3). The audit trail
 * records it.
 *
 * @param previousDepartment the name of the department they were in; empty for none
 * @param departmentId       the department they are in now; empty for none
 * @param department         its name; empty for none
 */
public record EmployeeDepartmentChanged(UUID eventId, UUID organizationId, UUID userId, String previousDepartment,
        UUID departmentId, String department, UUID changedBy) implements OrganizationScopedEvent {
}
