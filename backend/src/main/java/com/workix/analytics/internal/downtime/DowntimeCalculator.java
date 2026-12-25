package com.workix.analytics.internal.downtime;

import com.workix.analytics.internal.downtime.DowntimeReport.CategoryDowntime;
import com.workix.analytics.internal.downtime.DowntimeReport.DepartmentDowntime;
import com.workix.analytics.internal.downtime.DowntimeReport.EquipmentDowntime;
import com.workix.analytics.internal.downtime.DowntimeReport.Figures;
import com.workix.analytics.internal.downtime.DowntimeReport.MonthDowntime;
import com.workix.analytics.internal.downtime.DowntimeReport.Period;
import com.workix.equipment.EquipmentPlacements.EquipmentPlacement;
import com.workix.failureanalysis.DowntimeRecords.DowntimeRecord;
import com.workix.failureanalysis.FailureCategory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * The downtime figures of FR-09: events are clipped to the period, an event that is still open counts up to now, and
 * days and months are those of the organization's time zone.
 */
final class DowntimeCalculator {

    private static final Comparator<Figures> MOST_DOWNTIME = Comparator.comparing(Figures::total).reversed();

    private DowntimeCalculator() {
    }

    /**
     * @param records    downtime of the equipment to report on, whether or not it touches the period
     * @param placements where that equipment stands and its cost per hour, for every record
     */
    static DowntimeReport calculate(Period period, Instant now, List<DowntimeRecord> records,
            Map<UUID, EquipmentPlacement> placements) {
        Sum total = new Sum();
        Map<UUID, Sum> byEquipment = new HashMap<>();
        Map<UUID, Sum> byDepartment = new HashMap<>();
        Map<FailureCategory, Sum> byCategory = new HashMap<>();
        Map<YearMonth, Sum> byMonth = new HashMap<>();
        Map<UUID, String> departmentNames = new HashMap<>();

        for (DowntimeRecord record : records) {
            Instant start = later(record.startedAt(), period.start());
            Instant end = earlier(record.endedAt() == null ? now : record.endedAt(), period.end());
            if (!end.isAfter(start)) {
                continue;
            }
            EquipmentPlacement placement = placements.get(record.equipmentId());
            BigDecimal perHour = placement.downtimeCost().perHour();
            Duration duration = Duration.between(start, end);
            departmentNames.put(placement.departmentId(), placement.departmentName());
            total.add(record.planned(), duration, perHour);
            // HashMap takes null keys: no department, no breakdown report.
            sum(byEquipment, record.equipmentId()).add(record.planned(), duration, perHour);
            sum(byDepartment, placement.departmentId()).add(record.planned(), duration, perHour);
            sum(byCategory, record.failureCategory()).add(record.planned(), duration, perHour);

            for (Instant from = start; from.isBefore(end); ) {
                YearMonth month = YearMonth.from(from.atZone(period.zone()));
                Instant until = earlier(end,
                        month.plusMonths(1).atDay(1).atStartOfDay(period.zone()).toInstant());
                sum(byMonth, month).add(record.planned(), Duration.between(from, until), perHour);
                from = until;
            }
        }

        return new DowntimeReport(period, now, total.figures(),
                byEquipment.entrySet().stream().map(entry -> {
                            EquipmentPlacement placement = placements.get(entry.getKey());
                            return new EquipmentDowntime(placement.id(), placement.assetCode(), placement.name(),
                                    placement.downtimeCost(), entry.getValue().figures());
                        })
                        .sorted(mostDowntime(EquipmentDowntime::figures, EquipmentDowntime::assetCode)).toList(),
                byDepartment.entrySet().stream()
                        .map(entry -> new DepartmentDowntime(entry.getKey(), departmentNames.get(entry.getKey()),
                                entry.getValue().figures()))
                        .sorted(mostDowntime(DepartmentDowntime::figures, DepartmentDowntime::name)).toList(),
                byCategory.entrySet().stream()
                        .map(entry -> new CategoryDowntime(entry.getKey(), entry.getValue().figures()))
                        .sorted(mostDowntime(CategoryDowntime::figures,
                                row -> row.category() == null ? null : row.category().name())).toList(),
                YearMonth.from(period.from()).atDay(1).datesUntil(period.to().plusDays(1), java.time.Period.ofMonths(1))
                        .map(YearMonth::from)
                        .map(month -> new MonthDowntime(month, byMonth.getOrDefault(month, new Sum()).figures()))
                        .toList());
    }

    /** Most downtime first; equal ones by name, so the order never changes between two calls. */
    private static <T> Comparator<T> mostDowntime(Function<T, Figures> figures, Function<T, String> name) {
        return Comparator.comparing(figures, MOST_DOWNTIME)
                .thenComparing(name, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private static <K> Sum sum(Map<K, Sum> sums, K key) {
        return sums.computeIfAbsent(key, any -> new Sum());
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    private static Instant earlier(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    /** Adds up exact values; money is only rounded at the end. */
    private static final class Sum {

        private Duration planned = Duration.ZERO;
        private Duration unplanned = Duration.ZERO;
        private int events;
        private BigDecimal cost = BigDecimal.ZERO;

        void add(boolean isPlanned, Duration duration, BigDecimal perHour) {
            events++;
            if (isPlanned) {
                planned = planned.plus(duration);
            } else {
                unplanned = unplanned.plus(duration);
                cost = cost.add(Figures.cost(duration, perHour));
            }
        }

        Figures figures() {
            return new Figures(planned, unplanned, events, cost.setScale(2, RoundingMode.HALF_UP));
        }
    }
}
