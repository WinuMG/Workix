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
        Equipment item = equipment.findById(equipmentId)
                .orElseThrow(() -> NotFoundException.of("Equipment", equipmentId));
        if (!item.startMaintenance()) {
            return false;
        }
        equipment.flush();
        events.publishEvent(new EquipmentStatusChanged(UUID.randomUUID(), item.getOrganizationId(), item.getId(),
                item.getAssetCode(), EquipmentStatus.STOPPED, EquipmentStatus.UNDER_MAINTENANCE,
                currentUser.current().map(CurrentUser::userId).orElse(null), reason));
        return true;
    }
}
