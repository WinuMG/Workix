package com.workix.shared.internal.events;

import com.workix.shared.tenant.TenantContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Example publisher and consumer for {@link SharedEventsModuleIT}. Only active in that test (profile), so the real
 * application never sees them.
 */
final class ExampleTasks {

    static final String PROFILE = "module-test-example";

    private ExampleTasks() {
    }

    @Service
    @Profile(PROFILE)
    static class Publisher {

        private final ApplicationEventPublisher events;

        Publisher(ApplicationEventPublisher events) {
            this.events = events;
        }

        @Transactional
        public ExampleTaskCompleted complete(String taskName) {
            ExampleTaskCompleted event = new ExampleTaskCompleted(UUID.randomUUID(),
                    TenantContext.currentOrganization().orElseThrow(), taskName);
            events.publishEvent(event);
            return event;
        }
    }

    @Component
    @Profile(PROFILE)
    static class Consumer {

        private final List<UUID> handledIn = new CopyOnWriteArrayList<>();

        /** Organization scope each handled event ran in (a method: the bean is a proxy). */
        public List<UUID> handledIn() {
            return List.copyOf(handledIn);
        }

        @ApplicationModuleListener
        public void on(ExampleTaskCompleted event) {
            handledIn.add(TenantContext.currentOrganization().orElse(null));
        }
    }
}
