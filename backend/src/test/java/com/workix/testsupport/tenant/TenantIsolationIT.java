package com.workix.testsupport.tenant;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs {@link TenantIsolationSuite} on every {@link TenantIsolationCase} in the test sources, and fails when an
 * {@code /api/**} endpoint is covered by no case (Definition of Done: "every new endpoint covered by the
 * tenant-isolation suite").
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class TenantIsolationIT {

    /**
     * Endpoints that need no isolation case, and why. A prefix ending in {@code /} exempts everything below it.
     * Keep this list short: an exemption is a decision that the endpoint cannot reach another organization's data.
     */
    static final Map<String, String> EXEMPT = Map.ofEntries(
            Map.entry("POST /api/v1/auth/login", "public; finds the organization from the submitted email"),
            Map.entry("POST /api/v1/auth/refresh", "public; finds the organization from the refresh token"),
            Map.entry("POST /api/v1/auth/logout", "public; finds the organization from the refresh token"),
            Map.entry("GET /api/v1/auth/me", "returns only claims of the caller's own access token"),
            Map.entry("POST /api/v1/organizations",
                    "public registration; the server picks the new organization's id (OrganizationRegistrationIT)"),
            Map.entry("GET /api/v1/organization", "the caller's own organization from the token; no id to ask for"),
            Map.entry("PUT /api/v1/organization", "the caller's own organization from the token; no id to ask for"),
            Map.entry("GET /api/v1/analytics/downtime-cost",
                    "figures of the caller's own organization only; another's equipmentId is 404 (AnalyticsIT)"),
            Map.entry("GET /api/v1/analytics/mttr",
                    "figures of the caller's own organization only; another's equipmentId is 404 (AnalyticsIT)"),
            Map.entry("GET /api/v1/analytics/mtbf",
                    "figures of the caller's own organization only; another's equipmentId is 404 (AnalyticsIT)"),
            Map.entry("GET /api/v1/analytics/availability",
                    "figures of the caller's own organization only; another's equipmentId is 404 (AnalyticsIT)"),
            Map.entry("GET /api/v1/analytics/maintenance-cost",
                    "figures of the caller's own organization only; another's equipmentId is 404 (AnalyticsIT)"),
            Map.entry("GET /api/v1/analytics/dashboard",
                    "figures of the caller's own organization only; no id to ask for (AnalyticsIT)"),
            Map.entry("GET /api/v1/reports/{type}",
                    "files about the caller's own organization only; another's ids are 404 (ReportsIT)"),
            Map.entry("GET /api/v1/reports/exports/{id}/file",
                    "returns a file, not a record; another user's or organization's export is 404 (ReportsIT)"),
            Map.entry("GET /api/v1/purchase-requests/summary",
                    "counts of the caller's own organization only; no id to ask for (PurchasingIT)"),
            Map.entry("GET /api/v1/purchase-requests/suggestions",
                    "parts of the caller's own organization only; no id to ask for (PurchasingIT)"),
            Map.entry("GET /api/v1/settings", "the caller's own organization from the token; no id to ask for"),
            Map.entry("PUT /api/v1/settings", "the caller's own organization from the token; no id to ask for"),
            Map.entry("GET /api/v1/permissions", "the global permission catalogue, the same for every organization"),
            Map.entry("GET /api/v1/audit-log", "read-only, entries are written from events and have no create "
                    + "endpoint; another organization's entries are checked invisible in AuditTrailIT"),
            Map.entry("GET /api/v1/audit-log/{id}", "read-only, entries are written from events and have no create "
                    + "endpoint; another organization's entry is checked to be 404 in AuditTrailIT"),
            Map.entry("GET /api/v1/audit-log/actors",
                    "users of the caller's own organization only; no id to ask for (AuditTrailIT)"),
            Map.entry("GET /api/v1/equipment/summary",
                    "counts of the caller's own organization only; no id to ask for (EquipmentRegistryIT)"),
            Map.entry("GET /api/v1/parts/summary",
                    "counts and stock value of the caller's own organization only; no id to ask for (SparePartsIT)"),
            Map.entry("GET /api/v1/investigations/summary",
                    "counts of the caller's own organization only; no id to ask for (InvestigationIT)"),
            Map.entry("GET /api/v1/investigations/investigators",
                    "users of the caller's own organization only; no id to ask for (InvestigationIT)"),
            Map.entry("GET /api/v1/analytics/downtime",
                    "sums of the caller's own organization only; a filter on another's equipment or department finds "
                            + "nothing (DowntimeAnalyticsIT)"),
            Map.entry("GET /api/v1/work-orders/technicians",
                    "users of the caller's own organization only; no id to ask for (WorkOrderIT)"),
            Map.entry("GET /api/v1/notifications", "only the caller's own; written from events, so there is no "
                    + "create endpoint (NotificationsIT checks other users and organizations)"),
            Map.entry("GET /api/v1/notifications/unread-count",
                    "counts the caller's own notifications; no id to ask for (NotificationsIT)"),
            Map.entry("POST /api/v1/notifications/{id}/read", "written from events, so there is no create endpoint; "
                    + "another organization's notification is checked to be 404 in NotificationsIT"),
            Map.entry("POST /api/v1/notifications/read-all",
                    "changes only the caller's own notifications; no id to ask for (NotificationsIT)"),
            Map.entry("GET /api/v1/notifications/preferences", "the caller's own choices; no id to ask for"),
            Map.entry("PUT /api/v1/notifications/preferences", "the caller's own choices; no id to ask for"),
            Map.entry("GET /api/v1/recommendations", "found by the rules, so there is no create endpoint; another "
                    + "organization's are checked invisible in RecommendationsIT"),
            Map.entry("GET /api/v1/recommendations/summary",
                    "counts of the caller's own organization only; no id to ask for (RecommendationsIT)"),
            Map.entry("GET /api/v1/recommendations/{id}", "found by the rules, so there is no create endpoint; "
                    + "another organization's is checked to be 404 in RecommendationsIT"),
            Map.entry("POST /api/v1/recommendations/{id}/accept", "found by the rules, so there is no create "
                    + "endpoint; another organization's is checked to be 404 in RecommendationsIT"),
            Map.entry("POST /api/v1/recommendations/{id}/reject", "found by the rules, so there is no create "
                    + "endpoint; another organization's is checked to be 404 in RecommendationsIT"),
            Map.entry("POST /api/v1/recommendations/{id}/effectiveness", "found by the rules, so there is no create "
                    + "endpoint; another organization's is checked to be 404 in RecommendationsIT"),
            Map.entry("GET /api/v1/test/permission-probe/", "test-only permission probes, no records"),
            Map.entry("GET " + TenantFixtureApi.LEAKY_PATH + "/{id}",
                    "deliberately leaky test fixture; the suite's self-test proves it is caught"));

    @Autowired
    MockMvc mvc;

    @Autowired
    TestUsers testUsers;

    @Autowired
    MutableClock clock;

    @Autowired
    List<TenantIsolationCase> cases;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    TenantIsolationSuite suite;

    @BeforeEach
    void setUp() {
        clock.set(IdentityTestSupport.T0);
        suite = new TenantIsolationSuite(mvc, testUsers);
    }

    @TestFactory
    Stream<DynamicTest> organizationBCannotReadOrChangeOrganizationAsData() {
        assertThat(cases).as("registered isolation cases").isNotEmpty();
        return cases.stream().map(isolationCase -> DynamicTest.dynamicTest(isolationCase.name(),
                () -> suite.verify(isolationCase)));
    }

    @Test
    void everyApiEndpointIsCoveredByAnIsolationCase() {
        Set<String> covered = new HashSet<>();
        cases.forEach(isolationCase -> covered.addAll(isolationCase.coveredEndpoints()));

        Set<String> uncovered = new TreeSet<>();
        for (RequestMappingInfo mapping : handlerMapping.getHandlerMethods().keySet()) {
            Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
            for (String pattern : mapping.getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                for (String method : methods.isEmpty() ? Set.of("ANY") : methods.stream().map(Enum::name).toList()) {
                    String endpoint = method + " " + pattern;
                    if (!covered.contains(endpoint) && !isExempt(endpoint)) {
                        uncovered.add(endpoint);
                    }
                }
            }
        }

        assertThat(uncovered)
                .as("API endpoints without a TenantIsolationCase (add one, see TenantFixtureIsolationCase)")
                .isEmpty();
    }

    /** The suite must be able to fail: it catches an endpoint that reads with plain SQL and no organization filter. */
    @Test
    void suiteDetectsALeakingEndpoint() {
        TenantIsolationCase leaky = new TenantFixtureIsolationCase() {
            @Override
            public String detailPath(String id) {
                return TenantFixtureApi.LEAKY_PATH + "/" + id;
            }

            @Override
            public List<Write> writes() {
                return List.of();
            }
        };

        assertThatThrownBy(() -> suite.verify(leaky))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("B reads A's record: status")
                .hasMessageContaining("B's 404 answer must not contain A's data");
    }

    /** And the positive control stops a broken case from passing silently. */
    @Test
    void suiteRejectsACaseWhoseOwnerCannotReadItsRecord() {
        TenantIsolationCase broken = new TenantFixtureIsolationCase() {
            @Override
            public String detailPath(String id) {
                return TenantFixtureApi.PATH + "/does-not-exist/" + id;
            }
        };

        assertThatThrownBy(() -> suite.verify(broken))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("positive control failed");
    }

    private static boolean isExempt(String endpoint) {
        return EXEMPT.keySet().stream()
                .anyMatch(exempt -> exempt.endsWith("/") ? endpoint.startsWith(exempt) : endpoint.equals(exempt));
    }
}
