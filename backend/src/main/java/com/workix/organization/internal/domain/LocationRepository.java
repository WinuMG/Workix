package com.workix.organization.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

public interface LocationRepository extends JpaRepository<Location, UUID>, JpaSpecificationExecutor<Location> {

    boolean existsByParentIsNullAndNameIgnoreCase(String name);

    boolean existsByParentIsNullAndNameIgnoreCaseAndIdNot(String name, UUID id);

    boolean existsByParentAndNameIgnoreCase(Location parent, String name);

    boolean existsByParentAndNameIgnoreCaseAndIdNot(Location parent, String name, UUID id);

    boolean existsByParentAndActiveTrue(Location parent);
}
