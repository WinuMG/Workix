package com.workix.recommendation.internal.service;

import com.workix.failureanalysis.DowntimeHistory;
import com.workix.failureanalysis.DowntimeHistory.DowntimePeriod;
import com.workix.failureanalysis.EquipmentFailures;
import com.workix.failureanalysis.EquipmentFailures.FailureSummary;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.recommendation.internal.domain.Evidence.LinkedRecord;
import com.workix.recommendation.internal.domain.Evidence.RecordType;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The breakdowns behind unplanned downtime, longest first: those are the ones worth opening. */
@Component
class DowntimeEvidence {

    private final DowntimeHistory history;
    private final EquipmentFailures failures;
    private final OrganizationSettingsLookup settings;
    private final Clock clock;

    DowntimeEvidence(DowntimeHistory history, EquipmentFailures failures, OrganizationSettingsLookup settings,
            Clock clock) {
        this.history = history;
        this.failures = failures;
        this.settings = settings;
        this.clock = clock;
    }

    /** The breakdowns whose repair is finished. */
    List<LinkedRecord> repairs(UUID equipmentId, LocalDate from, LocalDate to) {
        return records(equipmentId, from, to, period -> period.endedAt() != null, "Repaired in ");
    }

    /** Every breakdown that stopped the equipment, also one that still does. */
    List<LinkedRecord> breakdowns(UUID equipmentId, LocalDate from, LocalDate to) {
        return records(equipmentId, from, to, period -> true, "Down for ");
    }

    private List<LinkedRecord> records(UUID equipmentId, LocalDate from, LocalDate to,
            Predicate<DowntimePeriod> which, String note) {
        List<DowntimePeriod> periods = history.overlapping(from.atStartOfDay(settings.timeZone()).toInstant(),
                        to.plusDays(1).atStartOfDay(settings.timeZone()).toInstant(), equipmentId).stream()
                .filter(period -> !period.planned() && period.failureReportId() != null).filter(which)
                .sorted(Comparator.comparing(this::lasted).reversed()).toList();
        Map<UUID, FailureSummary> reports = failures.findAll(
                periods.stream().map(DowntimePeriod::failureReportId).collect(Collectors.toSet()));
        return periods.stream().map(period -> {
            FailureSummary report = reports.get(period.failureReportId());
            return report == null ? null : new LinkedRecord(RecordType.FAILURE_REPORT, report.id(),
                    report.numberLabel(), note + Figures.hoursText(Figures.hours(lasted(period))),
                    period.startedAt());
        }).filter(Objects::nonNull).toList();
    }

    private Duration lasted(DowntimePeriod period) {
        Instant end = period.endedAt() == null ? clock.instant() : period.endedAt();
        return Duration.between(period.startedAt(), end);
    }
}
