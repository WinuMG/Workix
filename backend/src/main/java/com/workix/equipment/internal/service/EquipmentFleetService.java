package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentFleet;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
class EquipmentFleetService implements EquipmentFleet {

    private final EquipmentRepository equipment;
    private final OrganizationStructure structure;

    EquipmentFleetService(EquipmentRepository equipment, OrganizationStructure structure) {
        this.equipment = equipment;
        this.structure = structure;
    }

    @Override
    @Transactional(readOnly = true)
    public List<FleetEquipment> all() {
        return describe(equipment.findAll(Sort.by("assetCode")));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FleetEquipment> find(UUID equipmentId) {
        return equipment.findById(equipmentId).map(item -> describe(List.of(item)).getFirst());
    }

    private List<FleetEquipment> describe(List<Equipment> items) {
        Map<UUID, DepartmentView> departments = structure.findDepartments(
                items.stream().map(Equipment::getDepartmentId).filter(Objects::nonNull).distinct().toList());
        BigDecimal organizationRate = structure.defaultDowntimeCostPerHour();
        return items.stream()
                .map(item -> describe(item, departments.get(item.getDepartmentId()), organizationRate))
                .toList();
    }

    private static FleetEquipment describe(Equipment item, DepartmentView department, BigDecimal organizationRate) {
        BigDecimal costPerHour = DowntimeCostRule.resolve(item.getDowntimeCostPerHour(),
                department == null ? null : department.downtimeCostPerHour(), organizationRate).perHour();
        return new FleetEquipment(item.getId(), item.getAssetCode(), item.getName(), item.getInstallationDate(),
                item.getRetiredAt(), costPerHour);
    }
}
