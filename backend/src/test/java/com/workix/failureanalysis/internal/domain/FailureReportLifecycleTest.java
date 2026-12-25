package com.workix.failureanalysis.internal.domain;

import com.workix.failureanalysis.FailureCategory;
import com.workix.failureanalysis.FailureReportStatus;
import com.workix.failureanalysis.internal.domain.FailureReport.Ratings;
import com.workix.workorder.WorkOrderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** How a failure report's status follows its work order (US-06.3, FR-05). */
class FailureReportLifecycleTest {

    static final Instant FAILED_AT = Instant.parse("2026-11-02T07:45:00Z");

    static FailureReport report(int severity, int safetyRisk) {
        return new FailureReport(1, UUID.randomUUID(), null, FAILED_AT, "Loud knocking", true,
                FailureCategory.MECHANICAL, new Ratings(severity, 5, safetyRisk), UUID.randomUUID());
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN, REPORTED",
            "ASSIGNED, REPORTED",
            "IN_PROGRESS, IN_REPAIR",
            "ON_HOLD, IN_REPAIR",
            "COMPLETED, RESOLVED",
            "CLOSED, CLOSED",
            "CANCELLED, REPORTED"})
    void followsTheWorkOrder(WorkOrderStatus order, FailureReportStatus expected) {
        FailureReport report = report(3, 3);

        boolean changed = report.follow(order, InvestigationState.NOT_REQUIRED);

        assertThat(report.getStatus()).isEqualTo(expected);
        assertThat(changed).isEqualTo(expected != FailureReportStatus.REPORTED);
    }

    @ParameterizedTest
    @EnumSource(WorkOrderStatus.class)
    void followingTheSameWorkOrderAgainChangesNothing(WorkOrderStatus order) {
        FailureReport report = report(3, 3);
        report.follow(order, InvestigationState.NOT_REQUIRED);

        assertThat(report.follow(order, InvestigationState.NOT_REQUIRED)).isFalse();
    }

    @Test
    void aRejectedRepairIsInRepairAgain() {
        FailureReport report = report(2, 2);
        report.follow(WorkOrderStatus.COMPLETED, InvestigationState.NOT_REQUIRED);

        assertThat(report.follow(WorkOrderStatus.IN_PROGRESS, InvestigationState.NOT_REQUIRED)).isTrue();
        assertThat(report.getStatus()).isEqualTo(FailureReportStatus.IN_REPAIR);
    }

    @Test
    void aCancelledRepairLeavesTheBreakdownReported() {
        FailureReport report = report(2, 2);
        report.follow(WorkOrderStatus.ON_HOLD, InvestigationState.NOT_REQUIRED);

        assertThat(report.follow(WorkOrderStatus.CANCELLED, InvestigationState.NOT_REQUIRED)).isTrue();
        assertThat(report.getStatus()).isEqualTo(FailureReportStatus.REPORTED);
    }

    @Test
    void anOpenInvestigationKeepsTheReportFromClosing() {
        FailureReport report = report(4, 1);

        report.follow(WorkOrderStatus.CLOSED, InvestigationState.OPEN);
        assertThat(report.getStatus()).isEqualTo(FailureReportStatus.RESOLVED);

        assertThat(report.follow(WorkOrderStatus.CLOSED, InvestigationState.COMPLETE)).isTrue();
        assertThat(report.getStatus()).isEqualTo(FailureReportStatus.CLOSED);
    }

    @Test
    void aCompleteInvestigationDoesNotCloseAReportBeforeItsWorkOrder() {
        FailureReport report = report(5, 5);

        report.follow(WorkOrderStatus.COMPLETED, InvestigationState.COMPLETE);

        assertThat(report.getStatus()).isEqualTo(FailureReportStatus.RESOLVED);
    }

    @ParameterizedTest
    @CsvSource({"3, 3, false", "4, 1, true", "5, 1, true", "1, 4, true", "1, 5, true"})
    void severityOrSafetyRiskOfFourRequiresAnInvestigation(int severity, int safetyRisk, boolean required) {
        assertThat(report(severity, safetyRisk).requiresInvestigation()).isEqualTo(required);
    }

    @Test
    void theCorrectedRatingsDecide() {
        FailureReport report = report(5, 1);

        report.assess(new Ratings(3, 5, 1), UUID.randomUUID(), FAILED_AT);

        assertThat(report.requiresInvestigation()).isFalse();
    }
}
