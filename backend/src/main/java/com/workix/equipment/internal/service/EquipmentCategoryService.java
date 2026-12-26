package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.internal.domain.EquipmentCategory;
import com.workix.equipment.internal.domain.EquipmentCategoryRepository;
import com.workix.shared.error.ConflictException;
import com.workix.shared.error.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;


/**
 * The organization's equipment categories (US-04.1, US-04.4): list, add, edit, deactivate and reactivate them. A
 * category is never deleted: equipment refers to it, and a deactivated one stays visible on that equipment.
 */
@Service
public class EquipmentCategoryService {

    static final String NAME_CONSTRAINT = "uk_equipment_category_organization_name";

    private final EquipmentCategoryRepository categories;

    EquipmentCategoryService(EquipmentCategoryRepository categories) {
        this.categories = categories;
    }

    /** @param active {@code null} for all categories */
    @Transactional(readOnly = true)
    public Page<EquipmentCategory> list(Boolean active, Pageable pageable) {
        Specification<EquipmentCategory> spec = active == null
                ? Specification.unrestricted()
                : (root, query, cb) -> cb.equal(root.get("active"), active);
        return categories.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public EquipmentCategory get(UUID id) {
        return categories.findById(id).orElseThrow(() -> NotFoundException.of("Equipment category", id));
    }

    @Transactional
    public EquipmentCategory create(String name, String description) {
        String trimmed = name.trim();
        if (categories.existsByNameIgnoreCase(trimmed)) {
            throw nameTaken(trimmed);
        }
        return save(new EquipmentCategory(trimmed, description));
    }

    /** @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one */
    @Transactional
    public EquipmentCategory update(UUID id, long version, String name, String description) {
        EquipmentCategory category = get(id);
        category.checkVersion(version);
        String trimmed = name.trim();
        if (!category.getName().equalsIgnoreCase(trimmed) && categories.existsByNameIgnoreCase(trimmed)) {
            throw nameTaken(trimmed);
        }
        category.change(trimmed, description);
        return save(category);
    }

    /** Equipment already in the category keeps it; new equipment can no longer be put in it. */
    @Transactional
    public EquipmentCategory deactivate(UUID id, long version) {
        EquipmentCategory category = get(id);
        category.checkVersion(version);
        category.deactivate();
        return save(category);
    }

    @Transactional
    public EquipmentCategory activate(UUID id, long version) {
        EquipmentCategory category = get(id);
        category.checkVersion(version);
        category.activate();
        return save(category);
    }

    private EquipmentCategory save(EquipmentCategory category) {
        try {
            return categories.saveAndFlush(category);
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, NAME_CONSTRAINT)) {
                throw nameTaken(category.getName());
            }
            throw e;
        }
    }

    private static ConflictException nameTaken(String name) {
        return new ConflictException(EquipmentErrorCode.CATEGORY_NAME_TAKEN,
                "An equipment category named '" + name + "' already exists.");
    }
}
