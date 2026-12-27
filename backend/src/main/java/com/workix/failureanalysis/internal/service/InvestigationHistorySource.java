package com.workix.failureanalysis.internal.service;

import com.workix.equipment.EquipmentHistorySource;
import com.workix.failureanalysis.InvestigationStatus;
import com.workix.failureanalysis.internal.domain.Investigation;
import com.workix.failureanalysis.internal.domain.InvestigationRepository;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The failure investigations in an equipment's history (US-04.2, US-10.2), at the moment they were opened. Technicians
 * see the same ones as in the list of investigations: those they investigate or own an action in.
 */
@Component
class InvestigationHistorySource implements EquipmentHistorySource {

    /** Stands in for "no equipment chosen": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final UUID NONE = new UUID(0, 0);

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final InvestigationRepository investigations;
    private final CurrentUserProvider currentUser;

    InvestigationHistorySource(InvestigationRepository investigations, CurrentUserProvider currentUser) {
        this.investigations = investigations;
        this.currentUser = currentUser;
    }

    @Override
    public Kind kind() {
        return Kind.INVESTIGATION;
    }

    @Override
    public Permission readPermission() {
        return Permission.FAILURE_READ;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(UUID equipmentId) {
        return investigations.count(visibleOf(equipmentId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Entry> newest(UUID equipmentId, int limit) {
        List<Investigation> newest = investigations.findBy(visibleOf(equipmentId),
                query -> query.sortBy(NEWEST_FIRST).limit(limit).all());
        return newest.stream().map(InvestigationHistorySource::entry).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countBetween(Instant from, Instant to, UUID equipmentId) {
        return investigations.countBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentEntry> between(Instant from, Instant to, UUID equipmentId) {
        return investigations.findBetween(from, to, equipmentId == null, equipmentId == null ? NONE : equipmentId).stream()
                .map(investigation -> new EquipmentEntry(investigation.getEquipmentId(), entry(investigation)))
                .toList();
    }

    private Specification<Investigation> visibleOf(UUID equipmentId) {
        Specification<Investigation> ofEquipment = (root, query, cb) -> cb.equal(root.get("equipmentId"), equipmentId);
        return ofEquipment.and(InvestigationAccess.visibleTo(currentUser.require()));
    }

    private static Entry entry(Investigation investigation) {
        // A reopened investigation keeps its old root cause, but that is in doubt again.
        String title = investigation.getStatus() == InvestigationStatus.COMPLETED
                ? investigation.getRootCauseSummary() : investigation.getSubject();
        // One that a recommendation led to is not about a kind of failure; its trigger says what it is.
        String category = investigation.getCategory() != null ? investigation.getCategory().name()
                : investigation.getTrigger().name();
        return new Entry(investigation.getId(), Investigation.formatNumber(investigation.getNumber()), title,
                category, investigation.getStatus().name(), investigation.getCreatedAt(),
                investigation.getCancelledAt() != null ? investigation.getCancelledAt()
                        : investigation.getCompletedAt());
    }
}
