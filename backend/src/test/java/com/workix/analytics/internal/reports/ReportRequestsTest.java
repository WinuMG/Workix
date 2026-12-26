package com.workix.analytics.internal.reports;

import com.workix.analytics.AnalyticsErrorCode;
import com.workix.analytics.internal.domain.ReportingPeriod;
import com.workix.analytics.internal.service.ReliabilityService;
import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.equipment.EquipmentStatus;
import com.workix.failureanalysis.CapaActionStatus;
import com.workix.inventory.StockMovements;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class ReportRequestsTest {

    static final UUID PRESS = UUID.randomUUID();
    static final UUID PACKAGING = UUID.randomUUID();
    static final UUID BEARING = UUID.randomUUID();
    static final UUID UNKNOWN = UUID.randomUUID();
    static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);
    static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);

    final ReliabilityService periods = mock(ReliabilityService.class);
    final EquipmentCatalog equipment = mock(EquipmentCatalog.class);
    final OrganizationStructure structure = mock(OrganizationStructure.class);
    final StockMovements movements = mock(StockMovements.class);
    final ReportRequests requests = new ReportRequests(periods, equipment, structure, movements);

    @BeforeEach
    void setUp() {
        given(periods.period(any(), any())).willAnswer(call -> ReportingPeriod.of(call.getArgument(0),
                call.getArgument(1), ZoneId.of("Asia/Colombo"), Instant.parse("2026-11-02T08:00:00Z")));
        given(equipment.find(any())).willReturn(Optional.empty());
        given(structure.findDepartment(any())).willReturn(Optional.empty());
        given(movements.partLabel(any())).willReturn(Optional.empty());
        given(equipment.find(PRESS)).willReturn(Optional.of(new EquipmentSummary(PRESS, "PRS-01", "Main press",
                EquipmentStatus.RUNNING, Criticality.HIGH)));
        given(structure.findDepartment(PACKAGING))
                .willReturn(Optional.of(new DepartmentView(PACKAGING, "Packaging", "PKG", null, true)));
        given(movements.partLabel(BEARING)).willReturn(Optional.of("BRG-6204 Ball bearing"));
    }

    static ReportParameters about(LocalDate from, LocalDate to, UUID equipment, UUID department, UUID part,
            CapaActionStatus status) {
        return new ReportParameters(from, to, equipment, department, part, status);
    }

    @Test
    void saysInWordsWhatTheReportIsAbout() {
        assertThat(requests.check(ReportType.DOWNTIME, about(OCT_1, OCT_31, PRESS, PACKAGING, null, null)).summary())
                .isEqualTo("1 Oct 2026 to 31 Oct 2026, PRS-01 Main press, department Packaging");
        assertThat(requests.check(ReportType.INVENTORY_MOVEMENTS, about(OCT_1, OCT_31, null, null, BEARING, null))
                .summary()).isEqualTo("1 Oct 2026 to 31 Oct 2026, BRG-6204 Ball bearing");
    }

    /** Made later in the background, "the last 30 days" are still the days before the request. */
    @Test
    void fillsInThePeriod() {
        ReportParameters checked = requests.check(ReportType.EQUIPMENT_HISTORY,
                about(null, null, null, null, null, null)).parameters();
        assertThat(checked.from()).isEqualTo(LocalDate.of(2026, 10, 4));
        assertThat(checked.to()).isEqualTo(LocalDate.of(2026, 11, 2));
    }

    /** The period of the CAPA report is about due dates: it may be in the future, half open or missing. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", delimiter = '|', textBlock = """
            -          | -          | all due dates, status In progress
            2026-12-01 | -          | due from 1 Dec 2026, status In progress
            -          | 2026-12-31 | due until 31 Dec 2026, status In progress
            2026-12-01 | 2026-12-31 | due 1 Dec 2026 to 31 Dec 2026, status In progress""")
    void capaActionsAreChosenByDueDate(LocalDate from, LocalDate to, String summary) {
        ReportRequest request = requests.check(ReportType.CAPA_STATUS,
                about(from, to, null, null, null, CapaActionStatus.IN_PROGRESS));
        assertThat(request.summary()).isEqualTo(summary);
        assertThat(request.parameters().from()).isEqualTo(from);
        assertThat(request.parameters().to()).isEqualTo(to);
    }

    @Test
    void aFilterTheReportDoesNotHaveIsRefused() {
        assertRefused(ReportType.EQUIPMENT_HISTORY, about(null, null, null, PACKAGING, null, null),
                AnalyticsErrorCode.REPORT_FILTER_NOT_SUPPORTED);
        assertRefused(ReportType.INVENTORY_MOVEMENTS, about(null, null, PRESS, null, null, null),
                AnalyticsErrorCode.REPORT_FILTER_NOT_SUPPORTED);
        assertRefused(ReportType.CAPA_STATUS, about(null, null, null, null, BEARING, null),
                AnalyticsErrorCode.REPORT_FILTER_NOT_SUPPORTED);
        assertRefused(ReportType.MAINTENANCE_PERFORMANCE, about(null, null, null, null, null, CapaActionStatus.OPEN),
                AnalyticsErrorCode.REPORT_FILTER_NOT_SUPPORTED);
    }

    @Test
    void aPeriodCannotEndBeforeItStarts() {
        for (ReportType type : ReportType.values()) {
            assertRefused(type, about(OCT_31, OCT_1, null, null, null, null), AnalyticsErrorCode.INVALID_PERIOD);
        }
    }

    @Test
    void recordsOfAnotherOrganizationAreNotFound() {
        assertNotFound(ReportType.DOWNTIME, about(null, null, UNKNOWN, null, null, null));
        assertNotFound(ReportType.DOWNTIME, about(null, null, null, UNKNOWN, null, null));
        assertNotFound(ReportType.INVENTORY_MOVEMENTS, about(null, null, null, null, UNKNOWN, null));
    }

    void assertRefused(ReportType type, ReportParameters parameters, AnalyticsErrorCode code) {
        assertThatExceptionOfType(BusinessRuleException.class).as(type.slug())
                .isThrownBy(() -> requests.check(type, parameters))
                .satisfies(e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    void assertNotFound(ReportType type, ReportParameters parameters) {
        assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> requests.check(type, parameters));
    }
}
