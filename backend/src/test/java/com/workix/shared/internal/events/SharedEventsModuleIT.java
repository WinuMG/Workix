package com.workix.shared.internal.events;

import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Working example of the module test template ({@link WorkixModuleTest}), for both sides of an event. Real modules
 * copy this shape into {@code <Module>ModuleIT}.
 */
@WorkixModuleTest
@ActiveProfiles(ExampleTasks.PROFILE)
class SharedEventsModuleIT {

    final UUID organization = UUID.randomUUID();

    @Autowired
    ExampleTasks.Publisher publisher;

    @Autowired
    ExampleTasks.Consumer consumer;

    @Test
    void publishesTheEventWithItsOrganization(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> publisher.complete("Lubricate"));
                })
                .andWaitForEventOfType(ExampleTaskCompleted.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> assertThat(event.taskName()).isEqualTo("Lubricate"));
    }

    @Test
    void consumesTheEventInItsOrganization(Scenario scenario) {
        scenario.publish(new ExampleTaskCompleted(UUID.randomUUID(), organization, "Inspect"))
                .andWaitForStateChange(consumer::handledIn, handled -> handled.contains(organization))
                .andVerify(handled -> assertThat(handled).contains(organization));
    }
}
