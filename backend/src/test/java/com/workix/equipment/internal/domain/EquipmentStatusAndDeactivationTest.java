package com.workix.equipment.internal.domain;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.internal.domain.EquipmentComponent.ComponentDetails;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of manual status changes and of deactivating categories and components (US-04.4). */
class EquipmentStatusAndDeactivationTest {

    static Equipment press() {
        return new Equipment(new EquipmentDetails("PRS-01", "Press", null, null, null, null, null, null, null, null,
                null, null, Criticality.HIGH, null), null);
    }

    @Test
    void statusCanBeSetToAnyStatusButRetired() {
        Equipment press = press();

        press.changeStatus(EquipmentStatus.STOPPED);
        assertThat(press.getStatus()).isEqualTo(EquipmentStatus.STOPPED);
        press.changeStatus(EquipmentStatus.UNDER_MAINTENANCE);
        assertThat(press.getStatus()).isEqualTo(EquipmentStatus.UNDER_MAINTENANCE);
        press.changeStatus(EquipmentStatus.RUNNING);
        assertThat(press.getStatus()).isEqualTo(EquipmentStatus.RUNNING);

        assertThatThrownBy(() -> press.changeStatus(EquipmentStatus.RETIRED))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(EquipmentErrorCode.STATUS_NOT_SETTABLE));
        assertThat(press.getStatus()).isEqualTo(EquipmentStatus.RUNNING);
    }

    @Test
    void settingTheCurrentStatusIsRejected() {
        Equipment press = press();

        assertThatThrownBy(() -> press.changeStatus(EquipmentStatus.RUNNING))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void retiredEquipmentKeepsItsStatus() {
        Equipment press = press();
        press.retire("Replaced", Instant.parse("2026-11-16T08:00:00Z"));

        assertThatThrownBy(() -> press.changeStatus(EquipmentStatus.RUNNING))
                .isInstanceOfSatisfying(BusinessRuleException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(EquipmentErrorCode.EQUIPMENT_RETIRED));
        assertThat(press.getStatus()).isEqualTo(EquipmentStatus.RETIRED);
    }

    @Test
    void categoriesAreDeactivatedAndReactivatedOnce() {
        EquipmentCategory category = new EquipmentCategory(" Presses ", " ");
        assertThat(category.getName()).isEqualTo("Presses");
        assertThat(category.getDescription()).isNull();

        category.deactivate();
        assertThat(category.isActive()).isFalse();
        assertThatThrownBy(category::deactivate).isInstanceOf(InvalidStateTransitionException.class);
        category.activate();
        assertThat(category.isActive()).isTrue();
        assertThatThrownBy(category::activate).isInstanceOf(InvalidStateTransitionException.class);

        category.change(" Hydraulic presses ", "200 t and up");
        assertThat(category.getName()).isEqualTo("Hydraulic presses");
        assertThat(category.getDescription()).isEqualTo("200 t and up");
    }

    @Test
    void componentsAreTrimmedAndDeactivatedOnce() {
        EquipmentComponent pump = new EquipmentComponent(UUID.randomUUID(),
                new ComponentDetails(" Main pump ", " Bosch ", "", null, null));
        assertThat(pump.getName()).isEqualTo("Main pump");
        assertThat(pump.getManufacturer()).isEqualTo("Bosch");
        assertThat(pump.getPartNumber()).isNull();
        assertThat(pump.isActive()).isTrue();

        pump.deactivate();
        assertThat(pump.isActive()).isFalse();
        assertThatThrownBy(pump::deactivate).isInstanceOf(InvalidStateTransitionException.class);
        pump.activate();
        assertThat(pump.isActive()).isTrue();
    }
}
