package com.workix.failureanalysis.internal.service;

import com.workix.failureanalysis.CapaActionStatus;
import com.workix.failureanalysis.CapaRecords;
import com.workix.failureanalysis.internal.domain.CapaActionRepository;
import com.workix.failureanalysis.internal.domain.CapaActionRepository.CapaRow;
import com.workix.failureanalysis.internal.domain.Investigation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
class CapaRecordsService implements CapaRecords {

    /** Stand in for "no limit" and "all": PostgreSQL cannot tell the type of a bare null parameter. */
    private static final LocalDate FIRST_DAY = LocalDate.of(1, 1, 1);
    private static final LocalDate LAST_DAY = LocalDate.of(9999, 12, 31);
    private static final UUID NONE = new UUID(0, 0);

    private final CapaActionRepository actions;

    CapaRecordsService(CapaActionRepository actions) {
        this.actions = actions;
    }

    @Override
    @Transactional(readOnly = true)
    public long count(CapaQuery query) {
        return actions.countForReport(from(query), to(query), query.equipmentId() == null, equipment(query),
                statuses(query));
    }

    @Override
    @Transactional(readOnly = true)
    public List<CapaRecord> find(CapaQuery query) {
        return actions.findForReport(from(query), to(query), query.equipmentId() == null, equipment(query),
                statuses(query)).stream().map(CapaRecordsService::entry).toList();
    }

    private static LocalDate from(CapaQuery query) {
        return query.dueFrom() == null ? FIRST_DAY : query.dueFrom();
    }

    private static LocalDate to(CapaQuery query) {
        return query.dueTo() == null ? LAST_DAY : query.dueTo();
    }

    private static UUID equipment(CapaQuery query) {
        return query.equipmentId() == null ? NONE : query.equipmentId();
    }

    private static Set<CapaActionStatus> statuses(CapaQuery query) {
        return query.status() == null ? EnumSet.allOf(CapaActionStatus.class) : EnumSet.of(query.status());
    }

    private static CapaRecord entry(CapaRow row) {
        return new CapaRecord(row.getId(), Investigation.formatNumber(row.getInvestigationNumber()),
                row.getInvestigationStatus(), row.getEquipmentId(), row.getType(), row.getDescription(),
                row.getOwnerId(), row.getDueDate(), row.getStatus(), row.getStartedAt(), row.getDoneAt(),
                row.getVerifiedAt(), row.getIneffectiveCount());
    }
}
