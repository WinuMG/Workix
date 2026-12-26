package com.workix.equipment;

import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.service.EquipmentCategoryService;
import com.workix.equipment.internal.service.EquipmentService;
import com.workix.equipment.internal.service.EquipmentService.EquipmentInput;
import com.workix.equipment.internal.service.EquipmentService.EquipmentView;
import com.workix.equipment.internal.service.MeterReadingService;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.organization.OrganizationStructure;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;

/**
 * Module test of equipment (sub-task 01.3.4): the module starts on its own (identity and organization are replaced
 * by mocks of their public interfaces) and publishes {@link EquipmentStatusChanged} when equipment is retired, its
 * status is changed by hand (US-04.4), or it is stopped or restarted by downtime, and nothing when the change is
 * refused. The detailed rules are in {@code EquipmentRegistryIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class EquipmentModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    OrganizationStructure structure;

    @Autowired
    EquipmentService equipment;

    @Autowired
    MeterReadingService readings;

    @MockitoBean
    UserDirectory users;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EquipmentCategoryService categories;

    @Autowired
    EquipmentMaintenance maintenance;

    UUID organization;
    UUID manager;
    EquipmentView press;

    @BeforeEach
    void registerEquipment() {
        organization = UUID.randomUUID();
        manager = UUID.randomUUID();
        CurrentUser user = new CurrentUser(manager, organization, "manager@example.com",
                EnumSet.allOf(Permission.class));
        given(currentUser.require()).willReturn(user);
        given(currentUser.current()).willReturn(Optional.of(user));
        given(structure.defaultDowntimeCostPerHour()).willReturn(BigDecimal.ZERO);
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'x', 'Mia Manager')""",
                manager, organization, "manager-" + manager + "@example.com");
        press = TenantContext.callAs(organization, () -> {
            UUID category = categories.create("Presses " + organization, "Hydraulic presses").getId();
            return equipment.create(new EquipmentInput("PR-" + organization.toString().substring(0, 8),
                    "Hydraulic press", null, category, null, null, null, null, null, null, null, null,
                    Criticality.HIGH, null, null));
        });
    }

    @Test
    void retiringEquipmentPublishesEquipmentStatusChanged(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> equipment.retire(press.equipment().getId(),
                            press.equipment().getVersion(), "Replaced by a new press"));
                })
                .andWaitForEventOfType(EquipmentStatusChanged.class)
                .matching(event -> event.equipmentId().equals(press.equipment().getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousStatus()).isEqualTo(press.equipment().getStatus());
                    assertThat(event.newStatus()).isEqualTo(EquipmentStatus.RETIRED);
                    assertThat(event.changedBy()).isEqualTo(manager);
                    assertThat(event.reason()).isEqualTo("Replaced by a new press");
                });
    }

    @Test
    void changingTheStatusByHandPublishesEquipmentStatusChanged(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> equipment.changeStatus(press.equipment().getId(),
                            press.equipment().getVersion(), EquipmentStatus.STOPPED, "Hydraulic leak"));
                })
                .andWaitForEventOfType(EquipmentStatusChanged.class)
                .matching(event -> event.equipmentId().equals(press.equipment().getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousStatus()).isEqualTo(EquipmentStatus.RUNNING);
                    assertThat(event.newStatus()).isEqualTo(EquipmentStatus.STOPPED);
                    assertThat(event.changedBy()).isEqualTo(manager);
                    assertThat(event.reason()).isEqualTo("Hydraulic leak");
                });
    }

    @Test
    void downtimeStopsAndRestartsEquipment(ApplicationEvents events) {
        UUID id = press.equipment().getId();

        assertThat(TenantContext.callAs(organization, () -> maintenance.stop(id, "Breakdown FR-000001"))).isTrue();
        assertThat(TenantContext.callAs(organization, () -> maintenance.stop(id, "Again"))).isFalse();
        assertThat(TenantContext.callAs(organization, () -> maintenance.startMaintenance(id, "WO-000001 started")))
                .isTrue();
        assertThat(TenantContext.callAs(organization, () -> maintenance.resume(id, "Downtime ended"))).isTrue();
        assertThat(TenantContext.callAs(organization, () -> maintenance.resume(id, "Again"))).isFalse();

        assertThat(events.stream(EquipmentStatusChanged.class))
                .extracting(EquipmentStatusChanged::previousStatus, EquipmentStatusChanged::newStatus,
                        EquipmentStatusChanged::reason)
                .containsExactly(
                        tuple(EquipmentStatus.RUNNING, EquipmentStatus.STOPPED, "Breakdown FR-000001"),
                        tuple(EquipmentStatus.STOPPED, EquipmentStatus.UNDER_MAINTENANCE, "WO-000001 started"),
                        tuple(EquipmentStatus.UNDER_MAINTENANCE, EquipmentStatus.RUNNING, "Downtime ended"));
        assertThat(TenantContext.callAs(organization, () -> equipment.get(id).equipment().getStatus()))
                .isEqualTo(EquipmentStatus.RUNNING);
    }

    @Test
    void retiredEquipmentNeitherStopsNorRestarts() {
        UUID id = press.equipment().getId();
        TenantContext.runAs(organization, () -> equipment.retire(id, press.equipment().getVersion(), "Scrapped"));

        assertThat(TenantContext.callAs(organization, () -> maintenance.stop(id, "Breakdown"))).isFalse();
        assertThat(TenantContext.callAs(organization, () -> maintenance.resume(id, "Downtime ended"))).isFalse();
    }

    @Test
    void refusedChangePublishesNothing(ApplicationEvents events) {
        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> equipment.retire(
                press.equipment().getId(), press.equipment().getVersion() + 1, "Replaced")))
                .isInstanceOf(StaleVersionException.class);

        assertThat(events.stream(EquipmentStatusChanged.class)).isEmpty();
    }

    @Test
    void recordingAMeterReadingPublishesMeterReadingRecorded(Scenario scenario) {
        UUID id = press.equipment().getId();
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization,
                            () -> readings.record(id, new BigDecimal("120.5"), null, false, null));
                })
                .andWaitForEventOfType(MeterReadingRecorded.class)
                .matching(event -> event.equipmentId().equals(id))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousReading()).isNull();
                    assertThat(event.reading()).isEqualByComparingTo("120.5");
                    assertThat(event.meterReplaced()).isFalse();
                    assertThat(event.recordedBy()).isEqualTo(manager);
                });
    }

    // US-07.1: editing the criticality publishes EquipmentCriticalityChanged, and other edits do not.

    EquipmentInput edited(Criticality criticality, String name) {
        Equipment item = press.equipment();
        return new EquipmentInput(item.getAssetCode(), name, null, item.getCategory().getId(), null, null, null, null,
                null, null, null, null, criticality, null, null);
    }

    @Test
    void changingTheCriticalityPublishesEquipmentCriticalityChanged(Scenario scenario) {
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> equipment.update(press.equipment().getId(),
                            press.equipment().getVersion(), edited(Criticality.CRITICAL, "Hydraulic press")));
                })
                .andWaitForEventOfType(EquipmentCriticalityChanged.class)
                .matching(event -> event.equipmentId().equals(press.equipment().getId()))
                .toArriveAndVerify(event -> {
                    assertThat(event.eventId()).isNotNull();
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.previousCriticality()).isEqualTo(Criticality.HIGH);
                    assertThat(event.newCriticality()).isEqualTo(Criticality.CRITICAL);
                    assertThat(event.changedBy()).isEqualTo(manager);
                });
    }

    @Test
    void otherEditsPublishNoCriticalityChange(ApplicationEvents events) {
        TenantContext.runAs(organization, () -> equipment.update(press.equipment().getId(),
                press.equipment().getVersion(), edited(Criticality.HIGH, "Renamed press")));

        assertThat(events.stream(EquipmentCriticalityChanged.class)).isEmpty();
    }
}
