package com.workix.priority.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface PriorityOverrideRepository extends JpaRepository<PriorityOverride, UUID> {

    /** The latest override or removal of a work order: an override applies when it is an active one. */
    Optional<PriorityOverride> findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(UUID workOrderId);

    /** The override that applies to a work order now, if any. */
    default Optional<PriorityOverride> findActive(UUID workOrderId) {
        return findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(workOrderId).filter(PriorityOverride::isActive);
    }
}
