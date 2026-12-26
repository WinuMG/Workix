package com.workix.analytics.internal.web;

import com.workix.analytics.internal.service.DashboardService;
import com.workix.analytics.internal.service.MaintenanceCostService;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.analytics.internal.web.AnalyticsDtos.AvailabilityReport;
import com.workix.analytics.internal.web.AnalyticsDtos.DashboardResponse;
import com.workix.analytics.internal.web.AnalyticsDtos.DowntimeCostReport;
import com.workix.analytics.internal.web.AnalyticsDtos.MaintenanceCostReport;
import com.workix.analytics.internal.web.AnalyticsDtos.MtbfReport;
import com.workix.analytics.internal.web.AnalyticsDtos.MttrReport;
import com.workix.analytics.internal.web.AnalyticsDtos.WorkOrderCostResponse;
import com.workix.identity.Permission;
import com.workix.identity.RequiresPermission;
import com.workix.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.V1 + "/analytics")
@Tag(name = "Analytics", description = """
        Reliability figures, maintenance cost and the management dashboard (US-12.1, US-12.2). from and to are days \
        in the factory's time zone, both inclusive; without them a report covers the last 30 days. 422 \
        INVALID_PERIOD when the period ends before it starts, has not begun, or is longer than five years.""")
class AnalyticsController {

    private final ReliabilityService reliability;
    private final MaintenanceCostService costs;
    private final DashboardService dashboards;

    AnalyticsController(ReliabilityService reliability, MaintenanceCostService costs, DashboardService dashboards) {
        this.reliability = reliability;
        this.costs = costs;
        this.dashboards = dashboards;
    }

    @GetMapping("/downtime-cost")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Planned and unplanned downtime, what it cost and its trend", description = """
            Events are cut off at the edges of the period; open events count up to now. Cost = unplanned hours x the \
            cost per hour of the equipment, otherwise its department, otherwise the organization.""")
    DowntimeCostReport downtimeCost(@RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(required = false) UUID equipmentId) {
        return DowntimeCostReport.of(report(from, to, equipmentId));
    }

    @GetMapping("/mttr")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Mean time to repair", description = """
            Repair time / repair events. A repair event is a closed unplanned downtime event linked to a breakdown \
            report.""")
    MttrReport mttr(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) UUID equipmentId) {
        return MttrReport.of(report(from, to, equipmentId));
    }

    @GetMapping("/mtbf")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Mean time between failures", description = """
            Operating time / failures, where a failure is a breakdown report with the equipment stopped. Without \
            failures mtbfHours is null and noFailuresInPeriod is true. When the organization calculates operating \
            time from meter readings (US-12.5), equipment whose readings cover the period uses the hour-meter \
            difference; operatingTimeSource says so for each.""")
    MtbfReport mtbf(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) UUID equipmentId) {
        return MtbfReport.of(report(from, to, equipmentId));
    }

    @GetMapping("/availability")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Availability", description = """
            Operating time / (operating time + unplanned downtime) x 100, where operating time = scheduled time - \
            planned downtime - unplanned downtime. Scheduled time follows the organization's working hours. \
            With the meter setting (US-12.5) operating time is the hour-meter difference where readings cover the \
            period.""")
    AvailabilityReport availability(@RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(required = false) UUID equipmentId) {
        return AvailabilityReport.of(report(from, to, equipmentId));
    }

    @GetMapping("/maintenance-cost")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Maintenance cost per equipment", description = """
            Work completed in the period: parts issued at weighted average cost + labor hours x labor rate.""")
    MaintenanceCostReport maintenanceCost(@RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(required = false) UUID equipmentId) {
        return MaintenanceCostReport.of(costs.report(reliability.period(from, to), equipmentId));
    }

    @GetMapping("/maintenance-cost/work-orders/{id}")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "Maintenance cost of one work order", description = "What it cost so far, in any status.")
    WorkOrderCostResponse workOrderCost(@PathVariable UUID id) {
        return WorkOrderCostResponse.of(costs.ofWorkOrder(id));
    }

    @GetMapping("/dashboard")
    @RequiresPermission(Permission.REPORT_VIEW)
    @Operation(summary = "The management dashboard", description = """
            Open work orders, overdue preventive maintenance and low stock are as of now; compliance, downtime, \
            reliability and maintenance cost are about the period. Compliance = preventive orders completed by \
            their due date / preventive orders due x 100.""")
    DashboardResponse dashboard(@RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        return DashboardResponse.of(dashboards.dashboard(reliability.period(from, to)));
    }

    private ReliabilityService.Report report(LocalDate from, LocalDate to, UUID equipmentId) {
        return reliability.report(reliability.period(from, to), equipmentId);
    }
}
