package com.workix.failureanalysis.internal.service;

import com.workix.organization.OrganizationDirectory;
import com.workix.shared.tenant.TenantContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** The job checks every organization in its own scope; one that fails does not stop the others (US-10.6). */
class EffectivenessCheckJobTest {

    @Test
    void everyOrganizationIsCheckedInItsOwnScope() {
        UUID broken = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        OrganizationDirectory organizations = mock(OrganizationDirectory.class);
        given(organizations.organizationIds()).willReturn(List.of(broken, healthy));
        List<UUID> checked = new ArrayList<>();
        EffectivenessService effectiveness = mock(EffectivenessService.class);
        given(effectiveness.checkDue()).willAnswer(call -> {
            UUID organization = TenantContext.currentOrganization().orElseThrow();
            checked.add(organization);
            if (organization.equals(broken)) {
                throw new IllegalStateException("Settings cannot be read");
            }
            return 0;
        });

        new EffectivenessCheckJob(organizations, effectiveness).checkCompletedInvestigations();

        assertThat(checked).containsExactly(broken, healthy);
    }
}
