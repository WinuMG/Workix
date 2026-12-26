package com.workix.equipment.internal.domain;

import com.workix.equipment.EquipmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EquipmentRepository extends JpaRepository<Equipment, UUID>, JpaSpecificationExecutor<Equipment> {

    /** Loads and locks a piece of equipment, so its meter readings are recorded one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Equipment e where e.id = :id")
    Optional<Equipment> findLockedById(@Param("id") UUID id);

    boolean existsByAssetCode(String assetCode);

    boolean existsByAssetCodeAndIdNot(String assetCode, UUID id);

    /** How much of the organization's equipment is in each status. */
    @Query("select e.status as status, count(e) as count from Equipment e group by e.status")
    List<StatusCount> countByStatus();

    /** Equipment that is not retired and is critical. */
    @Query("select count(e) from Equipment e where e.criticality = com.workix.equipment.Criticality.CRITICAL "
            + "and e.status <> com.workix.equipment.EquipmentStatus.RETIRED")
    long countCriticalInService();

    interface StatusCount {

        EquipmentStatus getStatus();

        long getCount();
    }
}
