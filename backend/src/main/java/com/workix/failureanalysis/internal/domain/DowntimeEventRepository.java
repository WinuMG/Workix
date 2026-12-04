package com.workix.failureanalysis.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface DowntimeEventRepository extends JpaRepository<DowntimeEvent, UUID>,
        JpaSpecificationExecutor<DowntimeEvent> {

    boolean existsBySourceEventId(UUID sourceEventId);

    /** The open downtime linked to a work order (at most one: an order is about one piece of equipment). */
    @Query("select d from DowntimeEvent d where d.workOrderId = :workOrderId and d.endedAt is null")
    List<DowntimeEvent> findOpenByWorkOrderId(@Param("workOrderId") UUID workOrderId);
}
