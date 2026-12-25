package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

public interface CapaActionRepository extends JpaRepository<CapaAction, UUID>, JpaSpecificationExecutor<CapaAction> {

    List<CapaAction> findByInvestigationIdOrderByCreatedAtAsc(UUID investigationId);
}
