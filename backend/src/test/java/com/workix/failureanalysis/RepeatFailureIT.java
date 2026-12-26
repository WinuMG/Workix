package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repeat-failure detection (US-10.1, sub-task 10.1.2): the limit, the time window, the kind of failure, and no second
 * alert while an investigation is open. The organization uses the defaults: 3 failures within 30 days.
 */
class RepeatFailureIT extends InvestigationApiTest {

    long alerts() {
        return jdbc.queryForObject("select count(*) from repeat_failure_alert where organization_id = ?", Long.class,
                organization);
    }

    long investigations() {
        return jdbc.queryForObject("select count(*) from investigation where organization_id = ?", Long.class,
                organization);
    }

    String minor(String category, String failedAt) throws Exception {
        return report(press, category, 2, failedAt);
    }

    @Test
    void theThirdFailureOfAKindWithinTheWindowOpensAnInvestigation() throws Exception {
        String first = minor("HYDRAULIC", "2026-10-10T08:00:00Z");
        String second = minor("HYDRAULIC", "2026-10-25T08:00:00Z");
        assertThat(alerts()).isZero();
        assertThat(JsonPath.<Object>read(readReport(second), "$.investigationRef")).isNull();

        String third = minor("HYDRAULIC", "2026-11-02T07:00:00Z");

        assertThat(alerts()).isOne();
        String investigation = investigationOf(third);
        call(manager, get(INVESTIGATIONS + "/" + investigation), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trigger").value("REPEAT_FAILURE"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.alert.failureCount").value(3))
                .andExpect(jsonPath("$.alert.threshold").value(3))
                .andExpect(jsonPath("$.alert.windowDays").value(30))
                .andExpect(jsonPath("$.reports.length()").value(3))
                // 14 days after the failure that reached the limit.
                .andExpect(jsonPath("$.dueDate").value("2026-11-16"));
        // Every counted failure waits for the investigation.
        assertThat(investigationOf(first)).isEqualTo(investigation);
        assertThat(JsonPath.<String>read(readReport(first), "$.investigation")).isEqualTo("OPEN");
    }

    @Test
    void failuresOutsideTheWindowDoNotCount() throws Exception {
        // The window is the last 30 days: from 2026-10-03 08:00 UTC; this failure is just before it.
        minor("HYDRAULIC", "2026-10-03T07:59:00Z");
        minor("HYDRAULIC", "2026-10-20T08:00:00Z");
        minor("HYDRAULIC", "2026-11-02T07:00:00Z");
        assertThat(alerts()).isZero();

        // A failure reported late, exactly at the start of the window, counts.
        minor("HYDRAULIC", "2026-10-03T08:00:00Z");
        assertThat(alerts()).isOne();
    }

    @Test
    void otherCategoriesAndOtherEquipmentAreCountedSeparately() throws Exception {
        String lathe = equipment();
        minor("HYDRAULIC", "2026-10-20T08:00:00Z");
        minor("ELECTRICAL", "2026-10-25T08:00:00Z");
        report(lathe, "HYDRAULIC", 2, "2026-10-28T08:00:00Z");
        minor("HYDRAULIC", "2026-11-02T07:00:00Z");

        assertThat(alerts()).isZero();
        assertThat(investigations()).isZero();
    }

    @Test
    void noSecondAlertWhileTheInvestigationIsOpen() throws Exception {
        minor("HYDRAULIC", "2026-10-20T08:00:00Z");
        minor("HYDRAULIC", "2026-10-25T08:00:00Z");
        String third = minor("HYDRAULIC", "2026-11-01T08:00:00Z");
        String investigation = investigationOf(third);

        String fourth = minor("HYDRAULIC", "2026-11-02T07:00:00Z");

        assertThat(alerts()).isOne();
        assertThat(investigations()).isOne();
        // The new failure joins the open investigation instead.
        assertThat(investigationOf(fourth)).isEqualTo(investigation);
        call(manager, get(INVESTIGATIONS + "/" + investigation), null)
                .andExpect(jsonPath("$.reports.length()").value(4));
    }

    @Test
    void aFailureAfterTheInvestigationIsCompleteRaisesANewAlert() throws Exception {
        minor("HYDRAULIC", "2026-10-20T08:00:00Z");
        minor("HYDRAULIC", "2026-10-25T08:00:00Z");
        String investigation = investigationOf(minor("HYDRAULIC", "2026-11-01T08:00:00Z"));
        completeFully(investigation);

        String again = minor("HYDRAULIC", "2026-11-02T07:00:00Z");

        assertThat(alerts()).isEqualTo(2);
        String second = investigationOf(again);
        assertThat(second).isNotEqualTo(investigation);
        // Failures covered by the completed investigation stay with it.
        call(manager, get(INVESTIGATIONS + "/" + second), null)
                .andExpect(jsonPath("$.alert.failureCount").value(4))
                .andExpect(jsonPath("$.reports.length()").value(1));
    }

    @Test
    void aSeriousFailureOpensAnInvestigationWithoutAnyRepeat() throws Exception {
        String report = seriousReport();

        call(manager, get(INVESTIGATIONS + "/" + investigationOf(report)), null)
                .andExpect(jsonPath("$.trigger").value("SEVERITY"))
                .andExpect(jsonPath("$.alert").doesNotExist());
        assertThat(alerts()).isZero();
    }
}
