package com.workix.equipment;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Organization B cannot see or add meter readings of organization A's equipment (US-04.3). */
@Component
class MeterReadingIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/equipment";

    @Override
    public String name() {
        return "Meter readings";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of("GET " + PATH + "/{id}/meter-readings", "POST " + PATH + "/{id}/meter-readings");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return """
                {"assetCode":"ISO-M-%s","name":"Isolation press","criticality":"HIGH","initialMeterReading":100}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8));
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id + "/meter-readings";
    }

    @Override
    public String listPath() {
        return PATH;
    }

    @Override
    public List<Write> writes() {
        return List.of(new Write("record a reading",
                (id, current) -> post(PATH + "/" + id + "/meter-readings")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reading\":150}")));
    }
}
