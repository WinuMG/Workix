package com.workix.maintenance.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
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
    private final EquipmentCatalog equipment;
    private final WorkOrderDirectory workOrders;
    private final OrganizationSettingsLookup settings;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;
    private final Clock clock;

    MaintenanceScheduleService(MaintenanceScheduleRepository schedules, PreventiveWorkOrders preventiveOrders,
            EquipmentCatalog equipment, WorkOrderDirectory workOrders, OrganizationSettingsLookup settings,
            CurrentUserProvider currentUser, ApplicationEventPublisher events, EntityManager entityManager,
            Clock clock) {
        this.schedules = schedules;
        this.preventiveOrders = preventiveOrders;
        this.equipment = equipment;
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
     * @param nextDueDate     the due date of the coming cycle (the first one for a new schedule)
     * @param leadTimeDays    empty for the organization's default (7 unless changed)
     * @param gracePeriodDays empty for the organization's default (0 unless changed)
     */
    public record ScheduleInput(String title, String maintenanceInstructions, int intervalValue,
            IntervalUnit intervalUnit, DueBasis dueBasis, LocalDate nextDueDate, Integer leadTimeDays,
            Integer gracePeriodDays, boolean needsLineShutdown, List<String> tasks) {
    }

    /** {@code null} or empty means "any". @param query part of the title */
    public record ScheduleFilter(String query, UUID equipmentId, Boolean active) {
    }

    /**
     * A schedule with what it refers to.
     *
     * @param equipment        {@code null} only if the equipment can no longer be found
     * @param currentWorkOrder the current cycle's work order; {@code null} when it has none
     * @param today            the organization's current date, for the due state
     */
    public record ScheduleView(MaintenanceSchedule schedule, EquipmentSummary equipment,
            WorkOrderSummary currentWorkOrder, LocalDate today) {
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
     * @throws BusinessRuleException {@code UNKNOWN_EQUIPMENT} or {@code EQUIPMENT_RETIRED}
     */
    @Transactional
    public ScheduleView create(UUID equipmentId, ScheduleInput input) {
        UUID by = currentUser.require().userId();
        preventiveOrders.usableEquipment(equipmentId);
        MaintenanceSchedule schedule = schedules.saveAndFlush(new MaintenanceSchedule(equipmentId, plan(input), by));
        publish(schedule, Change.CREATED, null, null, by);
        return view(schedule);
    }

    /** @throws StaleVersionException when {@code version} is not the current one */
    @Transactional
    public ScheduleView update(UUID id, long version, ScheduleInput input) {
        UUID by = currentUser.require().userId();
        MaintenanceSchedule schedule = loadForChange(id, version);
        LocalDate previousDue = schedule.getNextDueDate();
        schedule.change(plan(input));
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

    private SchedulePlan plan(ScheduleInput input) {
        return new SchedulePlan(input.title(), input.maintenanceInstructions(), input.intervalValue(),
                input.intervalUnit(), input.dueBasis(), input.nextDueDate(),
                input.leadTimeDays() != null ? input.leadTimeDays() : settings.pmLeadTimeDays(),
                input.gracePeriodDays() != null ? input.gracePeriodDays() : settings.pmGracePeriodDays(),
                input.needsLineShutdown(), input.tasks());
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
        return new ScheduleView(schedule, equipment.find(schedule.getEquipmentId()).orElse(null), current, today());
    }

    private Page<ScheduleView> views(Page<MaintenanceSchedule> page) {
        List<MaintenanceSchedule> content = page.getContent();
        Map<UUID, EquipmentSummary> equipmentById =
                equipment.findAll(content.stream().map(MaintenanceSchedule::getEquipmentId).toList());
        Map<UUID, WorkOrderSummary> ordersById = workOrders.findAll(content.stream()
                .map(MaintenanceSchedule::getCurrentWorkOrderId).filter(Objects::nonNull).toList());
        LocalDate today = today();
        return page.map(schedule -> {
            schedule.getTasks().size();
            return new ScheduleView(schedule, equipmentById.get(schedule.getEquipmentId()),
                    schedule.getCurrentWorkOrderId() == null ? null : ordersById.get(schedule.getCurrentWorkOrderId()),
                    today);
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
