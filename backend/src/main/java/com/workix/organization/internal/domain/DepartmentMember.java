package com.workix.organization.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One period of an employee in a department. An employee works in at most one department at a time. */
@Entity
@Table(name = "department_member")
public class DepartmentMember extends Membership {

    @Column(name = "department_id", nullable = false, updatable = false)
    private UUID departmentId;

    protected DepartmentMember() {
    }

    public DepartmentMember(UUID departmentId, UUID userId, Instant joinedAt, UUID addedBy) {
        super(userId, joinedAt, addedBy);
        this.departmentId = Objects.requireNonNull(departmentId, "departmentId");
    }

    public UUID getDepartmentId() {
        return departmentId;
    }
}
