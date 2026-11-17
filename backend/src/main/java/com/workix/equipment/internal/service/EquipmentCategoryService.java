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
 * The organization's equipment categories. US-04.1 lists and adds them so equipment can be classified; editing and
 * deactivating them comes with US-04.4.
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
        try {
            return categories.saveAndFlush(new EquipmentCategory(trimmed, description));
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, NAME_CONSTRAINT)) {
                throw nameTaken(trimmed);
            }
            throw e;
        }
    }

    private static ConflictException nameTaken(String name) {
        return new ConflictException(EquipmentErrorCode.CATEGORY_NAME_TAKEN,
                "An equipment category named '" + name + "' already exists.");
    }
}
