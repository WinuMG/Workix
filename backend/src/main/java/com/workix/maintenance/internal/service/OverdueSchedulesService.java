package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.maintenance.OverdueSchedules;
import com.workix.maintenance.internal.domain.MaintenanceSchedule;
import com.workix.maintenance.internal.domain.MaintenanceScheduleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Overdue preventive maintenance for the recommendations (US-13.1, US-13.2). */
@Service
class OverdueSchedulesService implements OverdueSchedules {

    private final MaintenanceScheduleRepository schedules;
    private final PreventiveWorkOrders preventiveOrders;
    private final EquipmentCatalog equipment;

    OverdueSchedulesService(MaintenanceScheduleRepository schedules, PreventiveWorkOrders preventiveOrders,
            EquipmentCatalog equipment) {
        this.schedules = schedules;
        this.preventiveOrders = preventiveOrders;
        this.equipment = equipment;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OverdueSchedule> overdueBy(LocalDate today, int days) {
        return overdue(schedules.findByActiveTrueAndNextDueDateLessThan(today.minusDays(days)), today, days);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OverdueSchedule> overdueBy(LocalDate today, int days, UUID equipmentId) {
        return overdue(schedules.findByEquipmentIdAndActiveTrue(equipmentId), today, days);
    }

    private List<OverdueSchedule> overdue(List<MaintenanceSchedule> candidates, LocalDate today, int days) {
        return candidates.stream()
                .map(schedule -> new OverdueSchedule(schedule.getId(), schedule.getEquipmentId(), schedule.getTitle(),
                        schedule.getNextDueDate(), daysOverdue(schedule, today), workOrderOf(schedule)))
                .filter(schedule -> schedule.daysOverdue() > days)
                .sorted(Comparator.comparing(OverdueSchedule::daysOverdue).reversed()
                        .thenComparing(OverdueSchedule::scheduleId))
                .toList();
    }

    private static long daysOverdue(MaintenanceSchedule schedule, LocalDate today) {
        return ChronoUnit.DAYS.between(schedule.getNextDueDate().plusDays(schedule.getGracePeriodDays()), today);
    }

    private UUID workOrderOf(MaintenanceSchedule schedule) {
        return preventiveOrders.hasWorkOrder(schedule) ? schedule.getCurrentWorkOrderId() : null;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> ensureWorkOrder(UUID scheduleId, LocalDate today) {
        MaintenanceSchedule schedule = schedules.findLockedById(scheduleId).orElse(null);
        if (schedule == null || !schedule.isActive()) {
            return Optional.empty();
        }
        if (preventiveOrders.hasWorkOrder(schedule)) {
            return Optional.of(schedule.getCurrentWorkOrderId());
        }
        return equipment.find(schedule.getEquipmentId()).filter(machine -> !machine.retired())
                .map((EquipmentSummary machine) -> preventiveOrders.create(schedule, machine, today));
    }
}
