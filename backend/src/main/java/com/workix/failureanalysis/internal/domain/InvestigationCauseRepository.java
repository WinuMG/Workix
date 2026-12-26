package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface InvestigationCauseRepository extends JpaRepository<InvestigationCause, UUID>,
        JpaSpecificationExecutor<InvestigationCause> {

    long countByInvestigationId(UUID investigationId);
}
