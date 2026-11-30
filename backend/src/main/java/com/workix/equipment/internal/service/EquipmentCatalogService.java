package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.shared.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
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
    private final JdbcTemplate jdbc;

    EquipmentCatalogService(EquipmentRepository equipment, JdbcTemplate jdbc) {
        this.equipment = equipment;
        this.jdbc = jdbc;
    }

    /**
     * Components are managed with US-04.4; until they have an entity this reads them with plain SQL, so the
     * organization filter is written out.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<ComponentSummary> findComponent(UUID componentId) {
        if (componentId == null) {
            return Optional.empty();
        }
        UUID organization = TenantContext.currentOrganization()
                .orElseThrow(() -> new IllegalStateException("Component lookups need an organization scope"));
        return jdbc.query("""
                        select id, equipment_id, name, active from equipment_component
                        where organization_id = ? and id = ?""",
                (row, index) -> new ComponentSummary(row.getObject("id", UUID.class),
                        row.getObject("equipment_id", UUID.class), row.getString("name"), row.getBoolean("active")),
                organization, componentId).stream().findFirst();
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
