package com.workix.analytics;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/** Report files made in the background (US-12.4). Downloading one is covered by {@code ReportsIT}. */
@Component
class ReportExportIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/reports/exports";

    @Override
    public String name() {
        return "Report export";
    }

    @Override
    public Set<String> roles() {
        return Set.of("MAINTENANCE_MANAGER");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of("POST " + PATH, "GET " + PATH, "GET " + PATH + "/{id}");
    }

    @Override
    public String createPath() {
        return PATH;
    }

    @Override
    public String createBody() {
        return "{\"type\":\"capa-status\",\"format\":\"csv\"}";
    }

    @Override
    public String detailPath(String id) {
        return PATH + "/" + id;
    }

    @Override
    public String listPath() {
        return PATH;
    }

    /** Nobody changes an export: the application finishes and deletes it. */
    @Override
    public List<Write> writes() {
        return List.of();
    }
}
