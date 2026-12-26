package com.workix.priority.internal;

import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.organization.OrganizationDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.organization.OrganizationSettingsLookup.PriorityWeights;
import com.workix.priority.PriorityEngine;
import com.workix.priority.PriorityEngine.AssessmentCause;
import com.workix.priority.PriorityFactors;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.UnfinishedWorkOrders.UnfinishedWorkOrder;
import com.workix.workorder.WorkOrderPriorities;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.times;

/**
 * The hourly due-date job of US-07.1 (sub-task 07.1.4) against the database: it goes through every organization,
 * stores the higher urgency of an overdue order once, and a later run the same day stores nothing.
 */
@WorkixModuleTest
class PriorityRecalculationJobIT {

    /** The job reads "today" from the clock; tests set it. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-11-20T02:30:00Z"));
        }
    }

    @MockitoBean
    OrganizationSettingsLookup settings;

    @MockitoBean
    OrganizationDirectory organizations;

    @MockitoBean
    WorkOrderPriorities workOrders;

    @MockitoBean
    UnfinishedWorkOrders unfinished;

    /** Overrides (US-07.2) name who made them; these tests make none. */
    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @Autowired
    PriorityRecalculationJob job;

    @Autowired
    PriorityEngine engine;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID workOrder;
    UUID equipment;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        clock.set(Instant.parse("2026-11-20T02:30:00Z"));
        given(settings.timeZone()).willReturn(ZoneId.of("Asia/Colombo"));
        given(settings.priorityWeights()).willReturn(new PriorityWeights(new BigDecimal("0.20"),
                new BigDecimal("0.25"), new BigDecimal("0.20"), new BigDecimal("0.25"), new BigDecimal("0.10")));
        given(workOrders.applyCalculated(any(), any(), any())).willReturn(true);
        given(organizations.organizationIds()).willReturn(List.of(organization));
        equipment = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Compressor', 'MEDIUM')""",
                equipment, organization, "CMP-" + equipment.toString().substring(0, 8).toUpperCase());
        workOrder = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority, due_date)
                values (?, now(), now(), ?, 1, 'Service', 'PREVENTIVE', 'MANUAL', ?, 'LOW', '2026-11-19')""",
                workOrder, organization, equipment);
    }

    @Test
    void anOverdueOrderGetsTheOverdueUrgencyOnce() {
        TenantContext.runAs(organization, () -> engine.assessWorkOrder(workOrder, new PriorityFactors(3, 1, 2, 1, 2),
                AssessmentCause.WORK_ORDER_CREATED));
        given(unfinished.dueOnOrBefore(any())).willReturn(List.of(new UnfinishedWorkOrder(workOrder, equipment,
                WorkOrderType.PREVENTIVE, LocalDate.of(2026, 11, 19))));

        job.recalculateApproachingDueDates();
        // The next hourly run. The lock is held for at least a minute, so two servers never both run the job;
        // ending it stands for the hour going by. ShedLock keeps its times in UTC.
        jdbc.update("update shedlock set lock_until = timezone('utc', now()) - interval '1 hour' where name = ?",
                PriorityRecalculationJob.LOCK_NAME);
        job.recalculateApproachingDueDates();

        then(unfinished).should(times(2)).dueOnOrBefore(LocalDate.of(2026, 11, 27));
        assertThat(jdbc.queryForList("""
                select cause || ' ' || rating_urgency from priority_assessment
                where organization_id = ? and work_order_id = ? order by created_at, id""",
                String.class, organization, workOrder))
                .containsExactly("WORK_ORDER_CREATED 2", "DUE_DATE_APPROACHED 4");
    }
}
