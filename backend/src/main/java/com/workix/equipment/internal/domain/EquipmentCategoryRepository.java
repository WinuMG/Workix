package com.workix.equipment.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface EquipmentCategoryRepository
        extends JpaRepository<EquipmentCategory, UUID>, JpaSpecificationExecutor<EquipmentCategory> {

    boolean existsByNameIgnoreCase(String name);
}
