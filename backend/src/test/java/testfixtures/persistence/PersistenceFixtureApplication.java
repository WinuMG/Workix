package testfixtures.persistence;

import com.workix.shared.internal.persistence.JpaAuditingConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Minimal application for testing the shared persistence base classes in isolation. It lives outside
 * {@code com.workix} so its fixture entities are never scanned by the real application or other tests.
 */
@SpringBootApplication
@Import(JpaAuditingConfiguration.class)
class PersistenceFixtureApplication {

    @Bean
    MutableClock clock() {
        return new MutableClock();
    }
}
