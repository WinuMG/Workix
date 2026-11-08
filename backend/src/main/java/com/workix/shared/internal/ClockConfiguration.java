package com.workix.shared.internal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Single source of "now" for the whole application. Inject {@link Clock} instead of calling
 * {@code Instant.now()} so time-dependent rules (due dates, overdue checks, metric periods) can be tested
 * with a fixed clock.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
