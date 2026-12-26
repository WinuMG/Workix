package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.failureanalysis.internal.service.EffectivenessService;
import com.workix.shared.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The effectiveness check from start to finish (US-10.6, sub-task 10.6.2): it passes when no similar failure happens in
 * the verification window; a recurrence reopens the investigation and links the new failure. Every investigation here
 * is completed at the test clock's start, 2026-11-02 08:00 UTC, so day 30 is 2026-12-02 and day 90 is 2027-01-31.
 */
class EffectivenessIT extends InvestigationApiTest {

    @Autowired
    EffectivenessService effectiveness;

    /** What the scheduled job does for this organization. */
    int check() {
        return TenantContext.callAs(organization, effectiveness::checkDue);
    }

    ResultActions effectivenessOf(String investigation) throws Exception {
        return call(manager, get(INVESTIGATIONS + "/" + investigation + "/effectiveness"), null)
                .andExpect(status().isOk());
    }

    /** A completed investigation of a hydraulic failure on the press. */
    String completedInvestigation() throws Exception {
        String investigation = investigationOf(seriousReport());
        completeFully(investigation);
        return investigation;
    }

    /** Not serious enough to open an investigation of its own. */
    String minorFailure(String failedAt) throws Exception {
        return report(press, "HYDRAULIC", 2, failedAt);
    }

    String statusOf(String investigation) throws Exception {
        return JsonPath.read(read(investigation), "$.status");
    }

    @Test
    void itPassesWhenNoSimilarFailureHappensInTheWindow() throws Exception {
        String investigation = completedInvestigation();
        effectivenessOf(investigation)
                .andExpect(jsonPath("$.state").value("WATCHING"))
                .andExpect(jsonPath("$.checkFrom").value("2026-12-02"))
                .andExpect(jsonPath("$.checkUntil").value("2027-01-31"))
                .andExpect(jsonPath("$.checks").isEmpty());

        // Day 30 and day 90: still watching.
        advance(Duration.ofDays(30));
        assertThat(check()).isZero();
        advance(Duration.ofDays(60));
        assertThat(check()).isZero();
        effectivenessOf(investigation).andExpect(jsonPath("$.state").value("WATCHING"));

        advance(Duration.ofDays(1));
        assertThat(check()).isOne();

        effectivenessOf(investigation)
                .andExpect(jsonPath("$.state").value("PASSED"))
                .andExpect(jsonPath("$.checks.length()").value(1))
                .andExpect(jsonPath("$.checks[0].outcome").value("EFFECTIVE"))
                .andExpect(jsonPath("$.checks[0].completedAt").value("2026-11-02T08:00:00Z"))
                .andExpect(jsonPath("$.checks[0].checkedAt").value("2027-02-01T08:00:00Z"))
                .andExpect(jsonPath("$.checks[0].failure").doesNotExist());
        assertThat(statusOf(investigation)).isEqualTo("COMPLETED");
        // Each completion is checked once.
        assertThat(check()).isZero();
    }

    @Test
    void aRecurrenceReopensTheInvestigationAndLinksTheNewFailure() throws Exception {
        String original = seriousReport();
        String investigation = investigationOf(original);
        closeWorkOrderOf(original);
        awaitReportStatus(original, "RESOLVED");
        completeFully(investigation);
        assertThat(JsonPath.<String>read(readReport(original), "$.status")).isEqualTo("CLOSED");

        advance(Duration.ofDays(10));
        String again = minorFailure("2026-11-12T07:00:00Z");
        assertThat(JsonPath.<Object>read(readReport(again), "$.investigationRef")).isNull();
        // The check starts on day 30.
        advance(Duration.ofDays(19));
        assertThat(check()).isZero();
        assertThat(statusOf(investigation)).isEqualTo("COMPLETED");

        advance(Duration.ofDays(1));
        assertThat(check()).isOne();

        call(manager, get(INVESTIGATIONS + "/" + investigation), null)
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.reopenedCount").value(1))
                .andExpect(jsonPath("$.completedAt").doesNotExist())
                // Two weeks from today; the old due date was long past.
                .andExpect(jsonPath("$.dueDate").value("2026-12-16"))
                .andExpect(jsonPath("$.overdue").value(false))
                .andExpect(jsonPath("$.reports[*].id").value(contains(original, again)));
        effectivenessOf(investigation)
                .andExpect(jsonPath("$.state").value("NOT_COMPLETED"))
                .andExpect(jsonPath("$.checks[0].outcome").value("RECURRED"))
                .andExpect(jsonPath("$.checks[0].failure.id").value(again))
                .andExpect(jsonPath("$.checks[0].failure.numberLabel").value("FR-000002"));
        // Both failures wait for the investigation again.
        assertThat(investigationOf(again)).isEqualTo(investigation);
        assertThat(JsonPath.<String>read(readReport(original), "$.status")).isEqualTo("RESOLVED");
        // The system did it: the audit trail names no user.
        assertThat(jdbc.queryForList("""
                select action || ' ' || coalesce(actor_id::text, 'system') from audit_log
                where organization_id = ? and entity_type = 'INVESTIGATION' order by action""", String.class,
                organization)).containsExactly("EFFECTIVENESS_CHECKED system", "INVESTIGATION_REOPENED system");
    }

    @Test
    void theLastDayOfTheWindowCounts() throws Exception {
        String investigation = completedInvestigation();
        advance(Duration.ofDays(91));
        String lastDay = minorFailure("2027-01-31T23:30:00Z");

        assertThat(check()).isOne();
        effectivenessOf(investigation).andExpect(jsonPath("$.checks[0].failure.id").value(lastDay));
    }

    @Test
    void failuresAfterTheWindowBeforeTheCompletionOrOfAnotherKindDoNotCount() throws Exception {
        String investigation = completedInvestigation();
        advance(Duration.ofDays(91));
        minorFailure("2027-02-01T00:00:00Z");
        // Reported late: it happened before the investigation was completed.
        minorFailure("2026-11-02T07:50:00Z");
        report(press, "ELECTRICAL", 2, "2026-12-10T08:00:00Z");
        report(equipment(), "HYDRAULIC", 2, "2026-12-10T08:00:00Z");

        assertThat(check()).isOne();

        effectivenessOf(investigation).andExpect(jsonPath("$.state").value("PASSED"));
    }

    @Test
    void aRecurrenceUnderAnotherInvestigationIsLinkedButStaysThere() throws Exception {
        String investigation = completedInvestigation();
        advance(Duration.ofDays(20));
        // Serious: it opened an investigation of its own.
        String again = report(press, "HYDRAULIC", 4, "2026-11-22T07:00:00Z");
        String other = investigationOf(again);
        assertThat(other).isNotEqualTo(investigation);

        advance(Duration.ofDays(10));
        assertThat(check()).isOne();

        assertThat(statusOf(investigation)).isEqualTo("IN_PROGRESS");
        effectivenessOf(investigation).andExpect(jsonPath("$.checks[0].failure.id").value(again));
        assertThat(investigationOf(again)).isEqualTo(other);
    }

    @Test
    void anInvestigationCompletedAgainIsCheckedAgain() throws Exception {
        String investigation = completedInvestigation();
        advance(Duration.ofDays(30));
        minorFailure("2026-12-01T08:00:00Z");
        assertThat(check()).isOne();
        // Open again: nothing to check until it is complete.
        assertThat(check()).isZero();

        complete(manager, investigation).andExpect(status().isOk());
        effectivenessOf(investigation)
                .andExpect(jsonPath("$.state").value("WATCHING"))
                .andExpect(jsonPath("$.checkUntil").value("2027-03-02"))
                .andExpect(jsonPath("$.checks.length()").value(1));
        advance(Duration.ofDays(91));
        assertThat(check()).isOne();

        effectivenessOf(investigation)
                .andExpect(jsonPath("$.state").value("PASSED"))
                .andExpect(jsonPath("$.checks[*].outcome").value(contains("EFFECTIVE", "RECURRED")));
    }

    @Test
    void onlyPeopleWhoSeeTheInvestigationSeeItsCheck() throws Exception {
        String investigation = completedInvestigation();
        call(factoryManager, get(INVESTIGATIONS + "/" + investigation + "/effectiveness"), null)
                .andExpect(status().isOk());
        call(ravi, get(INVESTIGATIONS + "/" + investigation + "/effectiveness"), null)
                .andExpect(status().isNotFound());
        call(manager, get(INVESTIGATIONS + "/" + UUID.randomUUID() + "/effectiveness"), null)
                .andExpect(status().isNotFound());
    }

    @Test
    void theDatabaseKeepsOneResultPerCompletionAndAFailureForEveryRecurrence() throws Exception {
        UUID investigation = UUID.fromString(completedInvestigation());
        String insert = """
                insert into investigation_effectiveness_check (id, created_at, organization_id, investigation_id, round,
                                                               completed_at, outcome)
                values (gen_random_uuid(), now(), ?, ?, 0, now(), ?)""";
        assertThatThrownBy(() -> jdbc.update(insert, organization, investigation, "RECURRED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_investigation_effectiveness_check_failure");
        jdbc.update(insert, organization, investigation, "EFFECTIVE");
        assertThatThrownBy(() -> jdbc.update(insert, organization, investigation, "EFFECTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_investigation_effectiveness_check_organization_round");
    }
}
