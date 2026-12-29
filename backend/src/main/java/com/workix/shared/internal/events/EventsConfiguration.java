package com.workix.shared.internal.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.core.EventPublicationRegistry;

import java.time.Clock;

/**
 * Re-sending of module events that were not delivered (sub-task 01.3.1). Picked up by component scanning; test
 * fixture applications outside {@code com.workix} import it explicitly.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventRetryProperties.class)
public class EventsConfiguration {

    @Bean
    EventRetryJob eventRetryJob(EventPublicationRegistry registry, FailedEventPublications failedPublications,
            CompletedEventPublications completedPublications, EventRetryProperties properties, Clock clock) {
        return new EventRetryJob(registry, failedPublications, completedPublications, properties, clock);
    }

    @Bean
    EventPublicationMetrics eventPublicationMetrics(JdbcClient jdbc) {
        return new EventPublicationMetrics(jdbc);
    }

    @Bean
    @ConditionalOnBooleanProperty(name = "workix.events.retry.on-startup", matchIfMissing = true)
    EventRetryOnStartup eventRetryOnStartup(EventRetryJob job) {
        return new EventRetryOnStartup(job);
    }
}
