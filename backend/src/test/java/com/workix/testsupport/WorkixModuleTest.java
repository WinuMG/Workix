package com.workix.testsupport;

import com.workix.TestcontainersConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Module test template (sub-task 01.3.4): starts only the module of the annotated test class (plus the shared
 * kernel) against PostgreSQL in Testcontainers, with scheduled jobs off. Add a {@code Scenario} parameter to a test
 * method to drive the module through its events:
 * <pre>{@code
 * @WorkixModuleTest
 * class WorkOrderModuleIT {
 *
 *     // Publishing side: the module publishes WorkOrderCreated when an order is created.
 *     @Test
 *     void publishesWorkOrderCreated(Scenario scenario) {
 *         scenario.stimulate((tx, events) -> {
 *                     return TenantContext.callAs(org, () -> workOrders.create(request));
 *                 })
 *                 .andWaitForEventOfType(WorkOrderCreated.class)
 *                 .matching(event -> event.organizationId().equals(org))
 *                 .toArriveAndVerify(event -> assertThat(event.workOrderId()).isNotNull());
 *     }
 *
 *     // Consuming side: the module reacts to another module's event.
 *     @Test
 *     void createsCorrectiveOrderForFailureReported(Scenario scenario) {
 *         scenario.publish(new FailureReported(UUID.randomUUID(), org, equipmentId))
 *                 .andWaitForStateChange(() -> TenantContext.callAs(org, () -> workOrders.countFor(equipmentId)),
 *                         count -> count > 0)
 *                 .andVerify(count -> assertThat(count).isOne());
 *     }
 * }
 * }</pre>
 * Use the two-argument {@code stimulate((tx, events) -> { return ...; })} (the block with {@code return} picks the
 * overload that keeps the result): the one-argument forms run the stimulus inside a transaction, and an
 * organization scope cannot start inside a transaction.
 * <p>
 * Replace the other modules the module uses with {@code @MockitoBean}s of their public interfaces (for example
 * {@code CurrentUserProvider}, {@code OrganizationStructure}). Create per-test data (organization ids included) in a
 * {@code @BeforeEach} method, not in field initializers: the test instance can be reused between test methods.
 * <p>
 * Every module has a {@code <Module>ModuleIT} covering the events it publishes and consumes
 * ({@code ModuleEventTestCoverageTest} fails otherwise); {@code EquipmentModuleIT} and {@code SharedEventsModuleIT}
 * are working examples.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@ApplicationModuleTest
@Import(TestcontainersConfiguration.class)
public @interface WorkixModuleTest {

    /** Which other modules to start as well; by default only the module under test. */
    @AliasFor(annotation = ApplicationModuleTest.class, attribute = "mode")
    BootstrapMode mode() default BootstrapMode.STANDALONE;

    /** Further modules to start, by name. */
    @AliasFor(annotation = ApplicationModuleTest.class, attribute = "extraIncludes")
    String[] extraIncludes() default {};
}
