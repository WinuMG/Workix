package com.workix.testsupport.tenant;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.Option;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import org.assertj.core.api.SoftAssertions;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The reusable tenant-isolation check (US-02.3, sub-task 02.3.2; NFR-02). For one {@link TenantIsolationCase} it
 * creates a user in organization A and one in organization B, logs both in through the real login API (so the
 * organization really comes from the access token), lets A create a record, and then confirms that B can neither
 * read nor change it:
 * <ol>
 *   <li>A can read its own record (positive control: otherwise the other checks prove nothing).</li>
 *   <li>B reading it gets 404 {@code NOT_FOUND}, and the answer contains none of A's data.</li>
 *   <li>B's list does not contain it and does not count it (B's total is the same as before A created it).</li>
 *   <li>Every change by B gets 404 {@code NOT_FOUND}, and the record is unchanged afterwards. Any other status
 *       (403, 409, 422) would tell B that the record exists.</li>
 *   <li>B gets exactly the same answers for A's id as for an id that does not exist.</li>
 *   <li>B cannot choose the organization: a record B creates while naming A in the body, a query parameter and a
 *       header still belongs to B.</li>
 * </ol>
 * All problems of a case are reported together.
 */
public final class TenantIsolationSuite {

    private static final Configuration LENIENT_JSON =
            Configuration.defaultConfiguration().addOptions(Option.SUPPRESS_EXCEPTIONS);

    private final MockMvc mvc;
    private final TestUsers users;

    public TenantIsolationSuite(MockMvc mvc, TestUsers users) {
        this.mvc = mvc;
        this.users = users;
    }

    /** Runs every check for the case. Throws {@link AssertionError} listing every problem found. */
    public void verify(TenantIsolationCase isolationCase) throws Exception {
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        String tokenA = login(users.create(orgA, isolationCase.roles().toArray(String[]::new)));
        String tokenB = login(users.create(orgB, isolationCase.roles().toArray(String[]::new)));
        SoftAssertions softly = new SoftAssertions();
        String name = isolationCase.name();
        // B may already own records of this kind (its own user, its standard roles), so B's count is compared with
        // what it was before A created anything.
        long countOfBBefore = totalElements(perform(get(isolationCase.listPath()), tokenB));

        // A creates a record and can read it.
        MockHttpServletResponse created = perform(post(isolationCase.createPath())
                .contentType(MediaType.APPLICATION_JSON).content(isolationCase.createBody(prerequisites(tokenA))),
                tokenA);
        if (created.getStatus() / 100 != 2) {
            throw new AssertionError(name + ": organization A could not create a record (status "
                    + created.getStatus() + "): " + created.getContentAsString());
        }
        String id = JsonPath.read(created.getContentAsString(), "$.id");
        MockHttpServletResponse ownRead = perform(get(isolationCase.detailPath(id)), tokenA);
        if (ownRead.getStatus() != 200) {
            throw new AssertionError(name + ": positive control failed, organization A cannot read its own record"
                    + " (status " + ownRead.getStatus() + ")");
        }
        String recordOfA = ownRead.getContentAsString();
        String missingId = UUID.randomUUID().toString();

        // B cannot read it, and gets the same answer as for an id that does not exist.
        MockHttpServletResponse readByB = perform(get(isolationCase.detailPath(id)), tokenB);
        expectNotFound(softly, name + ": B reads A's record", readByB);
        softly.assertThat(leakedValues(recordOfA, id, readByB.getContentAsString()))
                .as(name + ": B's 404 answer must not contain A's data").isEmpty();
        expectSameAnswer(softly, name + ": B reads A's record vs a missing id", readByB,
                perform(get(isolationCase.detailPath(missingId)), tokenB));

        // B's list neither shows nor counts it.
        MockHttpServletResponse listByB = perform(get(isolationCase.listPath()), tokenB);
        softly.assertThat(listByB.getStatus()).as(name + ": B lists").isEqualTo(200);
        if (listByB.getStatus() == 200) {
            List<String> ids = JsonPath.read(listByB.getContentAsString(), "$.content[*].id");
            softly.assertThat(ids).as(name + ": B's list contains A's record").doesNotContain(id);
            softly.assertThat(totalElements(listByB))
                    .as(name + ": B's list counts A's record").isEqualTo(countOfBBefore);
        }
        List<String> idsOfA = JsonPath.read(perform(get(isolationCase.listPath()), tokenA).getContentAsString(),
                "$.content[*].id");
        softly.assertThat(idsOfA).as(name + ": positive control, A's list shows its record").contains(id);

        // B cannot change or delete it.
        for (TenantIsolationCase.Write write : isolationCase.writes()) {
            String label = name + ": B " + write.name() + " on A's record";
            MockHttpServletResponse writeByB = perform(write.request().build(id, recordOfA), tokenB);
            expectNotFound(softly, label, writeByB);
            expectSameAnswer(softly, label + " vs a missing id", writeByB,
                    perform(write.request().build(missingId, recordOfA), tokenB));
            softly.assertThat(perform(get(isolationCase.detailPath(id)), tokenA).getContentAsString())
                    .as(label + " changed the record").isEqualTo(recordOfA);
        }

        // B cannot pick the organization of a record it creates.
        String smuggledBody = isolationCase.createBody(prerequisites(tokenB)).replaceFirst("\\{",
                "{\"organizationId\":\"" + orgA + "\",");
        MockHttpServletResponse smuggled = perform(post(isolationCase.createPath())
                .queryParam("organizationId", orgA.toString())
                .header("X-Organization-Id", orgA.toString())
                .contentType(MediaType.APPLICATION_JSON).content(smuggledBody), tokenB);
        softly.assertThat(smuggled.getStatus() / 100).as(name + ": B creates naming organization A").isEqualTo(2);
        if (smuggled.getStatus() / 100 == 2) {
            String smuggledId = JsonPath.read(smuggled.getContentAsString(), "$.id");
            softly.assertThat(perform(get(isolationCase.detailPath(smuggledId)), tokenB).getStatus())
                    .as(name + ": B's record (created naming A) is B's").isEqualTo(200);
            softly.assertThat(perform(get(isolationCase.detailPath(smuggledId)), tokenA).getStatus())
                    .as(name + ": B's record (created naming A) ended up in organization A").isEqualTo(404);
        }

        softly.assertAll();
    }

    private void expectNotFound(SoftAssertions softly, String label, MockHttpServletResponse response)
            throws Exception {
        softly.assertThat(response.getStatus()).as(label + ": status").isEqualTo(404);
        if (response.getStatus() == 404) {
            softly.assertThat(code(response)).as(label + ": code").isEqualTo("NOT_FOUND");
        }
    }

    private void expectSameAnswer(SoftAssertions softly, String label, MockHttpServletResponse forRecordOfA,
            MockHttpServletResponse forMissingRecord) throws Exception {
        softly.assertThat(forRecordOfA.getStatus()).as(label + ": status").isEqualTo(forMissingRecord.getStatus());
        softly.assertThat(code(forRecordOfA)).as(label + ": code").isEqualTo(code(forMissingRecord));
    }

    /** String values of A's record (except its id, which B sent itself) that appear in B's answer. */
    private static List<String> leakedValues(String recordOfA, String id, String answer) {
        List<Object> values = JsonPath.read(recordOfA, "$..*");
        return values.stream()
                .filter(String.class::isInstance).map(String.class::cast)
                .filter(value -> value.length() >= 3 && !value.equals(id))
                .filter(answer::contains)
                .distinct().toList();
    }

    private static long totalElements(MockHttpServletResponse listResponse) throws Exception {
        if (listResponse.getStatus() != 200) {
            throw new AssertionError("Listing failed (status " + listResponse.getStatus() + "): "
                    + listResponse.getContentAsString());
        }
        return ((Number) JsonPath.read(listResponse.getContentAsString(), "$.totalElements")).longValue();
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        if (body.isBlank() || !body.trim().startsWith("{")) {
            return null;
        }
        return Objects.toString(JsonPath.using(LENIENT_JSON).parse(body).read("$.code"), null);
    }

    /** Creates the records a create body refers to, in the token's organization. */
    private TenantIsolationCase.Prerequisites prerequisites(String token) {
        return (path, body) -> {
            MockHttpServletResponse response =
                    perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body), token);
            if (response.getStatus() / 100 != 2) {
                throw new AssertionError("Could not create a prerequisite at " + path + " (status "
                        + response.getStatus() + "): " + response.getContentAsString());
            }
            return JsonPath.read(response.getContentAsString(), "$.id");
        };
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andReturn().getResponse();
    }

    private String login(UserAccount user) throws Exception {
        MockHttpServletResponse response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andReturn().getResponse();
        if (response.getStatus() != 200) {
            throw new AssertionError("Login failed for the test user (status " + response.getStatus() + ")");
        }
        return JsonPath.read(response.getContentAsString(), "$.accessToken");
    }
}
