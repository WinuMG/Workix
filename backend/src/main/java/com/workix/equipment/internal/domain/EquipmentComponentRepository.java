package com.workix.equipment.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface EquipmentComponentRepository
        extends JpaRepository<EquipmentComponent, UUID>, JpaSpecificationExecutor<EquipmentComponent> {

    boolean existsByEquipmentIdAndNameIgnoreCase(UUID equipmentId, String name);

    boolean existsByEquipmentIdAndNameIgnoreCaseAndIdNot(UUID equipmentId, String name, UUID id);
}
