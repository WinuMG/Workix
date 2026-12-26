package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentMeters;
import com.workix.equipment.MeterPoint;
import com.workix.identity.CurrentUserProvider;
import com.workix.maintenance.DueBasis;
import com.workix.maintenance.IntervalUnit;
import com.workix.maintenance.MaintenanceErrorCode;
import com.workix.maintenance.MaintenanceScheduleChanged;
import com.workix.maintenance.MaintenanceScheduleChanged.Change;
import com.workix.maintenance.internal.domain.MaintenanceSchedule;
import com.workix.maintenance.internal.domain.MaintenanceScheduleRepository;
import com.workix.maintenance.internal.domain.SchedulePlan;
import com.workix.maintenance.internal.domain.Text;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.error.StaleVersionException;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Preventive maintenance schedules (US-08.1): create and change them with their checklist, pause and resume them,
 * list them and the upcoming and overdue ones (US-08.2, sub-task 08.2.2), and create the current cycle's work order
 * straight away (sub-task 08.1.3). Retired equipment cannot be scheduled. Who may do this is checked by the caller.
 */
@Service
public class MaintenanceScheduleService {

    private final MaintenanceScheduleRepository schedules;
    private final PreventiveWorkOrders preventiveOrders;
    private final OperatingHoursPlanner operatingHours;
    private final EquipmentCatalog equipment;
    private final EquipmentMeters meters;
    private final WorkOrderDirectory workOrders;
    private final OrganizationSettingsLookup settings;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;
    private final Clock clock;

    MaintenanceScheduleService(MaintenanceScheduleRepository schedules, PreventiveWorkOrders preventiveOrders,
            OperatingHoursPlanner operatingHours, EquipmentCatalog equipment, EquipmentMeters meters,
            WorkOrderDirectory workOrders, OrganizationSettingsLookup settings, CurrentUserProvider currentUser,
            ApplicationEventPublisher events, EntityManager entityManager, Clock clock) {
        this.schedules = schedules;
        this.preventiveOrders = preventiveOrders;
        this.operatingHours = operatingHours;
        this.equipment = equipment;
        this.meters = meters;
        this.workOrders = workOrders;
        this.settings = settings;
        this.currentUser = currentUser;
        this.events = events;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /**
     * What a manager enters for a schedule.
     *
     * @param dueBasis        empty for FLOATING
     * @param nextDueDate     the due date of the coming cycle (the first one for a new schedule); not for operating
     *                        hours, where it is projected
     * @param nextDueReading  only for operating hours: what the meter shows when the coming cycle is due; empty for
     *                        the last completion, or else the current reading, plus the interval
     * @param leadTimeDays    empty for the organization's default (7 unless changed)
     * @param gracePeriodDays empty for the organization's default (0 unless changed)
     */
    public record ScheduleInput(String title, String maintenanceInstructions, int intervalValue,
            IntervalUnit intervalUnit, DueBasis dueBasis, LocalDate nextDueDate, BigDecimal nextDueReading,
            Integer leadTimeDays, Integer gracePeriodDays, boolean needsLineShutdown, List<String> tasks) {
    }

    /** {@code null} or empty means "any". @param query part of the title */
    public record ScheduleFilter(String query, UUID equipmentId, Boolean active) {
    }

    /**
     * A schedule with what it refers to.
     *
     * @param equipment        {@code null} only if the equipment can no longer be found
     * @param currentWorkOrder the current cycle's work order; {@code null} when it has none
     * @param meter            the equipment's newest reading, for schedules by operating hours; otherwise {@code null}
     * @param today            the organization's current date, for the due state
     */
    public record ScheduleView(MaintenanceSchedule schedule, EquipmentSummary equipment,
            WorkOrderSummary currentWorkOrder, MeterPoint meter, LocalDate today) {

        /** What the meter in use shows when the cycle is due; {@code null} for calendar schedules. */
        public BigDecimal nextDueReading() {
            return meter == null ? null : meter.reading().add(remainingHours());
        }

        /** Hours left until the cycle is due, negative when they are over; {@code null} for calendar schedules. */
        public BigDecimal remainingHours() {
            return meter == null ? null : schedule.getNextDueHours().subtract(meter.runningHours());
        }
    }

    @Transactional(readOnly = true)
    public Page<ScheduleView> list(ScheduleFilter filter, Pageable pageable) {
        return views(schedules.findAll(matching(filter), pageable));
    }

    /**
     * Active schedules due within {@code days} days or overdue, soonest first (US-08.2, sub-task 08.2.2).
     *
     * @param days 0 to 365
     */
    @Transactional(readOnly = true)
    public Page<ScheduleView> due(int days, Pageable pageable) {
        return views(schedules.findByActiveTrueAndNextDueDateLessThanEqual(today().plusDays(days), pageable));
    }

    @Transactional(readOnly = true)
    public ScheduleView get(UUID id) {
        return view(load(id));
    }

    /**
     * @throws BusinessRuleException {@code UNKNOWN_EQUIPMENT}, {@code EQUIPMENT_RETIRED}, or for operating hours
     *                               {@code EQUIPMENT_HAS_NO_METER}
     */
    @Transactional
    public ScheduleView create(UUID equipmentId, ScheduleInput input) {
        UUID by = currentUser.require().userId();
        preventiveOrders.usableEquipment(equipmentId);
        MaintenanceSchedule schedule = schedules.saveAndFlush(
                new MaintenanceSchedule(equipmentId, plan(equipmentId, input, null), by));
        publish(schedule, Change.CREATED, null, null, by);
        return view(schedule);
    }

    /** @throws StaleVersionException when {@code version} is not the current one */
    @Transactional
    public ScheduleView update(UUID id, long version, ScheduleInput input) {
        UUID by = currentUser.require().userId();
        MaintenanceSchedule schedule = loadForChange(id, version);
        LocalDate previousDue = schedule.getNextDueDate();
        schedule.change(plan(schedule.getEquipmentId(), input, schedule.getLastCompletedHours()));
        schedules.flush();
        publish(schedule, Change.UPDATED, previousDue, null, by);
        return view(schedule);
    }

    /** A paused schedule creates no work orders; an order that already exists stays. */
    @Transactional
    public ScheduleView pause(UUID id, long version) {
        UUID by = currentUser.require().userId();
        MaintenanceSchedule schedule = loadForChange(id, version);
        if (schedule.isActive()) {
            schedule.pause();
            schedules.flush();
            publish(schedule, Change.PAUSED, schedule.getNextDueDate(), null, by);
        }
        return view(schedule);
    }

    /** @throws BusinessRuleException {@code EQUIPMENT_RETIRED} when the equipment was retired meanwhile */
    @Transactional
    public ScheduleView resume(UUID id, long version) {
        UUID by = currentUser.require().userId();
        MaintenanceSchedule schedule = loadForChange(id, version);
        if (!schedule.isActive()) {
            preventiveOrders.usableEquipment(schedule.getEquipmentId());
            schedule.resume();
            if (schedule.isByOperatingHours() && !preventiveOrders.hasWorkOrder(schedule)) {
                schedule.expectDueOn(operatingHours.expectedDueDate(schedule.getEquipmentId(),
                        schedule.getNextDueHours()));
            }
            schedules.flush();
            publish(schedule, Change.RESUMED, schedule.getNextDueDate(), null, by);
        }
        return view(schedule);
    }

    /**
     * Creates the current cycle's work order now instead of waiting for the daily job (US-08.1, sub-task 08.1.3). The
     * one-open-order rule still applies.
     *
     * @throws BusinessRuleException {@code SCHEDULE_INACTIVE}, {@code WORK_ORDER_ALREADY_OPEN} or
     *                               {@code EQUIPMENT_RETIRED}
     */
    @Transactional
    public ScheduleView createWorkOrderNow(UUID id) {
        MaintenanceSchedule schedule = schedules.findLockedById(id).orElseThrow(() -> notFound(id));
        if (!schedule.isActive()) {
            throw new BusinessRuleException(MaintenanceErrorCode.SCHEDULE_INACTIVE,
                    "\"" + schedule.getTitle() + "\" is paused; resume it to create work orders.");
        }
        if (preventiveOrders.hasWorkOrder(schedule)) {
            WorkOrderSummary open = workOrders.find(schedule.getCurrentWorkOrderId()).orElseThrow();
            throw new BusinessRuleException(MaintenanceErrorCode.WORK_ORDER_ALREADY_OPEN,
                    "\"" + schedule.getTitle() + "\" already has work order " + open.numberLabel()
                            + "; it must be closed before the next one is created.");
        }
        EquipmentSummary machine = preventiveOrders.usableEquipment(schedule.getEquipmentId());
        preventiveOrders.create(schedule, machine, today());
        return view(schedule);
    }

    /** @param lastCompletedHours the running hours at the last completion; {@code null} when there was none */
    private SchedulePlan plan(UUID equipmentId, ScheduleInput input, BigDecimal lastCompletedHours) {
        if (input.intervalValue() > input.intervalUnit().maxInterval()) {
            throw new BusinessRuleException(MaintenanceErrorCode.INTERVAL_TOO_LONG,
                    "The interval can be at most " + input.intervalUnit().maxInterval() + ".");
        }
        LocalDate dueDate = input.nextDueDate();
        BigDecimal dueHours = null;
        if (input.intervalUnit() == IntervalUnit.HOURS) {
            if (input.dueBasis() == DueBasis.FIXED) {
                throw new BusinessRuleException(MaintenanceErrorCode.HOURS_CANNOT_BE_FIXED,
                        "Operating hours are counted from the last completion, so the due basis cannot be FIXED.");
            }
            dueHours = dueHours(equipmentId, input, lastCompletedHours);
            dueDate = operatingHours.expectedDueDate(equipmentId, dueHours);
        } else if (dueDate == null) {
            throw new BusinessRuleException(MaintenanceErrorCode.DUE_DATE_REQUIRED,
                    "A schedule by days, weeks or months needs its next due date.");
        }
        return new SchedulePlan(input.title(), input.maintenanceInstructions(), input.intervalValue(),
                input.intervalUnit(), input.dueBasis(), dueDate, dueHours,
                input.leadTimeDays() != null ? input.leadTimeDays() : settings.pmLeadTimeDays(),
                input.gracePeriodDays() != null ? input.gracePeriodDays() : settings.pmGracePeriodDays(),
                input.needsLineShutdown(), input.tasks());
    }

    private BigDecimal dueHours(UUID equipmentId, ScheduleInput input, BigDecimal lastCompletedHours) {
        if (input.nextDueReading() != null) {
            return operatingHours.runningHoursFor(equipmentId, input.nextDueReading());
        }
        BigDecimal from = lastCompletedHours != null ? lastCompletedHours
                : operatingHours.runningHoursNow(equipmentId);
        return from.add(BigDecimal.valueOf(input.intervalValue()));
    }

    private MaintenanceSchedule load(UUID id) {
        return schedules.findById(id).orElseThrow(() -> notFound(id));
    }

    /** Checks the version and locks the schedule, so of two changes at the same time the second gets 409. */
    private MaintenanceSchedule loadForChange(UUID id, long version) {
        MaintenanceSchedule schedule = load(id);
        schedule.checkVersion(version);
        try {
            entityManager.lock(schedule, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        } catch (OptimisticLockException e) {
            throw new StaleVersionException("MaintenanceSchedule", id);
        }
        return schedule;
    }

    private ScheduleView view(MaintenanceSchedule schedule) {
        schedule.getTasks().size();
        WorkOrderSummary current = schedule.getCurrentWorkOrderId() == null ? null
                : workOrders.find(schedule.getCurrentWorkOrderId()).orElse(null);
        MeterPoint meter = schedule.isByOperatingHours()
                ? meters.current(schedule.getEquipmentId()).orElse(null) : null;
        return new ScheduleView(schedule, equipment.find(schedule.getEquipmentId()).orElse(null), current, meter,
                today());
    }

    private Page<ScheduleView> views(Page<MaintenanceSchedule> page) {
        List<MaintenanceSchedule> content = page.getContent();
        Map<UUID, EquipmentSummary> equipmentById =
                equipment.findAll(content.stream().map(MaintenanceSchedule::getEquipmentId).toList());
        Map<UUID, WorkOrderSummary> ordersById = workOrders.findAll(content.stream()
                .map(MaintenanceSchedule::getCurrentWorkOrderId).filter(Objects::nonNull).toList());
        Map<UUID, MeterPoint> metersById = meters.current(content.stream()
                .filter(MaintenanceSchedule::isByOperatingHours).map(MaintenanceSchedule::getEquipmentId).distinct()
                .toList());
        LocalDate today = today();
        return page.map(schedule -> {
            schedule.getTasks().size();
            return new ScheduleView(schedule, equipmentById.get(schedule.getEquipmentId()),
                    schedule.getCurrentWorkOrderId() == null ? null : ordersById.get(schedule.getCurrentWorkOrderId()),
                    schedule.isByOperatingHours() ? metersById.get(schedule.getEquipmentId()) : null, today);
        });
    }

    private void publish(MaintenanceSchedule schedule, Change change, LocalDate previousDue, UUID workOrderId,
            UUID by) {
        events.publishEvent(new MaintenanceScheduleChanged(UUID.randomUUID(), schedule.getOrganizationId(),
                schedule.getId(), schedule.getEquipmentId(), schedule.getTitle(), change, previousDue,
                schedule.getNextDueDate(), workOrderId, by));
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), settings.timeZone());
    }

    private static NotFoundException notFound(UUID id) {
        return NotFoundException.of("Maintenance schedule", id);
    }

    private static Specification<MaintenanceSchedule> matching(ScheduleFilter filter) {
        List<Specification<MaintenanceSchedule>> parts = new ArrayList<>();
        String query = Text.blankToNull(filter.query());
        if (query != null) {
            String pattern = "%" + query.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                    .replace("_", "\\_") + "%";
            parts.add((root, q, cb) -> cb.like(cb.lower(root.get("title")), pattern, '\\'));
        }
        if (filter.equipmentId() != null) {
            parts.add((root, q, cb) -> cb.equal(root.get("equipmentId"), filter.equipmentId()));
        }
        if (filter.active() != null) {
            parts.add((root, q, cb) -> cb.equal(root.get("active"), filter.active()));
        }
        return Specification.allOf(parts);
    }
}
