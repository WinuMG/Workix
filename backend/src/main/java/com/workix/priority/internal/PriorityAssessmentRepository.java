package com.workix.priority.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface PriorityAssessmentRepository extends JpaRepository<PriorityAssessment, UUID> {

    /** The latest calculation of a work order. */
    Optional<PriorityAssessment> findFirstByWorkOrderIdOrderByCreatedAtDescIdDesc(UUID workOrderId);
}
