package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Failure investigations from start to finish (US-10.2, sub-task 10.2.4, and US-10.3, sub-task 10.3.3): opened
 * automatically or by hand, assigned with a due date, worked with findings and a 5 Whys chain, completed; the failure
 * report cannot close until then. Also who may see and do what, and overdue investigations.
 */
class InvestigationIT extends InvestigationApiTest {

    @Nested
    class Lifecycle {

        @Test
        void aSeriousBreakdownOpensAnInvestigationThatIsAssignedAndWorked() throws Exception {
            String report = seriousReport();
            String id = investigationOf(report);
            call(manager, get(INVESTIGATIONS + "/" + id), null)
                    .andExpect(jsonPath("$.numberLabel").value("INV-000001"))
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.trigger").value("SEVERITY"))
                    .andExpect(jsonPath("$.category").value("HYDRAULIC"))
                    .andExpect(jsonPath("$.investigator").doesNotExist())
                    .andExpect(jsonPath("$.dueDate").value("2026-11-16"))
                    .andExpect(jsonPath("$.reports[0].id").value(report));

            assign(id, raviAccount, NEXT_WEEK)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.investigator.id").value(raviAccount.getId().toString()))
                    .andExpect(jsonPath("$.dueDate").value(NEXT_WEEK));
            call(ravi, post(INVESTIGATIONS + "/" + id + "/findings"), "{\"text\":\"Oil on the seal housing\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.findings[0].text").value("Oil on the seal housing"))
                    .andExpect(jsonPath("$.findings[0].author.id").value(raviAccount.getId().toString()));
        }

        @Test
        void theReportCannotCloseUntilTheInvestigationIsComplete() throws Exception {
            String report = seriousReport();
            String id = investigationOf(report);
            closeWorkOrderOf(report);
            awaitReportStatus(report, "RESOLVED");

            completeFully(id);

            call(manager, get(FAILURES + "/" + report), null)
                    .andExpect(jsonPath("$.status").value("CLOSED"))
                    .andExpect(jsonPath("$.investigation").value("COMPLETE"))
                    .andExpect(jsonPath("$.investigationRef.status").value("COMPLETED"));

            // Reopened: the report waits again.
            call(manager, post(INVESTIGATIONS + "/" + id + "/reopen"),
                    "{\"reason\":\"Leaking again\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andExpect(jsonPath("$.reopenedCount").value(1));
            call(manager, get(FAILURES + "/" + report), null)
                    .andExpect(jsonPath("$.status").value("RESOLVED"))
                    .andExpect(jsonPath("$.investigation").value("OPEN"));
        }

        @Test
        void anyInvestigationKeepsItsReportOpenNotOnlyARequiredOne() throws Exception {
            String report = report(press, "ELECTRICAL", 2, "2026-11-02T07:00:00Z");
            String id = JsonPath.read(body(call(manager, post(INVESTIGATIONS),
                    "{\"failureReportId\":\"%s\",\"investigatorId\":\"%s\",\"dueDate\":\"%s\"}"
                            .formatted(report, raviAccount.getId(), NEXT_WEEK))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.trigger").value("MANUAL"))
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))), "$.id");
            closeWorkOrderOf(report);
            awaitReportStatus(report, "RESOLVED");

            call(manager, post(INVESTIGATIONS), "{\"failureReportId\":\"%s\"}".formatted(report))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ALREADY_INVESTIGATED"));

            // Cancelling an investigation opened by mistake lets the report close.
            call(manager, post(INVESTIGATIONS + "/" + id + "/cancel"),
                    "{\"reason\":\"Opened on the wrong report\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
            assertThat(JsonPath.<String>read(readReport(report), "$.status")).isEqualTo("CLOSED");
        }

        @Test
        void requiredInvestigationsCannotBeCancelled() throws Exception {
            String id = investigationOf(seriousReport());
            call(manager, post(INVESTIGATIONS + "/" + id + "/cancel"),
                    "{\"reason\":\"Too much work\",\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVESTIGATION_REQUIRED"));
        }

        @Test
        void correctingTheRatingsBelowTheThresholdWithdrawsTheInvestigation() throws Exception {
            String report = seriousReport();
            String id = investigationOf(report);
            call(manager, put(FAILURES + "/" + report + "/assessment"),
                    "{\"severity\":2,\"productionImpact\":2,\"safetyRisk\":1,\"version\":%s}"
                            .formatted(JsonPath.read(readReport(report), "$.version").toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.investigation").value("NOT_REQUIRED"))
                    .andExpect(jsonPath("$.investigationRef").doesNotExist());
            call(manager, get(INVESTIGATIONS + "/" + id), null)
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.cancellationReason").value(containsString("no longer require")));
        }

        @Test
        void completingNeedsARootCauseAndDoneActions() throws Exception {
            String id = investigationOf(seriousReport());

            complete(manager, id)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVESTIGATION_INCOMPLETE"))
                    .andExpect(jsonPath("$.detail").value(containsString("root cause")));
            saveWhys(manager, id, 0, "Worn seal").andExpect(status().isOk());
            complete(manager, id).andExpect(jsonPath("$.detail").value(containsString("at least one")));
            String action = action(manager, id, raviAccount);
            complete(manager, id).andExpect(jsonPath("$.detail").value(containsString("must be done")));
            actOnAction(ravi, action, "done", "").andExpect(status().isOk());

            complete(ravi, id).andExpect(status().isForbidden());
            complete(manager, id)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.rootCauseCategory").value("MACHINE"))
                    // Taken from the root cause step.
                    .andExpect(jsonPath("$.rootCauseSummary").value("Worn seal"));
            call(manager, post(INVESTIGATIONS + "/" + id + "/findings"), "{\"text\":\"Late\"}")
                    .andExpect(status().isConflict());
        }
    }

    @Nested
    class Assignment {

        @Test
        void investigatorsCanSeeFailureAnalysisAndDueDatesAreNotInThePast() throws Exception {
            String id = investigationOf(seriousReport());

            assign(id, supervisorAccount, NEXT_WEEK)
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("UNKNOWN_INVESTIGATOR"));
            assign(id, raviAccount, "2026-11-01")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("DUE_DATE_IN_PAST"));
            call(ravi, put(INVESTIGATIONS + "/" + id + "/assignment"), """
                    {"investigatorId":"%s","dueDate":"%s","version":%d}"""
                    .formatted(raviAccount.getId(), NEXT_WEEK, version(id)))
                    .andExpect(status().isForbidden());

            assertThat(JsonPath.<List<String>>read(body(call(manager,
                    get(INVESTIGATIONS + "/investigators"), null)), "$[*].id"))
                    .contains(raviAccount.getId().toString(), managerAccount.getId().toString())
                    .doesNotContain(supervisorAccount.getId().toString());
        }

        @Test
        void twoChangesAtTheSameVersionCannotBothWin() throws Exception {
            String id = investigationOf(seriousReport());
            long seen = version(id);
            assign(id, raviAccount, NEXT_WEEK).andExpect(status().isOk());

            call(manager, put(INVESTIGATIONS + "/" + id + "/assignment"), """
                    {"investigatorId":"%s","dueDate":"%s","version":%d}"""
                    .formatted(nimalAccount.getId(), NEXT_WEEK, seen))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        }
    }

    @Nested
    class Access {

        @Test
        void techniciansSeeOnlyTheInvestigationsTheyWorkOn() throws Exception {
            String mine = investigationOf(seriousReport());
            String other = investigationOf(report(equipment(), "THERMAL", 5, "2026-11-02T07:00:00Z"));
            assign(mine, raviAccount, NEXT_WEEK).andExpect(status().isOk());

            assertThat(listedIds(ravi, "")).containsExactly(mine);
            call(ravi, get(INVESTIGATIONS + "/" + other), null).andExpect(status().isNotFound());
            call(nimal, get(INVESTIGATIONS + "/" + mine), null).andExpect(status().isNotFound());
            // Factory managers see every investigation, read only.
            assertThat(listedIds(factoryManager, "")).containsExactlyInAnyOrder(mine, other);
            call(factoryManager, post(INVESTIGATIONS + "/" + mine + "/findings"), "{\"text\":\"Hi\"}")
                    .andExpect(status().isForbidden());
            call(supervisor, get(INVESTIGATIONS), null).andExpect(status().isForbidden());
        }

        @Test
        void anActionOwnerSeesItsInvestigation() throws Exception {
            String id = investigationOf(seriousReport());
            action(manager, id, nimalAccount);

            call(nimal, get(INVESTIGATIONS + "/" + id), null).andExpect(status().isOk());
            // Owning an action does not make Nimal the investigator.
            call(nimal, post(INVESTIGATIONS + "/" + id + "/findings"), "{\"text\":\"Hi\"}")
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    class Overdue {

        @Test
        void investigationsPastTheirDueDateAreOverdue() throws Exception {
            String late = investigationOf(seriousReport());
            String onTime = investigationOf(report(equipment(), "THERMAL", 5, "2026-11-02T07:00:00Z"));
            assign(onTime, raviAccount, "2026-11-30").andExpect(status().isOk());

            // Due 2026-11-16; on the 17th it is overdue.
            advance(Duration.ofDays(15));

            assertThat(listedIds(manager, "?overdue=true")).containsExactly(late);
            call(manager, get(INVESTIGATIONS + "/" + late), null).andExpect(jsonPath("$.overdue").value(true));
            call(manager, get(INVESTIGATIONS + "/summary"), null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.active").value(2))
                    .andExpect(jsonPath("$.overdue").value(1))
                    .andExpect(jsonPath("$.dueThisWeek").value(0));

            completeFully(late);
            call(manager, get(INVESTIGATIONS + "/summary"), null).andExpect(jsonPath("$.overdue").value(0));
        }
    }

    @Nested
    class FiveWhys {

        @Test
        void theChainKeepsItsOrderAndOneRootCause() throws Exception {
            String id = investigationOf(seriousReport());
            assign(id, raviAccount, NEXT_WEEK).andExpect(status().isOk());

            saveWhys(ravi, id, 2, "Pump stopped", "Overheated", "Cooling fan failed", "Fan bearing dry")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.whys.length()").value(4))
                    .andExpect(jsonPath("$.whys[0].position").value(1))
                    .andExpect(jsonPath("$.whys[0].answer").value("Pump stopped"))
                    .andExpect(jsonPath("$.whys[3].answer").value("Fan bearing dry"))
                    .andExpect(jsonPath("$.whys[2].rootCause").value(true))
                    .andExpect(jsonPath("$.whys[?(@.rootCause == true)].position", contains(3)));

            // Saving again replaces the chain and can move the root cause.
            saveWhys(ravi, id, 0, "No lubrication plan")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.whys.length()").value(1))
                    .andExpect(jsonPath("$.whys[0].rootCause").value(true));
            // A draft without a root cause is fine.
            saveWhys(ravi, id, null, "Pump stopped", "Overheated").andExpect(status().isOk())
                    .andExpect(jsonPath("$.whys[?(@.rootCause == true)]", hasSize(0)));
        }

        @Test
        void invalidChainsAreRejected() throws Exception {
            String id = investigationOf(seriousReport());

            saveWhys(manager, id, 3, "One", "Two")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_WHYS"));
            saveWhys(manager, id, null, "1", "2", "3", "4", "5", "6", "7", "8")
                    .andExpect(status().isBadRequest());
            saveWhys(manager, id, 1, "Only one")
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_WHYS"));
            call(manager, put(INVESTIGATIONS + "/" + id + "/whys"),
                    "{\"steps\":[{\"question\":\"Why?\",\"answer\":\" \"}],\"version\":%d}".formatted(version(id)))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void onlyTheInvestigatorOrAManagerWritesItAndNotAfterCompletion() throws Exception {
            String id = investigationOf(seriousReport());
            assign(id, raviAccount, NEXT_WEEK).andExpect(status().isOk());

            saveWhys(nimal, id, 0, "Guess").andExpect(status().isNotFound());
            completeFully(id);
            saveWhys(ravi, id, 0, "Too late").andExpect(status().isConflict());
        }
    }
}
