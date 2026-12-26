package com.workix.organization;

import com.workix.testsupport.tenant.TenantIsolationCase;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Employees of organization A cannot be seen or assigned to a department by organization B (US-03.3). */
@Component
class EmployeeIsolationCase implements TenantIsolationCase {

    private static final String PATH = "/api/v1/employees";

    @Override
    public String name() {
        return "Employee";
    }

    @Override
    public Set<String> roles() {
        return Set.of("SYSTEM_ADMIN");
    }

    @Override
    public Set<String> coveredEndpoints() {
        return Set.of(
                "GET " + PATH,
                "GET " + PATH + "/{id}",
                "GET " + PATH + "/{id}/assignments",
                "PUT " + PATH + "/{id}/department");
    }

    /** Employees are the organization's users. */
    @Override
    public String createPath() {
        return "/api/v1/users";
    }

    @Override
    public String createBody() {
        return """
                {"email":"employee-%s@example.com","fullName":"Isolated Employee","password":"Correct-Horse-9",\
                "roleIds":[]}""".formatted(UUID.randomUUID());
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
                new Write("read the assignments", (id, current) -> get(detailPath(id) + "/assignments")),
                new Write("change the department", (id, current) -> put(detailPath(id) + "/department")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"departmentId\":null}")));
    }
}
