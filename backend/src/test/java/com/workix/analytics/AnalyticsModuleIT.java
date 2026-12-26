package com.workix.analytics;

import com.workix.failureanalysis.CapaRecords;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Module test of the exports made in the background (US-12.4): analytics makes the file when it receives its own
 * request and announces the outcome. Analytics reads from nearly every module, so those start as well instead of being
 * mocked one by one; only the records of the exported report are a mock, to make a report fail. The reports themselves
 * are in {@code ReportsIT}.
 */
@WorkixModuleTest(mode = BootstrapMode.ALL_DEPENDENCIES)
class AnalyticsModuleIT {

    @MockitoBean
    CapaRecords actions;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID manager;
    UUID export;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        manager = UUID.randomUUID();
        export = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'not-a-hash', 'Test User')""", manager, organization,
                manager + "@example.com");
        jdbc.update("""
                insert into report_export (id, created_at, updated_at, organization_id, requested_by, requested_at,
                    report_type, format, summary)
                values (?, now(), now(), ?, ?, now(), 'CAPA_STATUS', 'CSV', 'all due dates')""", export, organization,
                manager);
        given(actions.find(any())).willReturn(List.of());
    }

    ReportExportRequested requested() {
        return new ReportExportRequested(UUID.randomUUID(), organization, export, "CAPA status", "CSV", manager);
    }

    Map<String, Object> stored() {
        return jdbc.queryForMap("select status, row_count, file_name from report_export where id = ?", export);
    }

    @Test
    void makesTheFileAndAnnouncesIt(Scenario scenario) {
        scenario.publish(requested())
                .andWaitForEventOfType(ReportExportFinished.class)
                .matching(event -> event.exportId().equals(export))
                .toArriveAndVerify(event -> {
                    assertThat(event.ready()).isTrue();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.requestedBy()).isEqualTo(manager);
                    assertThat(event.report()).isEqualTo("CAPA status");
                    assertThat(event.summary()).isEqualTo("all due dates");
                });
        assertThat(stored()).containsEntry("status", "READY").containsEntry("row_count", 0L);
    }

    /** The user hears about it; the request is not tried again and again. */
    @Test
    void aReportThatCannotBeMadeIsAnnouncedToo(Scenario scenario) {
        given(actions.find(any())).willThrow(new IllegalStateException("broken"));

        scenario.publish(requested())
                .andWaitForEventOfType(ReportExportFinished.class)
                .matching(event -> event.exportId().equals(export))
                .toArriveAndVerify(event -> assertThat(event.ready()).isFalse());
        assertThat(stored()).containsEntry("status", "FAILED").containsEntry("file_name", null);
        assertThat(jdbc.queryForObject("select count(*) from report_export_chunk where export_id = ?", Long.class,
                export)).isZero();
    }

    @Test
    void aRequestDeliveredTwiceMakesOneFile(Scenario scenario) {
        ReportExportRequested request = requested();
        scenario.publish(request).andWaitForStateChange(() -> stored().get("status"), "READY"::equals);
        scenario.publish(request).andWaitForStateChange(() -> jdbc.queryForObject("""
                        select count(*) from event_publication
                        where serialized_event like ? and completion_date is not null""", Long.class,
                "%" + request.eventId() + "%"), count -> count >= 2);

        verify(actions, times(1)).find(any());
    }
}
