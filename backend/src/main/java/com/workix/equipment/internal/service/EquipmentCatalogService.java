package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentComponentRepository;
import com.workix.equipment.internal.domain.EquipmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class EquipmentCatalogService implements EquipmentCatalog {

    private final EquipmentRepository equipment;
    private final EquipmentComponentRepository components;

    EquipmentCatalogService(EquipmentRepository equipment, EquipmentComponentRepository components) {
        this.equipment = equipment;
        this.components = components;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ComponentSummary> findComponent(UUID componentId) {
        return componentId == null ? Optional.empty() : components.findById(componentId)
                .map(found -> new ComponentSummary(found.getId(), found.getEquipmentId(), found.getName(),
                        found.isActive()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EquipmentSummary> find(UUID id) {
        return id == null ? Optional.empty() : equipment.findById(id).map(EquipmentCatalogService::summary);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, EquipmentSummary> findAll(Collection<UUID> ids) {
        return equipment.findAllById(new HashSet<>(ids)).stream()
                .map(EquipmentCatalogService::summary)
                .collect(Collectors.toMap(EquipmentSummary::id, Function.identity()));
    }

    private static EquipmentSummary summary(Equipment item) {
        return new EquipmentSummary(item.getId(), item.getAssetCode(), item.getName(), item.getStatus(),
                item.getCriticality());
    }
}
