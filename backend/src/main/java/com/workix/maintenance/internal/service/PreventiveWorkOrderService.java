package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.maintenance.MaintenanceScheduleChanged.Change;
import com.workix.maintenance.internal.domain.MaintenanceSchedule;
import com.workix.maintenance.internal.domain.MaintenanceScheduleRepository;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * The automatic side of preventive maintenance (US-08.2): creating each due schedule's work order lead-time days
 * before its due date (sub-task 08.2.1), moving a schedule to its next due date when its order is closed, and pausing
 * the schedules of retired equipment. Everything here is safe to run again: a schedule whose cycle already has its work
 * order gets no second one, and an order's closing moves its schedule once. Call it inside the organization's scope.
 */
@Service
class PreventiveWorkOrderService {

    private static final Logger log = LoggerFactory.getLogger(PreventiveWorkOrderService.class);

    /** The longest lead time: schedules due further ahead cannot need their work order yet. */
    static final int MAX_LEAD_TIME_DAYS = 365;

    private final MaintenanceScheduleRepository schedules;
    private final PreventiveWorkOrders preventiveOrders;
    private final OperatingHoursPlanner operatingHours;
    private final OrganizationSettingsLookup settings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final LocalTime runAt;

    PreventiveWorkOrderService(MaintenanceScheduleRepository schedules, PreventiveWorkOrders preventiveOrders,
            OperatingHoursPlanner operatingHours, OrganizationSettingsLookup settings,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager, Clock clock,
            @Value("${workix.maintenance.preventive.run-at:01:00}") LocalTime runAt) {
        this.schedules = schedules;
        this.preventiveOrders = preventiveOrders;
        this.operatingHours = operatingHours;
        this.settings = settings;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.runAt = runAt;
    }

    /**
     * Creates the work orders that are due: active schedules whose work-order date (due date minus lead time) has
     * come and whose current cycle has no work order yet. Nothing happens before {@code run-at} (01:00) factory time,
     * so a day's orders appear at 01:00 local time. Each schedule is handled in its own transaction: one that cannot
     * get its order (retired equipment) does not stop the others.
     *
     * @return how many work orders were created
     */
    public int createDueWorkOrders() {
        ZoneId zone = settings.timeZone();
        ZonedDateTime now = clock.instant().atZone(zone);
        if (now.toLocalTime().isBefore(runAt)) {
            return 0;
        }
        LocalDate today = now.toLocalDate();
        // The average moves on every day, also without a new reading.
        projectDueDates(null);
        int created = 0;
        for (UUID id : schedules.findActiveDueOnOrBefore(today.plusDays(MAX_LEAD_TIME_DAYS))) {
            try {
                Boolean done = transactions.execute(status -> createIfDue(id, today));
                if (Boolean.TRUE.equals(done)) {
                    created++;
                }
            } catch (RuntimeException e) {
                log.warn("Could not create the preventive work order of schedule {}: {}", id, e.getMessage());
            }
        }
        if (created > 0) {
            log.info("Created {} preventive work order(s)", created);
        }
        return created;
    }

    /** The hour meter of a piece of equipment was read: its schedules by operating hours expect another due date. */
    public void meterRead(UUID equipmentId) {
        projectDueDates(equipmentId);
    }

    /**
     * Projects the due date of active schedules by operating hours again (US-08.3). A schedule whose work order
     * exists keeps its date, like the order itself. Nothing is announced: the date only follows the readings, which
     * have their own audit entries.
     *
     * @param equipmentId {@code null} for all equipment
     */
    private void projectDueDates(UUID equipmentId) {
        for (UUID id : schedules.findActiveByOperatingHours(equipmentId)) {
            try {
                transactions.executeWithoutResult(status -> schedules.findLockedById(id)
                        .filter(schedule -> schedule.isActive() && schedule.isByOperatingHours()
                                && !preventiveOrders.hasWorkOrder(schedule))
                        .ifPresent(schedule -> schedule.expectDueOn(operatingHours.expectedDueDate(
                                schedule.getEquipmentId(), schedule.getNextDueHours()))));
            } catch (RuntimeException e) {
                log.warn("Could not project the due date of schedule {}: {}", id, e.getMessage());
            }
        }
    }

    private boolean createIfDue(UUID id, LocalDate today) {
        MaintenanceSchedule schedule = schedules.findLockedById(id).orElse(null);
        if (schedule == null || !schedule.isActive() || !schedule.workOrderDue(today)
                || preventiveOrders.hasWorkOrder(schedule)) {
            return false;
        }
        EquipmentSummary machine;
        try {
            machine = preventiveOrders.usableEquipment(schedule.getEquipmentId());
        } catch (BusinessRuleException e) {
            log.warn("Schedule {} gets no work order: {}", id, e.getMessage());
            return false;
        }
        preventiveOrders.create(schedule, machine, today);
        return true;
    }

    /**
     * The work order of a schedule's current cycle was closed: the next due date is calculated from the day the work
     * was completed (FLOATING), from the previous due date (FIXED) or from the meter reading recorded at the
     * completion (operating hours). The closing of any other order changes nothing.
     *
     * @param completedAt when the technician completed the work
     */
    @Transactional
    public void workOrderClosed(UUID scheduleId, UUID workOrderId, Instant completedAt) {
        Objects.requireNonNull(completedAt, "completedAt");
        MaintenanceSchedule schedule = schedules.findLockedById(scheduleId).orElse(null);
        if (schedule == null) {
            return;
        }
        LocalDate previousDue = schedule.getNextDueDate();
        LocalDate completedOn = LocalDate.ofInstant(completedAt, settings.timeZone());
        if (completed(schedule, workOrderId, completedOn)) {
            schedules.flush();
            events.publishEvent(new MaintenanceScheduleChanged(UUID.randomUUID(), schedule.getOrganizationId(),
                    schedule.getId(), schedule.getEquipmentId(), schedule.getTitle(), Change.COMPLETED, previousDue,
                    schedule.getNextDueDate(), workOrderId, null));
        }
    }

    private boolean completed(MaintenanceSchedule schedule, UUID workOrderId, LocalDate completedOn) {
        if (!schedule.isByOperatingHours()) {
            return schedule.completed(workOrderId, completedOn);
        }
        if (!schedule.isCurrentWorkOrder(workOrderId)) {
            return false;
        }
        schedule.completedAtHours(completedOn,
                operatingHours.runningHoursOn(schedule.getEquipmentId(), completedOn));
        schedule.expectDueOn(operatingHours.expectedDueDate(schedule.getEquipmentId(), schedule.getNextDueHours()));
        return true;
    }

    /** Retired equipment cannot be scheduled: its active schedules are paused. */
    @Transactional
    public int equipmentRetired(UUID equipmentId) {
        int paused = 0;
        for (MaintenanceSchedule schedule : schedules.findByEquipmentIdAndActiveTrue(equipmentId)) {
            schedule.pause();
            paused++;
            events.publishEvent(new MaintenanceScheduleChanged(UUID.randomUUID(), schedule.getOrganizationId(),
                    schedule.getId(), schedule.getEquipmentId(), schedule.getTitle(), Change.PAUSED,
                    schedule.getNextDueDate(), schedule.getNextDueDate(), null, null));
        }
        schedules.flush();
        return paused;
    }
}
