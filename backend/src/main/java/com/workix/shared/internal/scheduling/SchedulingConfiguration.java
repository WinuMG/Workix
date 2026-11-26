package com.workix.shared.internal.scheduling;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;

/**
 * Scheduled jobs and their locks (NFR-05, sub-task 01.3.2). The application may run as several instances, and each
 * one has the same schedules, so every {@code @Scheduled} method also carries {@code @SchedulerLock}: before a run,
 * the instance takes a row lock in the {@code shedlock} table, and the other instances skip that run.
 * <p>
 * Rules for scheduled jobs (checked by {@code SchedulingArchitectureTest}):
 * <ul>
 *   <li>{@code @SchedulerLock(name = "<unique-stable-name>", lockAtMostFor = ..., lockAtLeastFor = ...)} on every
 *       {@code @Scheduled} method. {@code lockAtMostFor} is longer than the longest run (it frees the lock if the
 *       instance dies mid-run); {@code lockAtLeastFor} is at least the clock difference between instances, so a
 *       very short run is not repeated by another instance that is a little behind.</li>
 *   <li>The scheduled method is not {@code @Transactional}: it calls a transactional service, so the lock is
 *       taken before the transaction starts and released after it commits.</li>
 *   <li>Jobs that work on organization data go through every organization with
 *       {@code OrganizationJobs.forEach(lockName, organizationDirectory.organizationIds(), ...)}: each organization
 *       runs in its own scope, and one organization's failure is logged without stopping the others. A job thread
 *       has no access token, so it sees no organization's data any other way.</li>
 * </ul>
 * {@code workix.scheduling.enabled=false} turns the schedules off (tests call job methods directly). The locks
 * stay active either way.
 */
@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class SchedulingConfiguration {

    static final String LOCK_TABLE = "shedlock";

    /**
     * Locks in PostgreSQL, timed by the database clock ({@code usingDbTime()}) so instances with slightly different
     * clocks agree on when a lock ends. It uses its own JDBC transactions, never the caller's.
     */
    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .withTableName(LOCK_TABLE)
                .usingDbTime()
                .build());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "workix.scheduling.enabled", matchIfMissing = true)
    static class Schedules {
    }
}
