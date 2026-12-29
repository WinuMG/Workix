package com.workix.inventory;

import com.workix.identity.CurrentUser;
import com.workix.identity.CurrentUserProvider;
import com.workix.identity.Permission;
import com.workix.identity.UserDirectory;
import com.workix.inventory.internal.domain.AdjustmentReason;
import com.workix.inventory.internal.domain.SupplierDetails;
import com.workix.inventory.internal.service.SparePartService.Adjustment;
import com.workix.inventory.internal.service.SparePartService;
import com.workix.inventory.internal.service.SupplierService;
import com.workix.inventory.internal.service.WorkOrderPartService;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.WorkixModuleTest;
import com.workix.workorder.IssuedParts.OutstandingPart;
import com.workix.workorder.IssuedParts;
import com.workix.workorder.MaintenanceCompleted;
import com.workix.workorder.WorkOrderDirectory;
import com.workix.workorder.WorkOrderSource;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderStatusChanged;
import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * Module test of inventory (US-09.2): when a work order is closed or cancelled, what is still reserved for it becomes
 * available again, and the work order module learns which issued parts are still out; suppliers and purchase requests
 * are announced (US-09.3, US-09.4). The other modules are mocks of
 * their public interfaces; the API rules are in {@code SparePartsIT} and {@code WorkOrderPartsIT}.
 */
@WorkixModuleTest
@RecordApplicationEvents
class InventoryModuleIT {

    @MockitoBean
    CurrentUserProvider currentUser;

    @MockitoBean
    UserDirectory users;

    @MockitoBean
    WorkOrderDirectory workOrders;

    @Autowired
    IssuedParts issuedParts;

    @Autowired
    SparePartService spareParts;

    @Autowired
    WorkOrderPartService workOrderParts;

    @Autowired
    CriticalSpares criticalSpares;

    @Autowired
    SupplierService suppliers;

    @Autowired
    DraftPurchaseRequests purchaseRequests;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    ApplicationEvents recorded;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UUID workOrder;
    UUID part;
    UUID line;

    /** A part with 5 on hand, 2 of them reserved for a work order that also has 1 issued. */
    @BeforeEach
    void setUp() {
        organization = UUID.randomUUID();
        UUID equipment = UUID.randomUUID();
        jdbc.update("""
                insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, criticality)
                values (?, now(), now(), ?, ?, 'Press', 'HIGH')""", equipment, organization,
                "PRS-" + equipment.toString().substring(0, 8).toUpperCase(Locale.ROOT));
        workOrder = UUID.randomUUID();
        jdbc.update("""
                insert into work_order (id, created_at, updated_at, organization_id, number, title, type, source,
                                        equipment_id, priority)
                values (?, now(), now(), ?, 1, 'Repair', 'CORRECTIVE', 'MANUAL', ?, 'HIGH')""",
                workOrder, organization, equipment);
        part = UUID.randomUUID();
        jdbc.update("""
                insert into spare_part (id, created_at, updated_at, organization_id, part_number, name, unit,
                                        quantity_on_hand, quantity_reserved, average_unit_cost)
                values (?, now(), now(), ?, 'BRG-6204', 'Ball bearing', 'EA', 5, 2, 10)""", part, organization);
        line = UUID.randomUUID();
        jdbc.update("""
                insert into work_order_part (id, created_at, updated_at, organization_id, work_order_id, part_id,
                                             quantity_required, quantity_reserved, quantity_issued, issued_cost)
                values (?, now(), now(), ?, ?, ?, 3, 2, 1, 10)""", line, organization, workOrder, part);
    }

    BigDecimal reserved() {
        return jdbc.queryForObject("""
                select l.quantity_reserved + p.quantity_reserved from work_order_part l
                join spare_part p on p.id = l.part_id where l.id = ?""", BigDecimal.class, line);
    }

    @Test
    void closingAWorkOrderReleasesWhatIsStillReserved(Scenario scenario) {
        Instant now = Instant.now();
        scenario.publish(new MaintenanceCompleted(UUID.randomUUID(), organization, workOrder, 1,
                        WorkOrderType.CORRECTIVE, WorkOrderSource.MANUAL, UUID.randomUUID(), null, null, now, now,
                        UUID.randomUUID()))
                .andWaitForStateChange(this::reserved, total -> total.signum() == 0)
                .andVerify(total -> assertThat(total).isZero());
    }

    @Test
    void cancellingAWorkOrderReleasesWhatIsStillReserved(Scenario scenario) {
        scenario.publish(new WorkOrderStatusChanged(UUID.randomUUID(), organization, workOrder,
                        WorkOrderStatus.ON_HOLD, WorkOrderStatus.CANCELLED, UUID.randomUUID(), "Not needed",
                        Instant.now()))
                .andWaitForStateChange(this::reserved, total -> total.signum() == 0)
                .andVerify(total -> assertThat(total).isZero());
        // Released once: a redelivered event finds nothing left to release.
        assertThat(jdbc.queryForObject("select quantity_on_hand from spare_part where id = ?", BigDecimal.class,
                part)).isEqualByComparingTo("5");
    }

    @Test
    void issuedPartsThatAreStillOutAreReported() {
        assertThat(TenantContext.callAs(organization, () -> issuedParts.outstanding(workOrder)))
                .containsExactly(new OutstandingPart("BRG-6204", "Ball bearing", new BigDecimal("1.000"), "EA"));

        jdbc.update("update work_order_part set quantity_returned = 1 where id = ?", line);
        assertThat(TenantContext.callAs(organization, () -> issuedParts.outstanding(workOrder))).isEmpty();
    }

    /** Only for critical spares, each time one falls below its minimum or is back (US-13.1). */
    @Test
    void aCriticalSpareCrossingItsMinimumIsAnnouncedBothWays() {
        jdbc.update("update spare_part set minimum_stock = 3, critical = true where id = ?", part);
        assertThat(TenantContext.callAs(organization, criticalSpares::belowMinimum)).as("3 available").isEmpty();
        jdbc.update("update spare_part set minimum_stock = 4 where id = ?", part);
        assertThat(TenantContext.callAs(organization, criticalSpares::belowMinimum)).singleElement()
                .satisfies(spare -> assertThat(spare.available()).isEqualByComparingTo("3"));

        TenantContext.runAs(organization, () -> workOrderParts.releaseAll(workOrder));
        assertThat(recorded.stream(CriticalStockChanged.class).filter(event -> event.partId().equals(part)))
                .singleElement().satisfies(event -> assertThat(event.belowMinimum()).isFalse());
    }

    void movement(String type, int quantity, int after, String at) {
        jdbc.update("""
                insert into stock_movement (id, created_at, organization_id, part_id, type, quantity, unit_cost,
                                            quantity_after, average_cost_after, adjustment_reason)
                values (gen_random_uuid(), ?, ?, ?, ?, ?, 10, ?, 10, ?)""", OffsetDateTime.parse(at), organization,
                part, type, quantity, after, type.equals("ADJUSTMENT") ? "DAMAGED" : null);
    }

    /** Counted from the ledger, at the end of each day; the days before the part existed do not count (US-13.4). */
    @Test
    void theDaysACriticalSpareWasBelowItsMinimumAreCounted() {
        jdbc.update("""
                update spare_part set minimum_stock = 4, critical = true, created_at = '2026-01-10T08:00:00Z'
                where id = ?""", part);
        movement("RECEIPT", 6, 6, "2026-01-10T08:00:00Z");
        movement("ADJUSTMENT", -3, 3, "2026-01-12T08:00:00Z");
        movement("RECEIPT", 2, 5, "2026-01-15T08:00:00Z");

        TenantContext.runAs(organization, () -> {
            assertThat(criticalSpares.daysBelowMinimum(part, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                    ZoneOffset.UTC)).as("12, 13 and 14 January").isEqualTo(3);
            assertThat(criticalSpares.daysBelowMinimum(part, LocalDate.of(2026, 1, 14), LocalDate.of(2026, 1, 31),
                    ZoneOffset.UTC)).isEqualTo(1);
            assertThat(criticalSpares.find(part)).get()
                    .satisfies(spare -> assertThat(spare.toOrder()).as("4 minus 3 available").isEqualByComparingTo("1"));
        });
    }

    /** A logged-in inventory manager who exists in the database. */
    CurrentUser storekeeper() {
        CurrentUser storekeeper = new CurrentUser(UUID.randomUUID(), organization, "store@example.com",
                Set.of(Permission.INVENTORY_MANAGE, Permission.PURCHASE_REQUEST_CREATE));
        jdbc.update("""
                insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
                values (?, now(), now(), ?, ?, 'not-a-hash', 'Sam Store')""", storekeeper.userId(), organization,
                storekeeper.userId() + "@example.com");
        given(currentUser.require()).willReturn(storekeeper);
        return storekeeper;
    }

    @Test
    void aSupplierIsAnnounced(Scenario scenario) {
        CurrentUser storekeeper = storekeeper();
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> suppliers.create(new SupplierDetails(
                            "Bearings & Co", null, null, null, null, null)));
                })
                .andWaitForEventOfType(SupplierChanged.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.change()).isEqualTo(SupplierChanged.Change.CREATED);
                    assertThat(event.name()).isEqualTo("Bearings & Co");
                    assertThat(event.changedBy()).isEqualTo(storekeeper.userId());
                });
    }

    /** For an accepted recommendation (US-13.3): drafted once, and the open one is used while it lasts. */
    @Test
    void aPurchaseRequestIsDraftedOncePerPartAndAnnounced(Scenario scenario) {
        CurrentUser storekeeper = storekeeper();
        UUID[] drafted = new UUID[1];
        scenario.stimulate((tx, events) -> {
                    drafted[0] = draft(tx, storekeeper.userId());
                    return drafted[0];
                })
                .andWaitForEventOfType(PurchaseRequestStatusChanged.class)
                .matching(event -> event.organizationId().equals(organization))
                .toArriveAndVerify(event -> {
                    assertThat(event.purchaseRequestId()).isEqualTo(drafted[0]);
                    assertThat(event.number()).isEqualTo(1);
                    assertThat(event.previousStatus()).isNull();
                    assertThat(event.newStatus()).isEqualTo(PurchaseRequestStatus.DRAFT);
                    assertThat(event.requestedBy()).isEqualTo(storekeeper.userId());
                });

        assertThat(draft(transactions, storekeeper.userId())).as("already asked for").isEqualTo(drafted[0]);
        TenantContext.runAs(organization, () -> assertThat(purchaseRequests.findAll(Set.of(drafted[0], part)))
                .containsOnlyKeys(drafted[0]).hasEntrySatisfying(drafted[0], summary -> {
                    assertThat(summary.numberLabel()).isEqualTo("PR-000001");
                    assertThat(summary.withdrawn()).isFalse();
                }));
        assertThat(recorded.stream(PurchaseRequestStatusChanged.class)
                .filter(event -> event.organizationId().equals(organization))).hasSize(1);
    }

    UUID draft(TransactionOperations tx, UUID by) {
        return TenantContext.callAs(organization, () -> tx.execute(status ->
                purchaseRequests.create(part, BigDecimal.TEN, "Only 3 EA available", by)));
    }

    /** Specification 8.3: announced when available stock falls to the reorder level, and only then. */
    @Test
    void crossingTheReorderLevelPublishesStockBelowMinimum(Scenario scenario) {
        jdbc.update("update spare_part set minimum_stock = 2 where id = ?", part);
        storekeeper();

        // 5 on hand, 2 reserved: taking one away leaves 2 available.
        scenario.stimulate((tx, events) -> {
                    return TenantContext.callAs(organization, () -> spareParts.adjust(part, new Adjustment(
                            new BigDecimal("-1"), AdjustmentReason.DAMAGED, null, null)));
                })
                .andWaitForEventOfType(StockBelowMinimum.class)
                .matching(event -> event.partId().equals(part))
                .toArriveAndVerify(event -> {
                    assertThat(event.organizationId()).isEqualTo(organization);
                    assertThat(event.partNumber()).isEqualTo("BRG-6204");
                    assertThat(event.available()).isEqualByComparingTo("2");
                    assertThat(event.minimumStock()).isEqualByComparingTo("2");
                });

        // Already low: another loss is not announced again.
        TenantContext.runAs(organization, () -> spareParts.adjust(part, new Adjustment(new BigDecimal("-1"),
                AdjustmentReason.LOST, null, null)));
        assertThat(recorded.stream(StockBelowMinimum.class).filter(event -> event.partId().equals(part))).hasSize(1);
    }
}
