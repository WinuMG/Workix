package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Failure investigations of organization A are invisible and unchangeable for organization B. */
@Component
class InvestigationIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/investigations";

    @Override
    public String name() {
        return "Investigations";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment and the breakdown, opens, works and completes investigations.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "GET " + PATH + "/{id}/effectiveness",
                "PUT " + PATH + "/{id}/assignment",
                "POST " + PATH + "/{id}/findings",
                "PUT " + PATH + "/{id}/whys",
                "POST " + PATH + "/{id}/complete",
                "POST " + PATH + "/{id}/reopen",
                "POST " + PATH + "/{id}/cancel");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-INV-%s","name":"Isolation pump","criticality":"MEDIUM"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase()));
        // Minor ratings, so no investigation is opened automatically.
        String reportId = prerequisites.create("/api/v1/failures", """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:00:00Z","symptoms":"Isolation pump noisy",\
                "equipmentStopped":false,"category":"MECHANICAL","severity":2,"productionImpact":2,"safetyRisk":1}"""
                .formatted(equipmentId));
        return "{\"failureReportId\":\"%s\"}".formatted(reportId);
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id;
    }

    @Override
    public String listPath() {
        return PATH;
    }

    @Override
    public List<Write> writes() {
        return List.of(
                // Only a read, but of A's record: B gets the same 404 as for the investigation itself.
                new Write("effectiveness", (id, current) -> get(detailPath(id) + "/effectiveness")),
                write("assignment", id -> put(detailPath(id) + "/assignment"),
                        "\"investigatorId\":\"%s\",\"dueDate\":\"2099-01-01\",".formatted(UUID.randomUUID())),
                write("findings", id -> post(detailPath(id) + "/findings"), null),
                write("whys", id -> put(detailPath(id) + "/whys"),
                        "\"steps\":[{\"question\":\"Why?\",\"answer\":\"Because\"}],\"rootCauseIndex\":0,"),
                write("complete", id -> post(detailPath(id) + "/complete"), "\"rootCauseCategory\":\"MACHINE\","),
                write("reopen", id -> post(detailPath(id) + "/reopen"), "\"reason\":\"Taken over\","),
                write("cancel", id -> post(detailPath(id) + "/cancel"), "\"reason\":\"Taken over\","));
    }

    /** @param fields JSON fields before the version, each ending with a comma; empty for a finding */
    private static Write write(String name, Function<String, MockHttpServletRequestBuilder> request,
            String fields) {
        return new Write(name, (id, current) -> request.apply(id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(fields == null
                        ? "{\"text\":\"Organization B was here\"}"
                        : "{" + fields + "\"version\":" + JsonPath.read(current, "$.version") + "}"));
    }
}
