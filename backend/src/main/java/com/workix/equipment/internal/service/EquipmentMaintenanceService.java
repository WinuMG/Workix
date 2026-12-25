package com.workix.equipment.internal.service;

import com.workix.equipment.EquipmentMaintenance;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.EquipmentStatusChanged;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.shared.error.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.function.Predicate;

@Service
class EquipmentMaintenanceService implements EquipmentMaintenance {

    private final EquipmentRepository equipment;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;

    EquipmentMaintenanceService(EquipmentRepository equipment, CurrentUserProvider currentUser,
            ApplicationEventPublisher events) {
        this.equipment = equipment;
        this.currentUser = currentUser;
        this.events = events;
    }

    @Override
    @Transactional
    public boolean startMaintenance(UUID equipmentId, String reason) {
        return change(equipmentId, reason, Equipment::startMaintenance);
    }

    @Override
    @Transactional
    public boolean stop(UUID equipmentId, String reason) {
        return change(equipmentId, reason, Equipment::stop);
    }

    @Override
    @Transactional
    public boolean resume(UUID equipmentId, String reason) {
        return change(equipmentId, reason, Equipment::resume);
    }

    /** Applies {@code transition}; when it changed the status, writes it and announces the change. */
    private boolean change(UUID equipmentId, String reason, Predicate<Equipment> transition) {
        Equipment item = equipment.findById(equipmentId)
                .orElseThrow(() -> NotFoundException.of("Equipment", equipmentId));
        EquipmentStatus previous = item.getStatus();
        if (!transition.test(item)) {
            return false;
        }
        equipment.flush();
        events.publishEvent(new EquipmentStatusChanged(UUID.randomUUID(), item.getOrganizationId(), item.getId(),
                item.getAssetCode(), previous, item.getStatus(),
                currentUser.current().map(CurrentUser::userId).orElse(null), reason));
        return true;
    }
}
