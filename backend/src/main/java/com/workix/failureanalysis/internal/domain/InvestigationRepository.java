package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.InvestigationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvestigationRepository extends JpaRepository<Investigation, UUID>,
        JpaSpecificationExecutor<Investigation> {

    /** Loads the investigation and locks its row until the transaction ends, so changes run one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Investigation i where i.id = :id")
    Optional<Investigation> findLockedById(@Param("id") UUID id);

    /** The oldest investigation of this kind of failure on this equipment that is still to be done. */
    Optional<Investigation> findFirstByEquipmentIdAndCategoryAndStatusInOrderByCreatedAtAsc(UUID equipmentId,
            FailureCategory category, Collection<InvestigationStatus> statuses);

    /** The organization's highest investigation number, 0 when it has none. */
    @Query("select coalesce(max(i.number), 0) from Investigation i")
    long findHighestNumber();

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select count(i) from Investigation i where i.createdAt >= :from and i.createdAt < :to
              and (:anyEquipment = true or i.equipmentId = :equipmentId)""")
    long countBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    /** @param equipmentId ignored when {@code anyEquipment}, but never {@code null} */
    @Query("""
            select i from Investigation i where i.createdAt >= :from and i.createdAt < :to
              and (:anyEquipment = true or i.equipmentId = :equipmentId)""")
    List<Investigation> findBetween(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);
}
