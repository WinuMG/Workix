package com.workix.analytics.internal.reports;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.reports.ReportType.Filter;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.inventory.StockMovements;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Checks what someone wants a report about, before any of it is made: a filter the report ignores would give a file
 * that looks limited but is not, so it is refused.
 */
@Component
class ReportRequests {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final int LONGEST_SUMMARY = 500;

    private final ReliabilityService periods;
    private final EquipmentCatalog equipment;
    private final OrganizationStructure structure;
    private final StockMovements movements;

    ReportRequests(ReliabilityService periods, EquipmentCatalog equipment, OrganizationStructure structure,
            StockMovements movements) {
        this.periods = periods;
        this.equipment = equipment;
        this.structure = structure;
        this.movements = movements;
    }

    /**
     * @throws BusinessRuleException {@code REPORT_FILTER_NOT_SUPPORTED} or {@code INVALID_PERIOD}
     * @throws NotFoundException     when the equipment, department or part is not the organization's
     */
    ReportRequest check(ReportType type, ReportParameters asked) {
        requireSupported(type, Filter.EQUIPMENT, asked.equipmentId(), "equipment");
        requireSupported(type, Filter.DEPARTMENT, asked.departmentId(), "department");
        requireSupported(type, Filter.PART, asked.partId(), "spare part");
        requireSupported(type, Filter.STATUS, asked.status(), "status");

        List<String> summary = new ArrayList<>();
        ReportParameters parameters = asked;
        if (type == ReportType.CAPA_STATUS) {
            summary.add(dueDates(asked.from(), asked.to()));
        } else {
            ReportingPeriod period = periods.period(asked.from(), asked.to());
            // The days are fixed now: made later, in the background, the report is still about the same ones.
            parameters = asked.during(period.from(), period.to());
            summary.add(DAY.format(period.from()) + " to " + DAY.format(period.to()));
        }
        if (asked.equipmentId() != null) {
            EquipmentSummary machine = equipment.find(asked.equipmentId())
                    .orElseThrow(() -> NotFoundException.of("Equipment", asked.equipmentId()));
            summary.add(machine.assetCode() + " " + machine.name());
        }
        if (asked.departmentId() != null) {
            DepartmentView department = structure.findDepartment(asked.departmentId())
                    .orElseThrow(() -> NotFoundException.of("Department", asked.departmentId()));
            summary.add("department " + department.name());
        }
        if (asked.partId() != null) {
            summary.add(movements.partLabel(asked.partId())
                    .orElseThrow(() -> NotFoundException.of("Spare part", asked.partId())));
        }
        if (asked.status() != null) {
            summary.add("status " + CellText.words(asked.status()));
        }
        String text = String.join(", ", summary);
        return new ReportRequest(type, parameters,
                text.length() <= LONGEST_SUMMARY ? text : text.substring(0, LONGEST_SUMMARY));
    }

    private static void requireSupported(ReportType type, Filter filter, Object value, String name) {
        if (value != null && !type.supports(filter)) {
            throw new BusinessRuleException(AnalyticsErrorCode.REPORT_FILTER_NOT_SUPPORTED,
                    "The report \"" + type.title() + "\" cannot be limited to a " + name + ".");
        }
    }

    private static String dueDates(LocalDate from, LocalDate to) {
        if (from != null && to != null) {
            if (to.isBefore(from)) {
                throw new BusinessRuleException(AnalyticsErrorCode.INVALID_PERIOD,
                        "The period ends before it starts.");
            }
            return "due " + DAY.format(from) + " to " + DAY.format(to);
        }
        if (from != null) {
            return "due from " + DAY.format(from);
        }
        return to != null ? "due until " + DAY.format(to) : "all due dates";
    }
}
