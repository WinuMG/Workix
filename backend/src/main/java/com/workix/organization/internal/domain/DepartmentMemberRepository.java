package com.workix.organization.internal.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DepartmentMemberRepository extends JpaRepository<DepartmentMember, UUID> {

    Optional<DepartmentMember> findByUserIdAndLeftAtIsNull(UUID userId);

    List<DepartmentMember> findByLeftAtIsNull();

    List<DepartmentMember> findByUserId(UUID userId);
}
