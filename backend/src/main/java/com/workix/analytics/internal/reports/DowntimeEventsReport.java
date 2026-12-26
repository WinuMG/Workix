package com.workix.analytics.internal.reports;

import com.workix.analytics.internal.domain.Amounts;
import com.workix.analytics.internal.domain.TimeSpan;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.equipment.EquipmentPlacements;
import com.workix.equipment.EquipmentPlacements.EquipmentPlacement;
import com.workix.failureanalysis.DowntimeRecords;
import com.workix.failureanalysis.DowntimeRecords.DowntimeRecord;
import com.workix.organization.OrganizationSettingsLookup;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Every downtime event that touches the period, with the hours that lie in it and what they cost (FR-09): the events
 * behind the downtime analytics page (US-12.6), so the hours add up to the same total. An event that is still open
 * counts up to now.
 */
@Component
class DowntimeEventsReport implements ReportSource {

    private final DowntimeRecords downtime;
    private final EquipmentPlacements placements;
    private final OrganizationSettingsLookup settings;
    private final ReliabilityService periods;

    DowntimeEventsReport(DowntimeRecords downtime, EquipmentPlacements placements,
            OrganizationSettingsLookup settings, ReliabilityService periods) {
        this.downtime = downtime;
        this.placements = placements;
        this.settings = settings;
        this.periods = periods;
    }

    @Override
    public ReportType type() {
        return ReportType.DOWNTIME;
    }

    @Override
    public List<Column> columns() {
        return List.of(Column.text("Asset code", 9), Column.text("Equipment", 17), Column.text("Department", 13),
                Column.text("Reason", 15), Column.text("Planned", 7), Column.text("Failure category", 12),
                Column.text("Started", 12), Column.text("Ended", 12), Column.number("Hours in period", 8),
                Column.number("Cost (" + settings.currency() + ")", 11));
    }

    @Override
    public long count(ReportParameters parameters) {
        return select(parameters).events().size();
    }

    @Override
    public void write(ReportParameters parameters, Consumer<List<Object>> rows) {
        Selection selection = select(parameters);
        for (DowntimeRecord event : selection.events()) {
            EquipmentPlacement machine = selection.machines().get(event.equipmentId());
            Duration inPeriod = inPeriod(event, selection.span());
            BigDecimal cost = event.planned() ? Amounts.money(BigDecimal.ZERO)
                    : Amounts.cost(inPeriod, machine.downtimeCost().perHour());
            rows.accept(Arrays.asList(machine.assetCode(), machine.name(), machine.departmentName(),
                    CellText.words(event.reason()), event.planned() ? "Yes" : "No",
                    CellText.words(event.failureCategory()), event.startedAt(), event.endedAt(),
                    Amounts.hours(inPeriod), cost));
        }
    }

    private record Selection(TimeSpan span, List<DowntimeRecord> events, Map<UUID, EquipmentPlacement> machines) {
    }

    private Selection select(ReportParameters parameters) {
        TimeSpan span = periods.period(parameters.from(), parameters.to()).span();
        List<DowntimeRecord> events = downtime.overlapping(span.start(), span.end(), parameters.equipmentId());
        Map<UUID, EquipmentPlacement> machines = placements.findAll(
                events.stream().map(DowntimeRecord::equipmentId).collect(Collectors.toSet()));
        return new Selection(span, events.stream()
                .filter(event -> parameters.departmentId() == null || parameters.departmentId()
                        .equals(machines.get(event.equipmentId()).departmentId()))
                .sorted(Comparator.comparing(DowntimeRecord::startedAt).thenComparing(DowntimeRecord::id))
                .toList(), machines);
    }

    private static Duration inPeriod(DowntimeRecord event, TimeSpan period) {
        return new TimeSpan(event.startedAt(), event.endedAt() == null || event.endedAt().isAfter(period.end())
                ? period.end() : event.endedAt()).clipTo(period).duration();
    }
}
