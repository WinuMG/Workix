package testfixtures.events;

import com.workix.shared.internal.events.EventsConfiguration;
import com.workix.shared.internal.persistence.JpaAuditingConfiguration;
import com.workix.shared.internal.scheduling.SchedulingConfiguration;
import com.workix.shared.tenant.TenantConfiguration;
import com.workix.testsupport.MutableClock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.time.Instant;

/**
 * Minimal application with the real event registry, retry job, job locks and organization scoping, for tests that
 * start and stop the application several times against one database. It lives outside {@code com.workix} so its
 * fixtures are never scanned by the real application.
 * <p>
 * {@code fixture.clock} sets the application clock, so a "later" restart can be simulated without waiting.
 */
@SpringBootApplication
@Import({TenantConfiguration.class, JpaAuditingConfiguration.class, SchedulingConfiguration.class,
        EventsConfiguration.class})
public class EventsFixtureApplication {

    @Bean
    MutableClock clock(@Value("${fixture.clock:2026-11-02T08:00:00Z}") Instant now) {
        return new MutableClock(now);
    }
}
