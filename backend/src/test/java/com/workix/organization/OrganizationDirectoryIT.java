package com.workix.organization;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.shared.tenant.OrganizationJobs;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Scheduled jobs can find every organization (sub-task 01.3.2), and nothing else: the directory gives ids only, and
 * refuses to work inside an organization scope (so the API cannot use it to look across organizations).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class OrganizationDirectoryIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    OrganizationDirectory directory;

    @Autowired
    OrganizationStructure structure;

    @BeforeEach
    void resetClock() {
        clock.set(IdentityTestSupport.T0);
    }

    @Test
    void listsEveryOrganizationAndLeavesNoScopeBehind() throws Exception {
        UUID first = OrganizationTestSupport.registerAndLogIn(mvc).organizationId();
        UUID second = OrganizationTestSupport.registerAndLogIn(mvc).organizationId();

        List<UUID> ids = directory.organizationIds();

        assertThat(ids).contains(first, second).doesNotHaveDuplicates();
        assertThat(directory.organizationIds()).as("same order every time").containsExactlyElementsOf(ids);
        assertThat(TenantContext.isActive()).isFalse();
    }

    @Test
    void cannotBeUsedInsideAnOrganizationScope() throws Exception {
        UUID organization = OrganizationTestSupport.registerAndLogIn(mvc).organizationId();

        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> directory.organizationIds()))
                .isInstanceOf(IllegalStateException.class);
    }

    /** The intended use: a job reads each organization's own data in that organization's scope. */
    @Test
    void jobWorkSeesEachOrganizationsOwnData() throws Exception {
        OrganizationTestSupport.Registered first = OrganizationTestSupport.registerAndLogIn(mvc);
        OrganizationTestSupport.Registered second = OrganizationTestSupport.registerAndLogIn(mvc);
        String site = "Plant " + UUID.randomUUID();
        OrganizationTestSupport.as(mvc, first.token(), post("/api/v1/locations"),
                "{\"type\":\"SITE\",\"name\":\"" + site + "\"}").andExpect(status().isCreated());
        Map<UUID, List<String>> sitesSeen = new ConcurrentHashMap<>();

        OrganizationJobs.Outcome outcome = OrganizationJobs.forEach("directory-test",
                List.of(first.organizationId(), second.organizationId()),
                organizationId -> sitesSeen.put(organizationId, structure.activeLocations().stream()
                        .map(OrganizationStructure.LocationView::name).toList()));

        assertThat(outcome.allSucceeded()).isTrue();
        assertThat(sitesSeen.get(first.organizationId())).contains(site);
        assertThat(sitesSeen.get(second.organizationId())).doesNotContain(site);
    }
}
