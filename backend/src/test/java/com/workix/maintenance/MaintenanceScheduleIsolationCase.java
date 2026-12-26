package com.workix.maintenance;

import com.jayway.jsonpath.JsonPath;
import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Preventive maintenance schedules of organization A are invisible and unchangeable for organization B. */
@Component
class MaintenanceScheduleIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/maintenance-schedules";

    @Override
    public String name() {
        return "Maintenance schedules";
    }

    @Override
    public Set<String> roles() {
        // Creates the equipment and the schedule.
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "POST " + PATH,
                "GET " + PATH,
                "GET " + PATH + "/due",
                "GET " + PATH + "/{id}",
                "PUT " + PATH + "/{id}",
                "POST " + PATH + "/{id}/pause",
                "POST " + PATH + "/{id}/resume",
                "POST " + PATH + "/{id}/work-order");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody(Prerequisites prerequisites) throws Exception {
        String equipmentId = prerequisites.create("/api/v1/equipment", """
                {"assetCode":"ISO-PM-%s","name":"Isolation mixer","criticality":"MEDIUM"}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8)));
        return """
                {"equipmentId":"%s","title":"Isolation PM","intervalValue":1,"intervalUnit":"MONTHS",\
                "nextDueDate":"2027-01-15","tasks":["Isolation check"]}""".formatted(equipmentId);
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
                                {"title":"Taken over","intervalValue":1,"intervalUnit":"DAYS",\
                                "nextDueDate":"2027-01-01","version":%s}"""
                                .formatted(JsonPath.read(current, "$.version").toString()))),
                action("pause"),
                action("resume"),
                new Write("work order", (id, current) -> post(detailPath(id) + "/work-order")));
    }

    private Write action(String name) {
        return new Write(name, (id, current) -> post(detailPath(id) + "/" + name)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":%s}".formatted(JsonPath.read(current, "$.version").toString())));
    }
}
