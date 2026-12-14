package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentComponent;
import com.workix.equipment.internal.domain.EquipmentComponent.ComponentDetails;
import com.workix.equipment.internal.domain.EquipmentComponentRepository;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.shared.error.BusinessRuleException;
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
 * The components of each piece of equipment (US-04.4): list, add, edit, deactivate and reactivate them. Breakdown
 * reports name the component that failed, so a component is never deleted. Components of retired equipment are
 * read-only, like the equipment itself.
 */
@Service
public class EquipmentComponentService {

    static final String NAME_CONSTRAINT = "uk_equipment_component_organization_equipment_name";

    private final EquipmentComponentRepository components;
    private final EquipmentRepository equipment;

    EquipmentComponentService(EquipmentComponentRepository components, EquipmentRepository equipment) {
        this.components = components;
        this.equipment = equipment;
    }

    /**
     * @param equipmentId {@code null} for the components of all equipment
     * @param active      {@code null} for active and deactivated components
     */
    @Transactional(readOnly = true)
    public Page<EquipmentComponent> list(UUID equipmentId, Boolean active, Pageable pageable) {
        Specification<EquipmentComponent> spec = Specification.unrestricted();
        if (equipmentId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("equipmentId"), equipmentId));
        }
        if (active != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("active"), active));
        }
        return components.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public EquipmentComponent get(UUID id) {
        return components.findById(id).orElseThrow(() -> NotFoundException.of("Equipment component", id));
    }

    /**
     * @throws BusinessRuleException {@code UNKNOWN_EQUIPMENT} when the equipment is not the organization's, and
     *                               {@code EQUIPMENT_RETIRED} when it is retired
     */
    @Transactional
    public EquipmentComponent create(UUID equipmentId, ComponentDetails details) {
        Equipment owner = equipment.findById(equipmentId).orElseThrow(() -> new BusinessRuleException(
                EquipmentErrorCode.UNKNOWN_EQUIPMENT, "Equipment " + equipmentId + " was not found."));
        requireNotRetired(owner);
        if (components.existsByEquipmentIdAndNameIgnoreCase(equipmentId, details.name())) {
            throw nameTaken(details.name(), owner);
        }
        return save(new EquipmentComponent(equipmentId, details), owner);
    }

    /** @throws com.workix.shared.error.StaleVersionException when {@code version} is not the current one */
    @Transactional
    public EquipmentComponent update(UUID id, long version, ComponentDetails details) {
        EquipmentComponent component = get(id);
        component.checkVersion(version);
        Equipment owner = owner(component);
        requireNotRetired(owner);
        if (components.existsByEquipmentIdAndNameIgnoreCaseAndIdNot(component.getEquipmentId(), details.name(), id)) {
            throw nameTaken(details.name(), owner);
        }
        component.change(details);
        return save(component, owner);
    }

    /** Stays visible on the equipment and in breakdown reports, but new reports can no longer name it. */
    @Transactional
    public EquipmentComponent deactivate(UUID id, long version) {
        EquipmentComponent component = get(id);
        component.checkVersion(version);
        requireNotRetired(owner(component));
        component.deactivate();
        return components.saveAndFlush(component);
    }

    @Transactional
    public EquipmentComponent activate(UUID id, long version) {
        EquipmentComponent component = get(id);
        component.checkVersion(version);
        requireNotRetired(owner(component));
        component.activate();
        return components.saveAndFlush(component);
    }

    private Equipment owner(EquipmentComponent component) {
        return equipment.findById(component.getEquipmentId()).orElseThrow(() -> new IllegalStateException(
                "Component " + component.getId() + " refers to missing equipment " + component.getEquipmentId()));
    }

    private static void requireNotRetired(Equipment owner) {
        if (owner.isRetired()) {
            throw new BusinessRuleException(EquipmentErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + owner.getAssetCode() + " is retired; its components cannot be changed.");
        }
    }

    private EquipmentComponent save(EquipmentComponent component, Equipment owner) {
        try {
            return components.saveAndFlush(component);
        } catch (DataIntegrityViolationException e) {
            if (Constraints.violates(e, NAME_CONSTRAINT)) {
                throw nameTaken(component.getName(), owner);
            }
            throw e;
        }
    }

    private static ConflictException nameTaken(String name, Equipment owner) {
        return new ConflictException(EquipmentErrorCode.COMPONENT_NAME_TAKEN,
                owner.getAssetCode() + " already has a component named '" + name + "'.");
    }
}
