package com.workix.workorder.internal.service;

import com.workix.equipment.EquipmentCatalog;
import com.workix.equipment.EquipmentMaintenance;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.UserDirectory;
import com.workix.organization.OrganizationSettingsLookup;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.UnfinishedWorkOrders;
import com.workix.workorder.UnfinishedWorkOrders.UnfinishedWorkOrder;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The unfinished work orders the priority engine recalculates (US-07.1, sub-task 07.1.4): only orders still to be
 * done, only the organization's own, by equipment or by due date.
 */
@WorkixModuleTest
class UnfinishedWorkOrdersIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    EquipmentCatalog equipmentCatalog;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    EquipmentMaintenance equipmentMaintenance;

    @MockitoBean
    OrganizationSettingsLookup settings;

    @Autowired
    UnfinishedWorkOrders unfinished;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID press;
    UUID pump;
    int number;

    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        press = equipment(organization, "PRS");
        pump = equipment(organization, "PMP");
        number = 0;
    }

    UUID equipment(UUID owner, String prefix) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Machine', 'HIGH')""",
                id, owner, prefix + "-" + id.toString().substring(0, 8).toUpperCase());
        return id;
    }

    UUID order(UUID owner, UUID equipmentId, String type, String status, LocalDate dueDate) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority, status, due_date, cancelled_at, cancellation_reason)
                values (?, now(), now(), ?, ?, 'Work', ?, 'MANUAL', ?, 'LOW', ?, ?,
                        case when ? = 'CANCELLED' then now() end, case when ? = 'CANCELLED' then 'Not needed' end)""",
                id, owner, ++number, type, equipmentId, status, dueDate, status, status);
        return id;
    }

    @Test
    void findsTheUnfinishedOrdersOfOneEquipment() {
        UUID open = order(organization, press, "CORRECTIVE", "OPEN", null);
        UUID planned = order(organization, press, "PREVENTIVE", "OPEN", LocalDate.of(2026, 11, 30));
        order(organization, press, "CORRECTIVE", "CANCELLED", null);
        order(organization, pump, "CORRECTIVE", "OPEN", null);

        assertThat(TenantContext.callAs(organization, () -> unfinished.forEquipment(press)))
                .containsExactly(
                        new UnfinishedWorkOrder(open, press, WorkOrderType.CORRECTIVE, null),
                        new UnfinishedWorkOrder(planned, press, WorkOrderType.PREVENTIVE, LocalDate.of(2026, 11, 30)));
    }

    @Test
    void findsTheUnfinishedOrdersDueByADateInTheOrganizationOnly() {
        UUID due = order(organization, press, "PREVENTIVE", "OPEN", LocalDate.of(2026, 11, 27));
        order(organization, press, "PREVENTIVE", "OPEN", LocalDate.of(2026, 11, 28));
        order(organization, press, "PREVENTIVE", "OPEN", null);
        order(organization, press, "PREVENTIVE", "CANCELLED", LocalDate.of(2026, 11, 20));
        UUID other = UUID.randomUUID();
        order(other, equipment(other, "OTH"), "PREVENTIVE", "OPEN", LocalDate.of(2026, 11, 20));

        assertThat(TenantContext.callAs(organization, () -> unfinished.dueOnOrBefore(LocalDate.of(2026, 11, 27))))
                .extracting(UnfinishedWorkOrder::id)
                .containsExactly(due);
    }
}
