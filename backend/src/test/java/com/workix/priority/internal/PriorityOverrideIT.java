package com.workix.priority.internal;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.identity.UserDirectory.UserSummary;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityErrorCode;
import com.workix.priority.PriorityFactors;
import com.workix.priority.PriorityOverridden;
import com.workix.priority.internal.PriorityOverrideService.PriorityBreakdown;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.NotFoundException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderPriorities.PriorityState;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * Priority overrides (US-07.2, sub-task 07.2.1) against the database: an override needs a calculated order, never goes
 * below the safety minimum, survives recalculation (the new score is still stored and set), is raised by a higher
 * safety minimum, and can be removed to get the calculated priority back. Each change is stored and announced with
 * {@link PriorityOverridden}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class PriorityOverrideIT {

    @MockitoBean
    OrganizationSettingsLookup settings;

    @MockitoBean
    OrganizationDirectory organizations;

    @MockitoBean
    WorkOrderPriorities workOrders;

    @MockitoBean
    UnfinishedWorkOrders unfinished;

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @Autowired
    PriorityEngine engine;

    @Autowired
    PriorityOverrideService overrides;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID manager;
    UUID workOrder;

    /** What the (mocked) work order module holds: the class the order has now. */
    final AtomicReference<WorkOrderPriority> orderPriority = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        manager = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'x', 'Mia Manager')""",
                manager, organization, "manager-" + manager + "@example.com");
        workOrder = workOrderRow();
        orderPriority.set(WorkOrderPriority.LOW);
        given(settings.priorityWeights()).willReturn(new PriorityWeights(new BigDecimal("0.20"),
                new BigDecimal("0.25"), new BigDecimal("0.20"), new BigDecimal("0.25"), new BigDecimal("0.10")));
        given(settings.timeZone()).willReturn(ZoneOffset.UTC);
        given(currentUser.require()).willReturn(new CurrentUser(manager, organization, "manager@example.com",
                EnumSet.of(Permission.PRIORITY_OVERRIDE)));
        given(users.findUsers(any())).willReturn(Map.of(manager, new UserSummary(manager, "Mia Manager",
                "manager@example.com", true, Set.of())));
        given(workOrders.applyCalculated(eq(workOrder), any(), any())).willAnswer(call -> {
            orderPriority.set(call.getArgument(1));
            return true;
        });
        given(workOrders.find(workOrder)).willAnswer(call -> Optional.of(state()));
        given(workOrders.override(eq(workOrder), anyLong(), any())).willAnswer(call -> {
            orderPriority.set(call.getArgument(2));
            return state();
        });
    }

    PriorityState state() {
        return new PriorityState(workOrder, "WO-000001", WorkOrderStatus.OPEN, orderPriority.get(),
                new BigDecimal("3.00"), 4);
    }

    UUID workOrderRow() {
        UUID equipment = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Press', 'HIGH')""",
                equipment, organization, "PRS-" + equipment.toString().substring(0, 8).toUpperCase());
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority)
                values (?, now(), now(), ?, 1, 'Repair', 'CORRECTIVE', 'MANUAL', ?, 'LOW')""",
                id, organization, equipment);
        return id;
    }

    void assess(PriorityFactors factors, AssessmentCause cause) {
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, factors, cause));
    }

    PriorityBreakdown override(WorkOrderPriority priority, String reason) {
        return TenantContext.callAs(organization, () -> overrides.override(workOrder, 4, priority, reason));
    }

    List<String> storedOverrides() {
        return jdbc.queryForList("""
                select coalesce(priority, 'REMOVED') || ' ' || previous_priority || ' ' || coalesce(reason, '-')
                from priority_override where organization_id = ? and work_order_id = ? order by created_at, id""",
                String.class, organization, workOrder);
    }

    @Test
    void anOverrideIsStoredAndAnnounced(Scenario scenario) {
        // C4 S3 I3 R2 U3: 0.80 + 0.75 + 0.60 + 0.50 + 0.30 = 2.95, Medium.
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);

        scenario.stimulate((tx, events) -> {
                    return override(WorkOrderPriority.HIGH, "  Customer audit on Monday  ");
                })
                .andWaitForEventOfType(PriorityOverridden.class)
                .matching(event -> event.workOrderId().equals(workOrder))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.overrideId()).isNotNull();
                    assertThat(event.previousPriority()).isEqualTo(WorkOrderPriority.MEDIUM);
                    assertThat(event.priority()).isEqualTo(WorkOrderPriority.HIGH);
                    assertThat(event.calculatedPriority()).isEqualTo(WorkOrderPriority.MEDIUM);
                    assertThat(event.score()).isEqualByComparingTo("2.95");
                    assertThat(event.removed()).isFalse();
                    assertThat(event.reason()).isEqualTo("Customer audit on Monday");
                    assertThat(event.overriddenBy()).isEqualTo(manager);
                });
        then(workOrders).should().override(workOrder, 4, WorkOrderPriority.HIGH);
        assertThat(storedOverrides()).containsExactly("HIGH MEDIUM Customer audit on Monday");
    }

    @Test
    void theBreakdownShowsEachFactorAndTheOverride() {
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);
        override(WorkOrderPriority.HIGH, "Customer audit on Monday");

        PriorityBreakdown breakdown = TenantContext.callAs(organization, () -> overrides.breakdown(workOrder));

        assertThat(breakdown.order().priority()).isEqualTo(WorkOrderPriority.HIGH);
        assertThat(breakdown.calculation().result().priority()).isEqualTo(WorkOrderPriority.MEDIUM);
        assertThat(breakdown.calculation().result().contributions().criticality()).isEqualByComparingTo("0.80");
        assertThat(breakdown.calculation().weights().safety()).isEqualByComparingTo("0.25");
        assertThat(breakdown.calculation().result().algorithmVersion()).isEqualTo("PRI-1.0");
        assertThat(breakdown.calculation().cause()).isEqualTo(AssessmentCause.WORK_ORDER_CREATED);
        assertThat(breakdown.override().priority()).isEqualTo(WorkOrderPriority.HIGH);
        assertThat(breakdown.override().reason()).isEqualTo("Customer audit on Monday");
        assertThat(breakdown.override().overriddenBy().fullName()).isEqualTo("Mia Manager");
    }

    @Test
    void anOverrideSurvivesRecalculationAndTheNewScoreIsStillStored() {
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);
        override(WorkOrderPriority.LOW, "Spare machine covers the line");

        // The equipment stops: urgency 5, 0.80 + 0.75 + 0.60 + 0.50 + 0.50 = 3.15, still Medium by score.
        assess(new PriorityFactors(4, 3, 3, 2, 5), AssessmentCause.EQUIPMENT_STATUS_CHANGED);

        then(workOrders).should().applyCalculated(workOrder, WorkOrderPriority.LOW, new BigDecimal("3.15"));
        assertThat(orderPriority.get()).isEqualTo(WorkOrderPriority.LOW);
        assertThat(jdbc.queryForList("""
                select score || ' ' || priority from priority_assessment
                where organization_id = ? and work_order_id = ? order by created_at, id""",
                String.class, organization, workOrder)).containsExactly("2.95 MEDIUM", "3.15 MEDIUM");
    }

    @Test
    void aHigherSafetyMinimumRaisesAnOverride() {
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);
        override(WorkOrderPriority.LOW, "Spare machine covers the line");

        // The manager confirms a serious safety risk (R = 4): at least High, whatever the override says.
        assess(new PriorityFactors(4, 3, 3, 4, 3), AssessmentCause.ASSESSMENT_CORRECTED);

        assertThat(orderPriority.get()).isEqualTo(WorkOrderPriority.HIGH);
        PriorityBreakdown breakdown = TenantContext.callAs(organization, () -> overrides.breakdown(workOrder));
        assertThat(breakdown.override().priority()).isEqualTo(WorkOrderPriority.LOW);
        assertThat(breakdown.order().priority()).isEqualTo(WorkOrderPriority.HIGH);
    }

    @Test
    void anOverrideNeverGoesBelowTheSafetyMinimum() {
        // R = 5 forces Critical.
        assess(new PriorityFactors(2, 2, 2, 5, 3), AssessmentCause.WORK_ORDER_CREATED);

        assertThatThrownBy(() -> override(WorkOrderPriority.HIGH, "Looks fine to me"))
                .isInstanceOfSatisfying(BusinessRuleException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(PriorityErrorCode.OVERRIDE_BELOW_SAFETY_MINIMUM));
        then(workOrders).should(never()).override(any(), anyLong(), any());
        assertThat(storedOverrides()).isEmpty();
    }

    @Test
    void aPrioritySetByHandCannotBeOverridden() {
        assertThatThrownBy(() -> override(WorkOrderPriority.HIGH, "Urgent"))
                .isInstanceOfSatisfying(BusinessRuleException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(PriorityErrorCode.PRIORITY_NOT_CALCULATED));
    }

    @Test
    void anUnknownOrderIsNotFound() {
        UUID unknown = UUID.randomUUID();
        given(workOrders.find(unknown)).willReturn(Optional.empty());

        assertThatThrownBy(() -> TenantContext.callAs(organization,
                () -> overrides.override(unknown, 1, WorkOrderPriority.HIGH, "Urgent")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> TenantContext.callAs(organization, () -> overrides.breakdown(unknown)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void removingTheOverrideBringsBackTheCalculatedPriority(ApplicationEvents events) {
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);
        override(WorkOrderPriority.CRITICAL, "Line 2 launch");

        PriorityBreakdown breakdown = TenantContext.callAs(organization,
                () -> overrides.removeOverride(workOrder, 4, null));

        assertThat(breakdown.override()).isNull();
        assertThat(orderPriority.get()).isEqualTo(WorkOrderPriority.MEDIUM);
        assertThat(storedOverrides()).containsExactly("CRITICAL MEDIUM Line 2 launch", "REMOVED CRITICAL -");
        assertThat(events.stream(PriorityOverridden.class)).last().satisfies(event -> {
            assertThat(event.removed()).isTrue();
            assertThat(event.previousPriority()).isEqualTo(WorkOrderPriority.CRITICAL);
            assertThat(event.priority()).isEqualTo(WorkOrderPriority.MEDIUM);
        });

        // Recalculations set the calculated class again.
        assess(new PriorityFactors(4, 3, 3, 2, 5), AssessmentCause.EQUIPMENT_STATUS_CHANGED);
        assertThat(orderPriority.get()).isEqualTo(WorkOrderPriority.MEDIUM);
    }

    @Test
    void thereIsNothingToRemoveWithoutAnOverride() {
        assess(new PriorityFactors(4, 3, 3, 2, 3), AssessmentCause.WORK_ORDER_CREATED);

        assertThatThrownBy(() -> TenantContext.callAs(organization,
                () -> overrides.removeOverride(workOrder, 4, null)))
                .isInstanceOfSatisfying(BusinessRuleException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(PriorityErrorCode.PRIORITY_NOT_OVERRIDDEN));
    }
}
