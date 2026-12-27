package com.workix.inventory.internal.bootstrap;

import com.workix.inventory.internal.domain.PartDetails;
import com.workix.inventory.internal.domain.SparePart;
import com.workix.inventory.internal.domain.SparePartRepository;
import com.workix.inventory.internal.domain.StockMovement;
import com.workix.inventory.internal.domain.StockMovementRepository;
import com.workix.shared.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Local development only ({@code local} profile): gives the demo organization a small parts store, with one part
 * below its minimum stock and one out of stock (a critical spare), when it has no parts yet.
 */
@Component
@Profile("local")
@Order(30)
class LocalDemoParts implements ApplicationRunner {

    private final SparePartRepository parts;
    private final StockMovementRepository movements;
    private final TransactionTemplate tx;
    private final UUID organizationId;

    LocalDemoParts(SparePartRepository parts, StockMovementRepository movements, TransactionTemplate tx,
            @Value("${workix.identity.demo.organization-id}") UUID organizationId) {
        this.parts = parts;
        this.movements = movements;
        this.tx = tx;
        this.organizationId = organizationId;
    }

    private record DemoPart(String number, String name, String category, String unit, String bin, String minimum,
            String onHand, String unitCost, boolean critical) {
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(organizationId, () -> tx.executeWithoutResult(status -> {
            if (parts.count() > 0) {
                return;
            }
            List.of(
                    new DemoPart("BRG-6204-2RS", "Deep groove ball bearing 6204-2RS", "Bearings", "EA", "A-01-03",
                            "10", "24", "6.85", true),
                    new DemoPart("BLT-SPA-1250", "V-belt SPA 1250", "Belts", "EA", "A-02-01", "4", "3", "14.20", false),
                    new DemoPart("FLT-HYD-10M", "Hydraulic return filter 10 micron", "Filters", "EA", "B-01-02",
                            "2", "6", "38.50", false),
                    new DemoPart("OIL-ISO-VG46", "Hydraulic oil ISO VG 46", "Lubricants", "L", "C-04-01", "40",
                            "180", "3.10", false),
                    new DemoPart("SEAL-KIT-CYL63", "Cylinder seal kit 63 mm", "Seals", "SET", "B-03-05", "2", "0",
                            "0", true))
                    .forEach(this::create);
        }));
    }

    private void create(DemoPart demo) {
        SparePart part = parts.saveAndFlush(new SparePart(new PartDetails(demo.number(), demo.name(), null,
                demo.category(), demo.unit(), demo.bin(), new BigDecimal(demo.minimum()), null, true,
                demo.critical())));
        BigDecimal onHand = new BigDecimal(demo.onHand());
        if (onHand.signum() > 0) {
            BigDecimal unitCost = new BigDecimal(demo.unitCost());
            part.receive(onHand, unitCost);
            movements.save(StockMovement.receipt(part, onHand, unitCost, null, "Opening balance", null));
        }
    }
}
