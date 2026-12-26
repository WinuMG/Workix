package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RepeatFailureAlertRepository extends JpaRepository<RepeatFailureAlert, UUID> {

    List<RepeatFailureAlert> findByInvestigationIdOrderByCreatedAtAsc(UUID investigationId);
}
