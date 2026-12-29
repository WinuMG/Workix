package com.workix.workorder.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import com.workix.workorder.WorkOrderAssigned;
import com.workix.workorder.WorkOrderCreated;
import com.workix.workorder.WorkOrderErrorCode;
import com.workix.workorder.WorkOrderIntake;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderPriorities.PriorityState;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderPriorityChanged;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import com.workix.workorder.WorkOrderType;
import com.workix.workorder.internal.domain.AssignmentChange;
import com.workix.workorder.internal.domain.Text;
import com.workix.workorder.internal.domain.WorkOrder;
import com.workix.workorder.internal.domain.WorkOrderAssignment;
import com.workix.workorder.internal.domain.WorkOrderPlan;
import com.workix.workorder.internal.domain.WorkOrderRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaSubQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Work orders (US-05.1, FR-04): create them manually or for other modules, plan them (instructions and checklist),
 * assign and reassign their technicians, list them in priority order, and take the priority the engine calculated.
 * Executing, verifying and cancelling them is {@link WorkOrderLifecycleService}.
 */
@Service
public class WorkOrderService implements WorkOrderIntake, WorkOrderPriorities {

    /** {@code 42}, {@code WO-42} or {@code WO-000042} (any case) find work order 42. */
    private static final Pattern NUMBER = Pattern.compile("^(?:wo-?)?0*(\\d{1,15})$", Pattern.CASE_INSENSITIVE);

    private final WorkOrderRepository workOrders;
    private final WorkOrderNumbers numbers;
    private final EquipmentCatalog equipment;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final ApplicationEventPublisher events;
    private final WorkOrderAccess access;
    private final Clock clock;

    WorkOrderService(WorkOrderRepository workOrders, WorkOrderNumbers numbers, EquipmentCatalog equipment,
            UserDirectory users, CurrentUserProvider currentUser, ApplicationEventPublisher events,
            WorkOrderAccess access, Clock clock) {
        this.workOrders = workOrders;
        this.numbers = numbers;
        this.equipment = equipment;
        this.users = users;
        this.currentUser = currentUser;
        this.events = events;
        this.access = access;
        this.clock = clock;
    }

    /**
     * A work order a maintenance manager creates by hand.
     *
     * @param assignment the technicians to assign straight away; {@code null} leaves the order OPEN
     */
    public record WorkOrderInput(UUID equipmentId, WorkOrderType type, WorkOrderPlan plan, Assignment assignment) {
    }

    /** @param helperIds the complete list of helpers (empty for none) */
    public record Assignment(UUID leadTechnicianId, List<UUID> helperIds) {

        public Assignment {
            Objects.requireNonNull(leadTechnicianId, "leadTechnicianId");
            helperIds = helperIds == null ? List.of() : List.copyOf(helperIds);
        }
    }

    /**
     * Filters for the work order list; {@code null} or empty means "any".
     *
     * @param query        part of the title, or the work order number ({@code 42}, {@code WO-000042})
     * @param technicianId orders this technician is on, as lead or helper
     */
    public record WorkOrderFilter(String query, Set<WorkOrderStatus> statuses, Set<WorkOrderPriority> priorities,
            Set<WorkOrderType> types, UUID equipmentId, UUID technicianId, LocalDate dueFrom, LocalDate dueTo) {
    }

    /**
     * A work order with what it refers to. For the list, {@code people} holds the lead technicians; for a single
     * order, everyone it names (creator, technicians, history) and its checklist, technicians and history are loaded.
     *
     * @param equipment {@code null} only if the equipment can no longer be found
     * @param asOf      when the view was made, for durations that are still running
     */
    public record WorkOrderView(WorkOrder workOrder, EquipmentSummary equipment, Map<UUID, UserSummary> people,
            Instant asOf) {
    }

    @Transactional(readOnly = true)
    public Page<WorkOrderView> list(WorkOrderFilter filter, Pageable pageable) {
        Page<WorkOrder> page = page(matching(filter), pageable);
        List<WorkOrder> content = page.getContent();
        Map<UUID, EquipmentSummary> equipmentById =
                equipment.findAll(content.stream().map(WorkOrder::getEquipmentId).toList());
        Map<UUID, UserSummary> leads = users.findUsers(
                content.stream().map(WorkOrder::getLeadTechnicianId).filter(Objects::nonNull).toList());
        Instant asOf = clock.instant();
        return page.map(order -> new WorkOrderView(order, equipmentById.get(order.getEquipmentId()), leads, asOf));
    }

    /** Finds the ids first, which are in the index, so a page far back does not read every order before it. */
    private Page<WorkOrder> page(Specification<WorkOrder> matching, Pageable pageable) {
        Page<UUID> ids = workOrders.findBy(matching, orders -> orders.as(WorkOrderId.class).page(pageable))
                .map(WorkOrderId::id);
        Map<UUID, WorkOrder> orders = workOrders.findAllById(ids.getContent()).stream()
                .collect(Collectors.toMap(WorkOrder::getId, Function.identity()));
        return ids.map(orders::get);
    }

    private record WorkOrderId(UUID id) {
    }

    @Transactional(readOnly = true)
    public WorkOrderView get(UUID id) {
        return access.detail(access.load(id));
    }

    /** The users a work order can be assigned to: active users who may execute work orders, by name. */
    @Transactional(readOnly = true)
    public List<UserSummary> technicians() {
        return users.activeUsersWith(Permission.WORK_ORDER_EXECUTE);
    }

    @Transactional
    public WorkOrderView create(WorkOrderInput input) {
        CurrentUser user = currentUser.require();
        requireUsableEquipment(input.equipmentId());
        if (input.assignment() != null) {
            Assignment assignment = input.assignment();
            requireTechnicians(newPlacements(null, List.of(), assignment.leadTechnicianId(), assignment.helperIds()));
        }
        WorkOrder order = new WorkOrder(numbers.next(), input.type(), WorkOrderSource.MANUAL, null, null,
                input.equipmentId(), input.plan(), user.userId());
        AssignmentChange change = input.assignment() == null ? null
                : order.assign(input.assignment().leadTechnicianId(), input.assignment().helperIds(), null,
                        user.userId(), clock.instant());
        WorkOrder saved = workOrders.saveAndFlush(order);
        publishCreated(saved);
        if (change != null) {
            publishAssignment(saved, change, user.userId(), null);
        }
        return access.detail(saved);
    }

    /**
     * Changes the plan (title, description, instructions, priority, due date, checklist) before the work starts.
     *
     * @throws StaleVersionException when {@code version} is not the current one
     */
    @Transactional
    public WorkOrderView update(UUID id, long version, WorkOrderPlan plan) {
        WorkOrder order = access.loadForChange(id, version);
        WorkOrderPriority previousPriority = order.getPriority();
        order.changePlan(plan);
        access.flush();
        if (order.getPriority() != previousPriority) {
            events.publishEvent(new WorkOrderPriorityChanged(UUID.randomUUID(), order.getOrganizationId(),
                    order.getId(), previousPriority, order.getPriority(),
                    currentUser.current().map(CurrentUser::userId).orElse(null)));
        }
        return access.detail(order);
    }

    /**
     * Assigns the lead technician and helpers of an OPEN order, or reassigns them later (FR-04). The technicians who
     * got a new role on the order are announced with {@link WorkOrderAssigned} so they can be notified.
     *
     * @param helperIds the complete list of helpers after the change (empty for none)
     * @param reason    optional; kept in the status history
     */
    @Transactional
    public WorkOrderView assign(UUID id, long version, UUID leadTechnicianId, List<UUID> helperIds, String reason) {
        UUID by = currentUser.require().userId();
        WorkOrder order = access.loadForChange(id, version);
        order.checkAssignable();
        requireUsableEquipment(order.getEquipmentId());
        requireTechnicians(newPlacements(order.getLeadTechnicianId(), order.getHelperIds(), leadTechnicianId,
                helperIds));
        AssignmentChange change = order.assign(leadTechnicianId, helperIds, reason, by, clock.instant());
        access.flush();
        if (change.changed()) {
            publishAssignment(order, change, by, Text.blankToNull(reason));
        }
        return access.detail(order);
    }

    @Override
    @Transactional
    public UUID createCorrective(BreakdownOrder request) {
        Objects.requireNonNull(request.failureReportId(), "failureReportId");
        // A failure report is announced at least once; a second delivery finds the order of the first.
        var existing = workOrders.findByFailureReportId(request.failureReportId());
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        requireUsableEquipment(request.equipmentId());
        WorkOrderPlan plan = new WorkOrderPlan(request.title(), request.description(), null, request.priority(), null,
                null, List.of());
        return createForSystem(new WorkOrder(numbers.next(), WorkOrderType.CORRECTIVE, WorkOrderSource.BREAKDOWN,
                request.failureReportId(), null, request.equipmentId(), plan, null));
    }

    @Override
    @Transactional
    public UUID createPreventive(PreventiveOrder request) {
        Objects.requireNonNull(request.scheduleId(), "scheduleId");
        // Specification 10.3: one unfinished preventive order per schedule.
        var open = workOrders.findFirstByScheduleIdAndStatusIn(request.scheduleId(), WorkOrderStatus.UNFINISHED);
        if (open.isPresent()) {
            return open.get().getId();
        }
        requireUsableEquipment(request.equipmentId());
        WorkOrderPlan plan = new WorkOrderPlan(request.title(), null, request.maintenanceInstructions(),
                request.priority(), request.dueDate(), null, request.tasks());
        return createForSystem(new WorkOrder(numbers.next(), WorkOrderType.PREVENTIVE, WorkOrderSource.SCHEDULE,
                null, request.scheduleId(), request.equipmentId(), plan, null));
    }

    private UUID createForSystem(WorkOrder order) {
        WorkOrder saved = workOrders.saveAndFlush(order);
        publishCreated(saved);
        return saved.getId();
    }

    @Override
    @Transactional
    public boolean applyCalculated(UUID workOrderId, WorkOrderPriority priority, BigDecimal score) {
        WorkOrder order = access.loadLocked(workOrderId);
        boolean applied = order.applyCalculatedPriority(priority, score);
        access.flush();
        return applied;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PriorityState> find(UUID workOrderId) {
        return workOrderId == null ? Optional.empty()
                : workOrders.findById(workOrderId).map(WorkOrderService::priorityState);
    }

    @Override
    @Transactional
    public PriorityState override(UUID workOrderId, long version, WorkOrderPriority priority) {
        WorkOrder order = access.loadForChange(workOrderId, version);
        order.overridePriority(priority);
        access.flush();
        return priorityState(order);
    }

    private static PriorityState priorityState(WorkOrder order) {
        return new PriorityState(order.getId(), WorkOrder.formatNumber(order.getNumber()), order.getStatus(),
                order.getPriority(), order.getPriorityScore(), order.getVersion());
    }

    private void requireUsableEquipment(UUID equipmentId) {
        EquipmentSummary found = equipment.find(equipmentId).orElseThrow(() -> new BusinessRuleException(
                WorkOrderErrorCode.UNKNOWN_EQUIPMENT, "Equipment " + equipmentId + " was not found."));
        if (found.retired()) {
            throw new BusinessRuleException(WorkOrderErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + found.assetCode() + " is retired and cannot get new maintenance work.");
        }
    }

    /**
     * The technicians who get a new place on the order: the lead when it changes, and helpers who are not helpers
     * yet. Only they are checked, so a reassignment is not blocked by someone who stays on the order.
     */
    private static Set<UUID> newPlacements(UUID currentLead, Collection<UUID> currentHelpers, UUID lead,
            Collection<UUID> helpers) {
        Set<UUID> placements = new LinkedHashSet<>();
        if (!lead.equals(currentLead)) {
            placements.add(lead);
        }
        helpers.stream().filter(helper -> !currentHelpers.contains(helper)).forEach(placements::add);
        return placements;
    }

    /**
     * Each technician must exist in the organization, be active and be allowed to execute work orders. Another
     * organization's user gets the same answer as an id that does not exist.
     */
    private void requireTechnicians(Set<UUID> technicianIds) {
        if (technicianIds.isEmpty()) {
            return;
        }
        Map<UUID, UserSummary> found = users.findUsers(technicianIds);
        for (UUID id : technicianIds) {
            UserSummary technician = found.get(id);
            if (technician == null) {
                throw new BusinessRuleException(WorkOrderErrorCode.UNKNOWN_TECHNICIAN,
                        "Technician " + id + " was not found.");
            }
            if (!technician.active()) {
                throw new BusinessRuleException(WorkOrderErrorCode.TECHNICIAN_INACTIVE,
                        technician.fullName() + " is deactivated and cannot be assigned work.");
            }
            if (!technician.hasPermission(Permission.WORK_ORDER_EXECUTE)) {
                throw new BusinessRuleException(WorkOrderErrorCode.NOT_A_TECHNICIAN,
                        technician.fullName() + " is not allowed to execute work orders.");
            }
        }
    }

    private void publishCreated(WorkOrder order) {
        events.publishEvent(new WorkOrderCreated(UUID.randomUUID(), order.getOrganizationId(), order.getId(),
                order.getNumber(), order.getEquipmentId(), order.getType(), order.getSource(), order.getPriority(),
                order.getFailureReportId(), order.getScheduleId(), order.getCreatedBy()));
    }

    private void publishAssignment(WorkOrder order, AssignmentChange change, UUID by, String reason) {
        events.publishEvent(new WorkOrderAssigned(UUID.randomUUID(), order.getOrganizationId(), order.getId(),
                order.getNumber(), order.getPriority(), order.getLeadTechnicianId(),
                change.previousLeadTechnicianId(), change.helperIds(), change.newlyAssigned(),
                change.reassignment(), by));
        if (change.previousStatus() != order.getStatus()) {
            events.publishEvent(new WorkOrderStatusChanged(UUID.randomUUID(), order.getOrganizationId(),
                    order.getId(), change.previousStatus(), order.getStatus(), by, reason, clock.instant()));
        }
    }

    private static Specification<WorkOrder> matching(WorkOrderFilter filter) {
        List<Specification<WorkOrder>> parts = new ArrayList<>();
        String query = Text.blankToNull(filter.query());
        if (query != null) {
            String pattern = "%" + Like.escape(query.toLowerCase(Locale.ROOT)) + "%";
            Matcher number = NUMBER.matcher(query);
            Long wanted = number.matches() ? Long.valueOf(number.group(1)) : null;
            parts.add((root, q, cb) -> wanted == null
                    ? cb.like(cb.lower(root.get("title")), pattern, Like.ESCAPE)
                    : cb.or(cb.like(cb.lower(root.get("title")), pattern, Like.ESCAPE),
                            cb.equal(root.get("number"), wanted)));
        }
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            parts.add((root, q, cb) -> root.get("status").in(filter.statuses()));
        }
        if (filter.priorities() != null && !filter.priorities().isEmpty()) {
            parts.add((root, q, cb) -> root.get("priority").in(filter.priorities()));
        }
        if (filter.types() != null && !filter.types().isEmpty()) {
            parts.add((root, q, cb) -> root.get("type").in(filter.types()));
        }
        if (filter.equipmentId() != null) {
            parts.add((root, q, cb) -> cb.equal(root.get("equipmentId"), filter.equipmentId()));
        }
        if (filter.technicianId() != null) {
            // One set of ids instead of "leads or helps": with an "or" the database looks at every work order.
            parts.add((root, q, cb) -> {
                JpaSubQuery<UUID> leading = (JpaSubQuery<UUID>) q.subquery(UUID.class);
                var led = leading.from(WorkOrder.class);
                leading.select(led.get("id")).where(cb.equal(led.get("leadTechnicianId"), filter.technicianId()));
                JpaSubQuery<UUID> helping = (JpaSubQuery<UUID>) q.subquery(UUID.class);
                var assignment = helping.from(WorkOrderAssignment.class);
                helping.select(assignment.get("workOrder").get("id")).where(
                        cb.equal(assignment.get("technicianId"), filter.technicianId()),
                        cb.isNull(assignment.get("releasedAt")));
                return root.get("id").in(((HibernateCriteriaBuilder) cb).unionAll(leading, helping));
            });
        }
        if (filter.dueFrom() != null) {
            parts.add((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("dueDate"), filter.dueFrom()));
        }
        if (filter.dueTo() != null) {
            parts.add((root, q, cb) -> cb.lessThanOrEqualTo(root.get("dueDate"), filter.dueTo()));
        }
        return Specification.allOf(parts);
    }
}
