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

/** Downtime events of organization A are invisible and unchangeable for organization B. */
@Component
class DowntimeIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/downtime";

    @Override
    public String name() {
        return "Downtime events";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment, records, reads, closes, splits and corrects downtime.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/close",
                "POST " + PATH + "/{id}/split");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-DT-%s","name":"Isolation press","criticality":"MEDIUM"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","startedAt":"2026-11-02T06:00:00Z","reason":"BREAKDOWN",\
                "productionImpact":"STOPPED"}""".formatted(equipmentId);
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
                new Write("update", (id, current) -> put(detailPath(id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"startedAt":"2026-11-02T05:00:00Z","reason":"OTHER","productionImpact":"NONE",\
                                "notes":"Changed","version":%s}""".formatted(version(current)))),
                new Write("close", (id, current) -> post(detailPath(id) + "/close")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endedAt\":\"2026-11-02T07:00:00Z\",\"version\":%s}".formatted(version(current)))),
                new Write("split", (id, current) -> post(detailPath(id) + "/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"at":"2026-11-02T07:00:00Z","reason":"WAITING_FOR_PARTS","productionImpact":"STOPPED",\
                                "version":%s}""".formatted(version(current)))));
    }

    private static String version(String current) {
        return JsonPath.read(current, "$.version").toString();
    }
}
