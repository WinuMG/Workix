package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentPlacements;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class EquipmentPlacementsService implements EquipmentPlacements {

    private final EquipmentRepository equipment;
    private final OrganizationStructure structure;

    EquipmentPlacementsService(EquipmentRepository equipment, OrganizationStructure structure) {
        this.equipment = equipment;
        this.structure = structure;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, EquipmentPlacement> findAll(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Equipment> found = equipment.findAllById(new HashSet<>(ids));
        Map<UUID, DepartmentView> departments = structure.findDepartments(found.stream()
                .map(Equipment::getDepartmentId).filter(Objects::nonNull).collect(Collectors.toSet()));
        BigDecimal organizationRate = structure.defaultDowntimeCostPerHour();
        return found.stream().collect(Collectors.toMap(Equipment::getId, item -> {
            DepartmentView department =
                    item.getDepartmentId() == null ? null : departments.get(item.getDepartmentId());
            return new EquipmentPlacement(item.getId(), item.getAssetCode(), item.getName(),
                    department == null ? null : department.id(), department == null ? null : department.name(),
                    DowntimeCostRule.resolve(item.getDowntimeCostPerHour(),
                            department == null ? null : department.downtimeCostPerHour(), organizationRate));
        }));
    }
}
