package com.workix.analytics.internal.downtime;

import com.workix.analytics.internal.downtime.DowntimeReport.Figures;
import com.workix.equipment.EquipmentDowntimeCost;
import com.workix.failureanalysis.FailureCategory;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/analytics/downtime")
@Tag(name = "Downtime analytics", description = "How long equipment was down, why, and what it cost (US-12.6)")
class DowntimeReportController {

    private final DowntimeReportService reports;

    DowntimeReportController(DowntimeReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Report downtime in a period", description = """
            In total and by equipment, department, failure category and month, planned and unplanned apart (FR-09). \
            Events are cut to the period, an event that is still open counts up to now, and days and months are those \
            of the organization's time zone. The cost is unplanned hours times the equipment's cost per hour: its \
            own, else its department's, else the organization default. Departments are the equipment's current ones. \
            Without dates: this month and the 11 before it. At most five years (422 INVALID_PERIOD).""")
    DowntimeReportResponse report(
            @Parameter(description = "First day, included")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Last day, included; today when empty")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID equipmentId) {
        return DowntimeReportResponse.of(reports.report(from, to, departmentId, equipmentId));
    }

    /**
     * @param cost   estimated, in the organization's currency
     * @param events how many downtime events; an event in two months counts in both
     */
    record FiguresResponse(BigDecimal totalHours, BigDecimal plannedHours, BigDecimal unplannedHours, int events,
            BigDecimal cost) {

        static FiguresResponse of(Figures figures) {
            return new FiguresResponse(Figures.hours(figures.total()), Figures.hours(figures.planned()),
                    Figures.hours(figures.unplanned()), figures.events(), figures.cost());
        }
    }

    record EquipmentRow(UUID equipmentId, String assetCode, String name, BigDecimal costPerHour,
            EquipmentDowntimeCost.Source costSource, FiguresResponse figures) {
    }

    /** @param departmentId empty for equipment without a department */
    record DepartmentRow(UUID departmentId, String name, FiguresResponse figures) {
    }

    /** @param category empty for downtime without a breakdown report */
    record CategoryRow(FailureCategory category, FiguresResponse figures) {
    }

    record MonthRow(YearMonth month, FiguresResponse figures) {
    }

    /** @param calculatedAt until when open events were counted */
    record DowntimeReportResponse(LocalDate from, LocalDate to, String timeZone, Instant calculatedAt,
            FiguresResponse total, List<EquipmentRow> byEquipment, List<DepartmentRow> byDepartment,
            List<CategoryRow> byFailureCategory, List<MonthRow> byMonth) {

        static DowntimeReportResponse of(DowntimeReport report) {
            return new DowntimeReportResponse(report.period().from(), report.period().to(),
                    report.period().zone().getId(), report.calculatedAt(), FiguresResponse.of(report.total()),
                    report.byEquipment().stream().map(row -> new EquipmentRow(row.equipmentId(), row.assetCode(),
                            row.name(), row.costPerHour().perHour(), row.costPerHour().source(),
                            FiguresResponse.of(row.figures()))).toList(),
                    report.byDepartment().stream().map(row -> new DepartmentRow(row.departmentId(), row.name(),
                            FiguresResponse.of(row.figures()))).toList(),
                    report.byFailureCategory().stream().map(row -> new CategoryRow(row.category(),
                            FiguresResponse.of(row.figures()))).toList(),
                    report.byMonth().stream().map(row -> new MonthRow(row.month(),
                            FiguresResponse.of(row.figures()))).toList());
        }
    }
}
