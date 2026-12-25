package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentMaintenance;
import com.workix.failureanalysis.DowntimeReason;
import com.workix.failureanalysis.FailureAnalysisErrorCode;
import com.workix.failureanalysis.FailureReported;
import com.workix.failureanalysis.ProductionImpact;
import com.workix.failureanalysis.internal.domain.DowntimeEvent;
import com.workix.failureanalysis.internal.domain.DowntimeEvent.Details;
import com.workix.failureanalysis.internal.domain.DowntimeEventRepository;
import com.workix.failureanalysis.internal.domain.DowntimeSource;
import com.workix.failureanalysis.internal.domain.FailureReport;
import com.workix.failureanalysis.internal.domain.FailureReportRepository;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderDirectory.WorkOrderSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Downtime events (US-06.2): the periods a piece of equipment could not run, recorded without gaps or overlaps so
 * reliability figures can be trusted. A breakdown that stopped the equipment opens one; people record, close, split
 * and correct them; the equipment's status follows (STOPPED while an event is open, RUNNING once it is closed).
 */
@Service
public class DowntimeService {

    static final String OVERLAP_CONSTRAINT = "ex_downtime_event_no_overlap";

    private static final Logger log = LoggerFactory.getLogger(DowntimeService.class);

    /** Clocks of tablets and the server drift a little; a time this far ahead still counts as now. */
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(5);

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final DowntimeEventRepository downtime;
    private final FailureReportRepository reports;
    private final EquipmentCatalog equipment;
    private final EquipmentMaintenance maintenance;
    private final WorkOrderDirectory workOrders;
    private final UserDirectory users;
    private final CurrentUserProvider currentUser;
    private final Clock clock;

    DowntimeService(DowntimeEventRepository downtime, FailureReportRepository reports, EquipmentCatalog equipment,
            EquipmentMaintenance maintenance, WorkOrderDirectory workOrders, UserDirectory users,
            CurrentUserProvider currentUser, Clock clock) {
        this.downtime = downtime;
        this.reports = reports;
        this.equipment = equipment;
        this.maintenance = maintenance;
        this.workOrders = workOrders;
        this.users = users;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * Filters for the downtime list; {@code null} or empty means "any".
     *
     * @param open {@code true} only events still open, {@code false} only closed ones
     * @param from with {@code to}: events overlapping {@code [from, to)}
     */
    public record DowntimeFilter(UUID equipmentId, Boolean open, Set<DowntimeReason> reasons, Instant from,
            Instant to, UUID failureReportId, UUID workOrderId) {
    }

    /**
     * A downtime event recorded by a person.
     *
     * @param endedAt         empty while the equipment is still down
     * @param failureReportId when given without a work order, the report's work order is linked too, and the other
     *                        way round
     */
    public record DowntimeInput(UUID equipmentId, Instant startedAt, Instant endedAt, Details details,
            UUID failureReportId, UUID workOrderId) {
    }

    /** A correction of an event's period, details and links. {@code endedAt} must stay empty for an open event. */
    public record DowntimeChange(Instant startedAt, Instant endedAt, Details details, UUID failureReportId,
            UUID workOrderId) {
    }

    /** How the equipment came back, recorded when an event is closed; empty values keep the event's details. */
    public record Closing(Instant endedAt, ProductionImpact productionImpact, BigDecimal lostProduction,
            String notes) {
    }

    /**
     * An event with what it refers to.
     *
     * @param equipment     {@code null} only if the equipment can no longer be found
     * @param failureReport the linked breakdown report, if any
     * @param now           the moment the view was made, for the duration of an open event
     */
    public record DowntimeView(DowntimeEvent event, EquipmentSummary equipment, FailureReport failureReport,
            WorkOrderSummary workOrder, Map<UUID, UserSummary> people, Instant now) {
    }

    public record SplitResult(DowntimeView first, DowntimeView second) {
    }

    @Transactional(readOnly = true)
    public Page<DowntimeView> list(DowntimeFilter filter, Pageable pageable) {
        Page<DowntimeEvent> page = downtime.findAll(matching(filter), pageable);
        return page.map(views(page.getContent()));
    }

    @Transactional(readOnly = true)
    public DowntimeView get(UUID id) {
        return view(load(id));
    }

    /** Records downtime by hand (US-06.2). An open event stops the equipment. */
    @Transactional
    public DowntimeView create(DowntimeInput input) {
        CurrentUser user = currentUser.require();
        EquipmentSummary machine = equipment.find(input.equipmentId()).orElseThrow(() -> new BusinessRuleException(
                FailureAnalysisErrorCode.UNKNOWN_EQUIPMENT, "Equipment " + input.equipmentId() + " was not found."));
        if (input.endedAt() == null && machine.retired()) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + machine.assetCode() + " is retired; it cannot go down any more.");
        }
        requireNotInFuture(input.startedAt());
        requireNotInFuture(input.endedAt());
        DowntimeEvent event = new DowntimeEvent(machine.id(), input.startedAt(), input.endedAt(), input.details(),
                DowntimeSource.MANUAL, user.userId());
        Links links = links(machine.id(), input.failureReportId(), input.workOrderId());
        event.link(links.failureReportId(), links.workOrderId());
        requireNoOverlap(event);
        insert(event);
        if (event.isOpen()) {
            maintenance.stop(machine.id(), "Downtime recorded: " + label(event.getReason()));
        }
        return view(event);
    }

    /** Corrects an event's period, reason, production impact and links (US-06.2, 06.2.4). */
    @Transactional
    public DowntimeView update(UUID id, long version, DowntimeChange change) {
        DowntimeEvent event = load(id);
        event.checkVersion(version);
        requireNotInFuture(change.startedAt());
        requireNotInFuture(change.endedAt());
        event.reschedule(change.startedAt(), change.endedAt());
        event.describe(change.details());
        Links links = links(event.getEquipmentId(), change.failureReportId(), change.workOrderId());
        event.link(links.failureReportId(), links.workOrderId());
        requireNoOverlap(event);
        flush();
        return view(event);
    }

    /** The equipment runs again: ends the event and sets the equipment RUNNING (US-06.2). */
    @Transactional
    public DowntimeView close(UUID id, long version, Closing closing) {
        CurrentUser user = currentUser.require();
        DowntimeEvent event = load(id);
        event.checkVersion(version);
        Instant at = closing.endedAt() != null ? closing.endedAt() : clock.instant();
        requireNotInFuture(at);
        event.close(at, user.userId());
        if (closing.productionImpact() != null || closing.lostProduction() != null || closing.notes() != null) {
            event.describe(new Details(event.getReason(),
                    Objects.requireNonNullElse(closing.productionImpact(), event.getProductionImpact()),
                    closing.lostProduction() != null ? closing.lostProduction() : event.getLostProduction(),
                    closing.notes() != null ? closing.notes() : event.getNotes()));
        }
        flush();
        maintenance.resume(event.getEquipmentId(), "Downtime ended");
        return view(event);
    }

    /**
     * Splits an event in two at {@code at} (US-06.2): the first part keeps its details, the second gets
     * {@code secondPart}. Both keep the links; an open event's second part stays open.
     */
    @Transactional
    public SplitResult split(UUID id, long version, Instant at, Details secondPart) {
        CurrentUser user = currentUser.require();
        DowntimeEvent first = load(id);
        first.checkVersion(version);
        requireNotInFuture(at);
        DowntimeEvent second = first.splitAt(at, secondPart, user.userId());
        // Shorten the first part before the second is inserted: Hibernate writes inserts before updates, and the
        // exclusion constraint is checked on every statement.
        flush();
        insert(second);
        Function<DowntimeEvent, DowntimeView> view = views(List.of(first, second));
        return new SplitResult(view.apply(first), view.apply(second));
    }

    /**
     * A breakdown stopped the equipment (FR-05): opens unplanned downtime at the failure time and stops the
     * equipment. Runs once per event even when it is delivered again. When the equipment is already down, the open
     * event goes on (linked to the report if it had no link yet). When a recorded period reaches past the failure
     * time, the new event starts where that period ends, so nothing overlaps.
     */
    @Transactional
    public void openForBreakdown(FailureReported reported) {
        if (!reported.equipmentStopped() || downtime.existsBySourceEventId(reported.eventId())) {
            return;
        }
        List<DowntimeEvent> later = downtime.findAll(
                overlapping(reported.equipmentId(), reported.failedAt(), null, null), Sort.by("startedAt"));
        DowntimeEvent open = later.stream().filter(DowntimeEvent::isOpen).findFirst().orElse(null);
        if (open != null) {
            if (open.getFailureReportId() == null && open.getWorkOrderId() == null) {
                open.link(reported.failureReportId(), reported.workOrderId());
                flush();
            }
            log.info("Breakdown {} reported on equipment {} that is already down; its downtime goes on",
                    FailureReport.formatNumber(reported.number()), reported.equipmentId());
            return;
        }
        Instant start = later.stream().map(DowntimeEvent::getEndedAt).reduce(reported.failedAt(),
                (a, b) -> a.isAfter(b) ? a : b);
        insert(DowntimeEvent.openedByBreakdown(reported.equipmentId(), start,
                ProductionImpact.ofRating(reported.productionImpact()), reported.failureReportId(),
                reported.workOrderId(), reported.eventId(), reported.reportedBy()));
        maintenance.stop(reported.equipmentId(), "Breakdown " + FailureReport.formatNumber(reported.number()));
    }

    /**
     * The work order behind open downtime was completed: the repair is done, so the downtime ends at that moment and
     * the equipment runs again (US-06.2). Nothing happens when the downtime was already closed.
     *
     * @param completedBy who completed the order; recorded as closing the downtime
     */
    @Transactional
    public void closeForCompletedWorkOrder(UUID workOrderId, Instant completedAt, UUID completedBy) {
        for (DowntimeEvent event : downtime.findOpenByWorkOrderId(workOrderId)) {
            if (!completedAt.isAfter(event.getStartedAt())) {
                log.warn("Work order {} was completed before its downtime {} started; the downtime stays open",
                        workOrderId, event.getId());
                continue;
            }
            event.close(completedAt, completedBy);
            flush();
            maintenance.resume(event.getEquipmentId(), "Repair completed");
        }
    }

    private DowntimeEvent load(UUID id) {
        return downtime.findById(id).orElseThrow(() -> NotFoundException.of("Downtime event", id));
    }

    private void requireNotInFuture(Instant at) {
        if (at != null && at.isAfter(clock.instant().plus(CLOCK_TOLERANCE))) {
            throw new BusinessRuleException(FailureAnalysisErrorCode.DOWNTIME_TIME_IN_FUTURE,
                    "Downtime cannot start or end in the future.");
        }
    }

    /** Checks before writing, so the answer can name the period in the way. */
    private void requireNoOverlap(DowntimeEvent event) {
        downtime.findAll(overlapping(event.getEquipmentId(), event.getStartedAt(), event.getEndedAt(), event.getId()),
                Sort.by("startedAt")).stream().findFirst().ifPresent(clash -> {
                    throw overlap("It would overlap the downtime from " + TIME.format(clash.getStartedAt())
                            + (clash.isOpen() ? ", which is still open." : " to " + TIME.format(clash.getEndedAt())
                                    + "."));
                });
    }

    private void insert(DowntimeEvent event) {
        try {
            downtime.saveAndFlush(event);
        } catch (DataIntegrityViolationException e) {
            throw translate(e);
        }
    }

    private void flush() {
        try {
            downtime.flush();
        } catch (DataIntegrityViolationException e) {
            throw translate(e);
        }
    }

    /** Two writes at the same moment can both pass {@link #requireNoOverlap}; the constraint catches the second. */
    private static RuntimeException translate(DataIntegrityViolationException e) {
        return Constraints.violates(e, OVERLAP_CONSTRAINT)
                ? overlap("It would overlap another downtime period of the same equipment.")
                : e;
    }

    private static BusinessRuleException overlap(String detail) {
        return new BusinessRuleException(FailureAnalysisErrorCode.DOWNTIME_OVERLAP,
                "Downtime periods of one piece of equipment cannot overlap. " + detail);
    }

    private record Links(UUID failureReportId, UUID workOrderId) {
    }

    /**
     * Linked records must exist and be about the same equipment. A report brings its corrective work order along,
     * and a corrective work order its report.
     */
    private Links links(UUID equipmentId, UUID failureReportId, UUID workOrderId) {
        UUID orderId = workOrderId;
        UUID reportId = failureReportId;
        if (failureReportId != null) {
            FailureReport report = reports.findById(failureReportId).orElseThrow(() -> new BusinessRuleException(
                    FailureAnalysisErrorCode.UNKNOWN_FAILURE_REPORT,
                    "Breakdown report " + failureReportId + " was not found."));
            if (!report.getEquipmentId().equals(equipmentId)) {
                throw new BusinessRuleException(FailureAnalysisErrorCode.LINK_TO_OTHER_EQUIPMENT,
                        FailureReport.formatNumber(report.getNumber()) + " is about other equipment.");
            }
            if (orderId == null) {
                orderId = report.getWorkOrderId();
            }
        }
        if (orderId != null) {
            UUID id = orderId;
            WorkOrderSummary order = workOrders.find(id).orElseThrow(() -> new BusinessRuleException(
                    FailureAnalysisErrorCode.UNKNOWN_WORK_ORDER, "Work order " + id + " was not found."));
            if (!equipmentId.equals(order.equipmentId())) {
                throw new BusinessRuleException(FailureAnalysisErrorCode.LINK_TO_OTHER_EQUIPMENT,
                        order.numberLabel() + " is about other equipment.");
            }
            if (reportId == null) {
                reportId = reports.findByWorkOrderId(id).map(FailureReport::getId).orElse(null);
            }
        }
        return new Links(reportId, orderId);
    }

    private static String label(DowntimeReason reason) {
        String words = reason.name().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private DowntimeView view(DowntimeEvent event) {
        return views(List.of(event)).apply(event);
    }

    /** Looks up what the events refer to in one go per kind, so a page costs a fixed number of queries. */
    private Function<DowntimeEvent, DowntimeView> views(Collection<DowntimeEvent> events) {
        Map<UUID, EquipmentSummary> machines =
                equipment.findAll(events.stream().map(DowntimeEvent::getEquipmentId).collect(Collectors.toSet()));
        Map<UUID, FailureReport> failureReports = reports.findAllById(ids(events, DowntimeEvent::getFailureReportId))
                .stream().collect(Collectors.toMap(FailureReport::getId, Function.identity()));
        Map<UUID, WorkOrderSummary> orders = workOrders.findAll(ids(events, DowntimeEvent::getWorkOrderId));
        Set<UUID> people = new LinkedHashSet<>(ids(events, DowntimeEvent::getOpenedBy));
        people.addAll(ids(events, DowntimeEvent::getClosedBy));
        Map<UUID, UserSummary> names = users.findUsers(people);
        Instant now = clock.instant();
        return event -> new DowntimeView(event, machines.get(event.getEquipmentId()),
                failureReports.get(event.getFailureReportId()), orders.get(event.getWorkOrderId()), names, now);
    }

    private static Set<UUID> ids(Collection<DowntimeEvent> events, Function<DowntimeEvent, UUID> id) {
        Set<UUID> ids = new HashSet<>();
        for (DowntimeEvent event : events) {
            UUID value = id.apply(event);
            if (value != null) {
                ids.add(value);
            }
        }
        return ids;
    }

    /**
     * Events of the equipment whose period overlaps {@code [start, end)}; an empty {@code end} means "from start on".
     */
    private static Specification<DowntimeEvent> overlapping(UUID equipmentId, Instant start, Instant end,
            UUID exceptId) {
        Specification<DowntimeEvent> spec = (root, q, cb) -> cb.and(
                cb.equal(root.get("equipmentId"), equipmentId),
                cb.or(cb.isNull(root.get("endedAt")), cb.greaterThan(root.get("endedAt"), start)));
        if (end != null) {
            spec = spec.and((root, q, cb) -> cb.lessThan(root.get("startedAt"), end));
        }
        if (exceptId != null) {
            spec = spec.and((root, q, cb) -> cb.notEqual(root.get("id"), exceptId));
        }
        return spec;
    }

    private static Specification<DowntimeEvent> matching(DowntimeFilter filter) {
        Specification<DowntimeEvent> spec = Specification.unrestricted();
        if (filter.equipmentId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("equipmentId"), filter.equipmentId()));
        }
        if (filter.open() != null) {
            spec = spec.and((root, q, cb) -> filter.open()
                    ? cb.isNull(root.get("endedAt"))
                    : cb.isNotNull(root.get("endedAt")));
        }
        if (filter.reasons() != null && !filter.reasons().isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("reason").in(filter.reasons()));
        }
        if (filter.from() != null) {
            spec = spec.and((root, q, cb) -> cb.or(cb.isNull(root.get("endedAt")),
                    cb.greaterThan(root.get("endedAt"), filter.from())));
        }
        if (filter.to() != null) {
            spec = spec.and((root, q, cb) -> cb.lessThan(root.get("startedAt"), filter.to()));
        }
        if (filter.failureReportId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("failureReportId"), filter.failureReportId()));
        }
        if (filter.workOrderId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("workOrderId"), filter.workOrderId()));
        }
        return spec;
    }
}
