package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Investigations in the history of the equipment that failed (US-04.2, sub-task 04.2.1, and US-10.2). */
class InvestigationHistoryIT extends InvestigationApiTest {

    String investigations(String token, String query) throws Exception {
        return body(call(token, get("/api/v1/equipment/" + press + "/history?kind=INVESTIGATION" + query), null)
                .andExpect(status().isOk()));
    }

    List<String> ids(String token, String query) throws Exception {
        String page = investigations(token, query);
        List<String> ids = JsonPath.read(page, "$.content[*].id");
        if (query.isEmpty()) {
            // The total must not give away investigations that are left out.
            assertThat(JsonPath.<Integer>read(page, "$.totalElements")).isEqualTo(ids.size());
        }
        return ids;
    }

    @Test
    void showsAnInvestigationFromOpenToCompleteAndReopened() throws Exception {
        String id = investigationOf(seriousReport());
        // Another machine's investigation stays out.
        report(equipment(), "HYDRAULIC", 5, "2026-11-02T07:50:00Z");

        String open = investigations(manager, "");
        assertThat(JsonPath.<List<String>>read(open, "$.content[*].id")).containsExactly(id);
        assertThat(JsonPath.<String>read(open, "$.content[0].reference")).isEqualTo("INV-000001");
        assertThat(JsonPath.<String>read(open, "$.content[0].category")).isEqualTo("HYDRAULIC");
        assertThat(JsonPath.<String>read(open, "$.content[0].status")).isEqualTo("OPEN");
        assertThat(JsonPath.<String>read(open, "$.content[0].at")).isEqualTo("2026-11-02T08:00:00Z");
        assertThat(JsonPath.<String>read(open, "$.content[0].until")).isNull();
        assertThat(JsonPath.<String>read(open, "$.content[0].title")).isNull();

        clock.advance(Duration.ofMinutes(5));
        completeFully(id);

        String complete = investigations(manager, "");
        assertThat(JsonPath.<String>read(complete, "$.content[0].status")).isEqualTo("COMPLETED");
        assertThat(JsonPath.<String>read(complete, "$.content[0].title")).isEqualTo("Seal was worn");
        assertThat(JsonPath.<String>read(complete, "$.content[0].at")).isEqualTo("2026-11-02T08:00:00Z");
        assertThat(JsonPath.<String>read(complete, "$.content[0].until")).isEqualTo("2026-11-02T08:05:00Z");

        call(manager, post(INVESTIGATIONS + "/" + id + "/reopen"),
                "{\"reason\":\"Leaking again\",\"version\":%d}".formatted(version(id))).andExpect(status().isOk());

        String reopened = investigations(manager, "");
        assertThat(JsonPath.<String>read(reopened, "$.content[0].status")).isEqualTo("IN_PROGRESS");
        assertThat(JsonPath.<String>read(reopened, "$.content[0].title")).isNull();
        assertThat(JsonPath.<String>read(reopened, "$.content[0].until")).isNull();
    }

    @Test
    void aCancelledInvestigationEndsWhenItWasCancelled() throws Exception {
        String id = JsonPath.read(body(call(manager, post(INVESTIGATIONS), "{\"failureReportId\":\"%s\"}"
                .formatted(report(press, "ELECTRICAL", 2, "2026-11-02T07:00:00Z")))
                .andExpect(status().isCreated())), "$.id");
        clock.advance(Duration.ofMinutes(5));
        call(manager, post(INVESTIGATIONS + "/" + id + "/cancel"),
                "{\"reason\":\"Wrong report\",\"version\":%d}".formatted(version(id))).andExpect(status().isOk());

        call(manager, get("/api/v1/equipment/" + press + "/history?kind=INVESTIGATION"), null)
                .andExpect(jsonPath("$.content[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[0].until").value("2026-11-02T08:05:00Z"));
    }

    @Test
    void techniciansSeeOnlyTheInvestigationsTheyHaveAPartIn() throws Exception {
        String hydraulic = investigationOf(seriousReport());
        clock.advance(Duration.ofMinutes(1));
        String electrical = investigationOf(report(press, "ELECTRICAL", 4, "2026-11-02T07:50:00Z"));
        assign(hydraulic, raviAccount, NEXT_WEEK).andExpect(status().isOk());
        assertThat(ids(nimal, "")).isEmpty();
        action(manager, electrical, nimalAccount);

        assertThat(ids(manager, "")).containsExactly(electrical, hydraulic);
        assertThat(ids(factoryManager, "")).containsExactly(electrical, hydraulic);
        assertThat(ids(ravi, "")).containsExactly(hydraulic);
        assertThat(ids(nimal, "")).containsExactly(electrical);
        assertThat(ids(supervisor, "")).isEmpty();
        // One per page: newest first, each once.
        assertThat(ids(manager, "&size=1")).containsExactly(electrical);
        assertThat(ids(manager, "&size=1&page=1")).containsExactly(hydraulic);
    }
}
