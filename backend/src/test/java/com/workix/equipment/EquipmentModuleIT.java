package com.workix.equipment;

import com.workix.equipment.internal.service.EquipmentCategoryService;
import com.workix.equipment.internal.service.EquipmentService;
import com.workix.equipment.internal.service.EquipmentService.EquipmentInput;
import com.workix.equipment.internal.service.EquipmentService.EquipmentView;
import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.organization.OrganizationStructure;
import com.workix.shared.error.StaleVersionException;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.mockito.BDDMockito.given;

/**
 * Module test of equipment (sub-task 01.3.4): the module starts on its own (identity and organization are replaced
 * by mocks of their public interfaces) and publishes {@link EquipmentStatusChanged} when equipment is retired or its
 * status is changed by hand (US-04.4), and nothing when the change is refused. The detailed rules are in {@code EquipmentRegistryIT}.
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
    EquipmentCategoryService categories;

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
    void refusedChangePublishesNothing(ApplicationEvents events) {
        assertThatThrownBy(() -> TenantContext.runAs(organization, () -> equipment.retire(
                press.equipment().getId(), press.equipment().getVersion() + 1, "Replaced")))
                .isInstanceOf(StaleVersionException.class);

        assertThat(events.stream(EquipmentStatusChanged.class)).isEmpty();
    }
}
