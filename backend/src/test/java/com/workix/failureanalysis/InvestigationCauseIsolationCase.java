package com.workix.failureanalysis;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** The fishbone causes of organization A's investigations are invisible and unchangeable for organization B. */
@Component
class InvestigationCauseIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/investigation-causes";

    @Override
    public String name() {
        return "Fishbone causes";
    }

    @Override
    public Set<String> roles() {
        // Creates the breakdown and the investigation, adds and reviews the causes.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/review");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-FSH-%s","name":"Isolation press","criticality":"MEDIUM"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8).toUpperCase()));
        String reportId = prerequisites.create("/api/v1/failures", """
                {"equipmentId":"%s","failedAt":"2026-11-02T07:00:00Z","symptoms":"Isolation press leaks",\
                "equipmentStopped":false,"category":"HYDRAULIC","severity":2,"productionImpact":2,"safetyRisk":1}"""
                .formatted(equipmentId));
        String investigationId = prerequisites.create("/api/v1/investigations",
                "{\"failureReportId\":\"%s\"}".formatted(reportId));
        return "{\"investigationId\":\"%s\",\"heading\":\"MACHINE\",\"description\":\"Isolation seal worn\"}"
                .formatted(investigationId);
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
                new Write("update", (id, current) -> put(detailPath(id)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"heading\":\"METHOD\",\"description\":\"Changed\",\"version\":%s}"
                                .formatted(version(current)))),
                new Write("review", (id, current) -> post(detailPath(id) + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\",\"version\":%s}".formatted(version(current)))));
    }

    private static String version(String current) {
        return JsonPath.read(current, "$.version").toString();
    }
}
