package com.workix.organization;

import com.jayway.jsonpath.JsonPath;
import com.workix.identity.IdentityTestSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Registers organizations through the real, public API and logs their administrator in. */
public final class OrganizationTestSupport {

    public static final String ADMIN_PASSWORD = "Factory-Admin-2026";

    private OrganizationTestSupport() {
    }

    /** A registered organization and a logged-in access token of its first administrator. */
    public record Registered(UUID organizationId, UUID administratorId, String administratorEmail, String token) {
    }

    public static ResultActions register(MockMvc mvc, String body) throws Exception {
        return mvc.perform(post("/api/v1/organizations").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    public static String registrationBody(String name, String email) {
        return """
                {"organization":{"name":"%s","address":"12 Mill Road","city":"Colombo","country":"Sri Lanka",\
                "contactEmail":"plant@example.com","contactPhone":"+94 11 000 0000"},\
                "timeZone":"Asia/Colombo","currency":"LKR",\
                "administrator":{"fullName":"First Admin","email":"%s","password":"%s"}}"""
                .formatted(name, email, ADMIN_PASSWORD);
    }

    public static Registered registerAndLogIn(MockMvc mvc) throws Exception {
        String email = "admin-" + UUID.randomUUID() + "@example.com";
        String created = register(mvc, registrationBody("Factory " + UUID.randomUUID(), email))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String login = IdentityTestSupport.login(mvc, email, ADMIN_PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Registered(UUID.fromString(JsonPath.read(created, "$.organizationId")),
                UUID.fromString(JsonPath.read(created, "$.administratorId")), email,
                JsonPath.read(login, "$.accessToken"));
    }

    public static ResultActions as(MockMvc mvc, String token, MockHttpServletRequestBuilder request, String body)
            throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    public static String id(ResultActions created) throws Exception {
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
