package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Corrective and preventive actions (US-10.4, sub-task 10.4.4): owner and due date, Open, In progress, Done and
 * Verified, who may move them, and an action that did not work reopening its investigation and its failure report.
 */
class CapaIT extends InvestigationApiTest {

    @Test
    void anActionMovesFromOpenToVerified() throws Exception {
        String investigation = investigationOf(seriousReport());
        String action = action(manager, investigation, raviAccount);
        call(manager, get(ACTIONS + "/" + action), null)
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.type").value("CORRECTIVE"))
                .andExpect(jsonPath("$.owner.id").value(raviAccount.getId().toString()))
                .andExpect(jsonPath("$.dueDate").value("2026-12-31"))
                .andExpect(jsonPath("$.investigationNumber").value("INV-000001"));

        // While the work is not done yet, the plan can still change.
        call(manager, put(ACTIONS + "/" + action), """
                {"type":"PREVENTIVE","description":"Check the seal every month","ownerId":"%s",\
                "dueDate":"2026-12-24","version":%s}"""
                .formatted(raviAccount.getId(), JsonPath.read(readAction(action), "$.version").toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PREVENTIVE"))
                .andExpect(jsonPath("$.description").value("Check the seal every month"))
                .andExpect(jsonPath("$.dueDate").value("2026-12-24"));

        actOnAction(ravi, action, "start", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        actOnAction(ravi, action, "done", "\"note\":\"New seal fitted\",").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.doneNote").value("New seal fitted"))
                .andExpect(jsonPath("$.doneBy.id").value(raviAccount.getId().toString()));
        actOnAction(ravi, action, "verify", "\"effective\":true,").andExpect(status().isForbidden());
        actOnAction(manager, action, "verify", "\"effective\":true,\"note\":\"No leaks after a week\",")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.verifiedBy.id").value(managerAccount.getId().toString()));

        actOnAction(manager, action, "start", "").andExpect(status().isConflict());
        call(manager, put(ACTIONS + "/" + action), """
                {"type":"PREVENTIVE","description":"Changed","ownerId":"%s","dueDate":"2026-12-31","version":%s}"""
                .formatted(raviAccount.getId(), JsonPath.read(readAction(action), "$.version").toString()))
                .andExpect(status().isConflict());
    }

    @Test
    void anActionThatDidNotWorkReopensItsInvestigationAndItsReport() throws Exception {
        String report = seriousReport();
        String investigation = investigationOf(report);
        closeWorkOrderOf(report);
        saveWhys(manager, investigation, 0, "Worn seal").andExpect(status().isOk());
        String action = action(manager, investigation, raviAccount);
        actOnAction(ravi, action, "done", "").andExpect(status().isOk());
        complete(manager, investigation).andExpect(status().isOk());
        awaitReportStatus(report, "CLOSED");

        actOnAction(manager, action, "verify", "\"effective\":false,\"note\":\"Leaking again after two days\",")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.ineffectiveCount").value(1))
                .andExpect(jsonPath("$.verificationNote").value("Leaking again after two days"))
                .andExpect(jsonPath("$.doneAt").doesNotExist());

        call(manager, get(INVESTIGATIONS + "/" + investigation), null)
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.reopenedCount").value(1));
        call(manager, get(FAILURES + "/" + report), null)
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.investigation").value("OPEN"));
    }

    @Test
    void onlyTheOwnerOrAManagerWorksAnAction() throws Exception {
        String investigation = investigationOf(seriousReport());
        assign(investigation, raviAccount, NEXT_WEEK).andExpect(status().isOk());
        String action = action(ravi, investigation, nimalAccount);

        // Ravi, the investigator, planned it for Nimal; only Nimal or a manager works it.
        actOnAction(ravi, action, "start", "").andExpect(status().isForbidden());
        actOnAction(nimal, action, "start", "").andExpect(status().isOk());
        // Owners see their actions; other technicians do not.
        assertThat(JsonPath.<List<String>>read(body(call(nimal, get(ACTIONS + "?mine=true"), null)),
                "$.content[*].id")).containsExactly(action);
        call(supervisor, get(ACTIONS + "/" + action), null).andExpect(status().isForbidden());
    }

    @Test
    void ownersMustBeAbleToSeeFailureAnalysisAndDueDatesMustNotBePast() throws Exception {
        String investigation = investigationOf(seriousReport());
        String body = """
                {"investigationId":"%s","type":"PREVENTIVE","description":"Add a lubrication task","ownerId":"%s",\
                "dueDate":"%s"}""";

        call(manager, post(ACTIONS), body.formatted(investigation, supervisorAccount.getId(), NEXT_WEEK))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_INVESTIGATOR"));
        call(manager, post(ACTIONS), body.formatted(investigation, raviAccount.getId(), "2026-11-01"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUE_DATE_IN_PAST"));
        call(nimal, post(ACTIONS), body.formatted(investigation, nimalAccount.getId(), NEXT_WEEK))
                .andExpect(status().isNotFound());
    }

    @Test
    void overdueActionsAreListed() throws Exception {
        String investigation = investigationOf(seriousReport());
        String soon = JsonPath.read(body(call(manager, post(ACTIONS), """
                {"investigationId":"%s","type":"CORRECTIVE","description":"Order seals","dueDate":"%s"}"""
                .formatted(investigation, NEXT_WEEK)).andExpect(status().isCreated())), "$.id");
        action(manager, investigation, raviAccount);

        advance(Duration.ofDays(10));

        assertThat(JsonPath.<List<String>>read(body(call(manager, get(ACTIONS + "?overdue=true"), null)),
                "$.content[*].id")).containsExactly(soon);
        call(manager, get(ACTIONS + "/" + soon), null)
                .andExpect(jsonPath("$.overdue").value(true))
                // No owner given: the manager who planned it owns it.
                .andExpect(jsonPath("$.owner.id").value(managerAccount.getId().toString()));
    }
}
