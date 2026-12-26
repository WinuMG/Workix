package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fishbone analysis through the API (US-10.5, sub-task 10.5.1): causes under the six headings, confirmed or ruled out,
 * used together with the 5 Whys of the same investigation; and who may see and change them.
 */
class FishboneIT extends InvestigationApiTest {

    static final String CAUSES = "/api/v1/investigation-causes";

    String investigation;

    @BeforeEach
    void openInvestigation() throws Exception {
        investigation = investigationOf(seriousReport());
    }

    ResultActions add(String token, String heading, String description) throws Exception {
        return call(token, post(CAUSES), """
                {"investigationId":"%s","heading":"%s","description":"%s"}"""
                .formatted(investigation, heading, description));
    }

    String cause(String heading, String description) throws Exception {
        return id(add(manager, heading, description).andExpect(status().isCreated()));
    }

    ResultActions review(String token, String cause, String status, String note, long version) throws Exception {
        return call(token, post(CAUSES + "/" + cause + "/review"), """
                {"status":"%s","note":"%s","version":%d}""".formatted(status, note, version));
    }

    ResultActions fishbone(String token) throws Exception {
        return call(token, get(CAUSES + "?size=100&investigationId=" + investigation), null)
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(RootCauseCategory.class)
    void aCauseIsSavedUnderEachOfTheSixHeadings(RootCauseCategory heading) throws Exception {
        add(manager, heading.name(), "Something about it")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.heading").value(heading.name()))
                .andExpect(jsonPath("$.status").value("POSSIBLE"))
                .andExpect(jsonPath("$.reviewedBy").doesNotExist())
                .andExpect(jsonPath("$.createdBy.id").value(managerAccount.getId().toString()));
        // Work on the investigation has begun.
        assertThat(JsonPath.<String>read(read(investigation), "$.status")).isEqualTo("IN_PROGRESS");
    }

    @Test
    void eachCauseIsConfirmedOrRuledOut() throws Exception {
        String worn = cause("MACHINE", "Seal worn");
        String oil = cause("MATERIAL", "Wrong oil");
        cause("ENVIRONMENT", "Too hot");

        review(manager, worn, "CONFIRMED", "Measured 2 mm wear", 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.reviewNote").value("Measured 2 mm wear"))
                .andExpect(jsonPath("$.reviewedBy.id").value(managerAccount.getId().toString()))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty());
        review(manager, oil, "RULED_OUT", "", 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RULED_OUT"));

        String all = body(fishbone(manager));
        assertThat(JsonPath.<List<String>>read(all, "$.content[*].status"))
                .containsExactly("CONFIRMED", "RULED_OUT", "POSSIBLE");
        call(manager, get(CAUSES + "?status=CONFIRMED&investigationId=" + investigation), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(worn));
    }

    @Test
    void aReviewIsTakenBackBeforeTheCauseIsReworded() throws Exception {
        String cause = cause("MACHINE", "Seal worn");
        review(manager, cause, "RULED_OUT", "Looks fine", 0).andExpect(status().isOk());
        String reworded = "{\"heading\":\"METHOD\",\"description\":\"Seal fitted dry\",\"version\":%d}";

        call(manager, put(CAUSES + "/" + cause), reworded.formatted(1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

        review(manager, cause, "POSSIBLE", "", 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewNote").doesNotExist())
                .andExpect(jsonPath("$.reviewedBy").doesNotExist());
        call(manager, put(CAUSES + "/" + cause), reworded.formatted(2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.heading").value("METHOD"))
                .andExpect(jsonPath("$.description").value("Seal fitted dry"));
    }

    @Test
    void theFishboneAndThe5WhysAreUsedTogether() throws Exception {
        assign(investigation, raviAccount, NEXT_WEEK).andExpect(status().isOk());
        String cause = id(add(ravi, "MACHINE", "Seal worn").andExpect(status().isCreated()));
        review(ravi, cause, "CONFIRMED", "", 0).andExpect(status().isOk());

        saveWhys(ravi, investigation, 1, "Seal was worn", "No lubrication plan").andExpect(status().isOk());
        String second = id(add(ravi, "METHOD", "No lubrication plan").andExpect(status().isCreated()));
        review(ravi, second, "CONFIRMED", "", 0).andExpect(status().isOk());

        // Neither replaced the other, and the investigation completes with both.
        String both = read(investigation);
        assertThat(JsonPath.<Integer>read(both, "$.whys.length()")).isEqualTo(2);
        fishbone(ravi).andExpect(jsonPath("$.totalElements").value(2));
        actOnAction(ravi, action(ravi, investigation, raviAccount), "done", "").andExpect(status().isOk());
        complete(ravi, investigation).andExpect(status().isOk());

        // Finished: still there to read, no longer to change.
        fishbone(ravi).andExpect(jsonPath("$.totalElements").value(2));
        add(ravi, "MACHINE", "Too late")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        review(ravi, cause, "RULED_OUT", "", 1).andExpect(status().isConflict());
    }

    @Test
    void onlyTheInvestigatorOrAManagerWorksOnIt() throws Exception {
        String cause = cause("MACHINE", "Seal worn");
        // Not their investigation: not found, like the investigation itself.
        add(ravi, "METHOD", "Hidden").andExpect(status().isNotFound());
        review(ravi, cause, "CONFIRMED", "", 0).andExpect(status().isNotFound());
        call(ravi, get(CAUSES + "/" + cause), null).andExpect(status().isNotFound());
        fishbone(ravi).andExpect(jsonPath("$.totalElements").value(0));

        // An action owner and a factory manager see it, but do not change it.
        action(manager, investigation, nimalAccount);
        for (String reader : List.of(nimal, factoryManager)) {
            fishbone(reader).andExpect(jsonPath("$.totalElements").value(1));
            add(reader, "METHOD", "Not mine").andExpect(status().isForbidden());
            review(reader, cause, "CONFIRMED", "", 0).andExpect(status().isForbidden());
        }

        assign(investigation, raviAccount, NEXT_WEEK).andExpect(status().isOk());
        review(ravi, cause, "CONFIRMED", "", 0).andExpect(status().isOk());
    }

    @Test
    void theSecondOfTwoReviewsIsRefused() throws Exception {
        String cause = cause("MACHINE", "Seal worn");
        review(manager, cause, "CONFIRMED", "", 0).andExpect(status().isOk());

        review(anotherManager(), cause, "RULED_OUT", "", 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
        call(manager, get(CAUSES + "/" + cause), null).andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    /** A second maintenance manager. */
    private String anotherManager() throws Exception {
        return logIn(testUsers.create(organization, "MAINTENANCE_MANAGER"));
    }

    @Test
    void incompleteRequestsAreRefused() throws Exception {
        add(manager, "MACHINE", " ").andExpect(status().isBadRequest());
        add(manager, "MACHINE", "x".repeat(501)).andExpect(status().isBadRequest());
        add(manager, "MONEY", "Not a heading").andExpect(status().isBadRequest());
        call(manager, post(CAUSES), """
                {"investigationId":"%s","heading":"MACHINE","description":"Unknown"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aDiagramHoldsAHundredCauses() throws Exception {
        jdbc.update("""
                insert into investigation_cause (id, created_at, updated_at, organization_id, investigation_id, heading,
                                                 description, created_by)
                select gen_random_uuid(), now(), now(), ?, ?, 'MACHINE', 'Cause ' || n, ?
                from generate_series(1, 100) n""", organization, UUID.fromString(investigation),
                managerAccount.getId());

        add(manager, "MACHINE", "One too many")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("TOO_MANY_CAUSES"));
    }

    @Test
    void theDatabaseRefusesAReviewWithoutAReviewer() throws Exception {
        String cause = cause("MACHINE", "Seal worn");
        assertThatThrownBy(() -> jdbc.update("update investigation_cause set status = 'CONFIRMED' where id = ?",
                UUID.fromString(cause))).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_investigation_cause_reviewed");
        assertThatThrownBy(() -> jdbc.update("update investigation_cause set heading = 'MONEY' where id = ?",
                UUID.fromString(cause))).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_investigation_cause_heading");
    }
}
