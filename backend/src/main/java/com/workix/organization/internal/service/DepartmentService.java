package com.workix.organization.internal.service;

import com.workix.organization.OrganizationErrorCode;
import com.workix.organization.internal.domain.Department;
import com.workix.organization.internal.domain.DepartmentRepository;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

/** Departments of the organization (US-03.2). Names and codes are unique within the organization. */
@Service
public class DepartmentService {

    private final DepartmentRepository departments;

    DepartmentService(DepartmentRepository departments) {
        this.departments = departments;
    }

    /** Filters for the department list; {@code null} means "any". */
    public record DepartmentFilter(String query, Boolean active) {
    }

    @Transactional(readOnly = true)
    public Page<Department> list(DepartmentFilter filter, Pageable pageable) {
        return departments.findAll(matching(filter), pageable);
    }

    @Transactional(readOnly = true)
    public Department get(UUID id) {
        return load(id);
    }

    @Transactional
    public Department create(String name, String code, String description, BigDecimal downtimeCostPerHour) {
        requireFree(name, code, null);
        return departments.saveAndFlush(new Department(name, code, description, downtimeCostPerHour));
    }

    @Transactional
    public Department update(UUID id, long version, String name, String code, String description,
            BigDecimal downtimeCostPerHour) {
        Department department = load(id);
        department.checkVersion(version);
        requireFree(name, code, id);
        department.change(name, code, description, downtimeCostPerHour);
        return departments.saveAndFlush(department);
    }

    @Transactional
    public Department deactivate(UUID id) {
        Department department = load(id);
        department.deactivate();
        return departments.saveAndFlush(department);
    }

    @Transactional
    public Department activate(UUID id) {
        Department department = load(id);
        department.activate();
        return departments.saveAndFlush(department);
    }

    private Department load(UUID id) {
        return departments.findById(id).orElseThrow(() -> NotFoundException.of("Department", id));
    }

    private void requireFree(String name, String code, UUID exceptId) {
        String trimmedName = name.trim();
        boolean nameTaken = exceptId == null
                ? departments.existsByNameIgnoreCase(trimmedName)
                : departments.existsByNameIgnoreCaseAndIdNot(trimmedName, exceptId);
        if (nameTaken) {
            throw new ConflictException(OrganizationErrorCode.DEPARTMENT_NAME_TAKEN,
                    "A department named '" + trimmedName + "' already exists.");
        }
        String normalizedCode = Department.normalizeCode(code);
        if (normalizedCode != null) {
            boolean codeTaken = exceptId == null
                    ? departments.existsByCode(normalizedCode)
                    : departments.existsByCodeAndIdNot(normalizedCode, exceptId);
            if (codeTaken) {
                throw new ConflictException(OrganizationErrorCode.DEPARTMENT_CODE_TAKEN,
                        "A department with code '" + normalizedCode + "' already exists.");
            }
        }
    }

    private static Specification<Department> matching(DepartmentFilter filter) {
        Specification<Department> spec = Specification.unrestricted();
        if (filter.query() != null && !filter.query().isBlank()) {
            String pattern = "%" + Like.escape(filter.query().trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, Like.ESCAPE),
                    cb.like(cb.lower(root.get("code")), pattern, Like.ESCAPE)));
        }
        if (filter.active() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        return spec;
    }
}
