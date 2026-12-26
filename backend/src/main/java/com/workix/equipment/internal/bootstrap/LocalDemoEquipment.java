package com.workix.equipment.internal.bootstrap;

import com.workix.equipment.Criticality;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentCategory;
import com.workix.equipment.internal.domain.EquipmentCategoryRepository;
import com.workix.equipment.internal.domain.EquipmentDetails;
import com.workix.equipment.internal.domain.EquipmentRepository;
import com.workix.equipment.internal.domain.MeterReading;
import com.workix.equipment.internal.domain.MeterReadingRepository;
import com.workix.organization.OrganizationStructure;
import com.workix.organization.OrganizationStructure.DepartmentView;
import com.workix.organization.OrganizationStructure.LocationView;
import com.workix.shared.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Local development only ({@code local} profile): gives the demo organization some equipment categories and
 * equipment to look at, when it has no equipment yet.
 */
@Component
@Profile("local")
@Order(20)
class LocalDemoEquipment implements ApplicationRunner {

    private final EquipmentRepository equipment;
    private final EquipmentCategoryRepository categories;
    private final MeterReadingRepository readings;
    private final OrganizationStructure structure;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final UUID organizationId;

    LocalDemoEquipment(EquipmentRepository equipment, EquipmentCategoryRepository categories,
            MeterReadingRepository readings, OrganizationStructure structure, TransactionTemplate tx, Clock clock,
            @Value("${workix.identity.demo.organization-id}") UUID organizationId) {
        this.equipment = equipment;
        this.categories = categories;
        this.readings = readings;
        this.structure = structure;
        this.tx = tx;
        this.clock = clock;
        this.organizationId = organizationId;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAs(organizationId, () -> tx.executeWithoutResult(status -> {
            if (equipment.count() > 0) {
                return;
            }
            Map<String, EquipmentCategory> kinds = new HashMap<>();
            for (String name : List.of("Hydraulic press", "Conveyor", "Air compressor", "CNC machine", "Pump")) {
                kinds.put(name, categories.save(new EquipmentCategory(name, null)));
            }
            UUID production = department("Production");
            UUID utilities = department("Utilities");
            UUID pressLine = location("Main plant / Press shop / Press line 1");
            UUID assemblyLine = location("Main plant / Assembly / Assembly line 1");
            UUID utilityRoom = location("Main plant / Utility room");

            add("PRS-01", "200 t hydraulic press", kinds.get("Hydraulic press"), "Schuler", "HPX-200", production,
                    pressLine, LocalDate.of(2021, 3, 1), Criticality.CRITICAL, new BigDecimal("4200.00"), "18250.0");
            add("PRS-02", "120 t hydraulic press", kinds.get("Hydraulic press"), "Schuler", "HPX-120", production,
                    pressLine, LocalDate.of(2022, 6, 15), Criticality.HIGH, null, "9640.0");
            add("CNV-01", "Press line conveyor", kinds.get("Conveyor"), "Interroll", "RollerDrive EC5000", production,
                    pressLine, LocalDate.of(2021, 3, 1), Criticality.MEDIUM, null, null);
            add("CNV-02", "Assembly belt conveyor", kinds.get("Conveyor"), "Interroll", "Belt BC-3", production,
                    assemblyLine, LocalDate.of(2023, 1, 10), Criticality.MEDIUM, null, null);
            add("CNC-01", "5-axis machining centre", kinds.get("CNC machine"), "DMG Mori", "DMU 65", production,
                    assemblyLine, LocalDate.of(2024, 9, 2), Criticality.HIGH, new BigDecimal("3100.00"), "5120.5");
            add("CMP-01", "Main air compressor", kinds.get("Air compressor"), "Atlas Copco", "GA 37", utilities,
                    utilityRoom, LocalDate.of(2020, 11, 20), Criticality.CRITICAL, null, "30410.0");
            add("PMP-01", "Cooling water pump", kinds.get("Pump"), "Grundfos", "CR 32", utilities, utilityRoom,
                    LocalDate.of(2019, 5, 5), Criticality.LOW, null, null);
            Equipment old = add("PMP-00", "Old cooling water pump", kinds.get("Pump"), "Grundfos", "CR 20",
                    utilities, utilityRoom, LocalDate.of(2012, 4, 1), Criticality.LOW, null, null);
            old.retire("Replaced by PMP-01", clock.instant());
            equipment.save(old);
        }));
    }

    private Equipment add(String assetCode, String name, EquipmentCategory category, String manufacturer,
            String model, UUID departmentId, UUID locationId, LocalDate installed, Criticality criticality,
            BigDecimal downtimeCostPerHour, String meterReading) {
        EquipmentDetails details = new EquipmentDetails(assetCode, name, null, category, manufacturer, model,
                "SN-" + assetCode.replace("-", "") + "-" + installed.getYear(), departmentId, locationId,
                installed.minusMonths(1), installed, installed.plusYears(3), criticality, downtimeCostPerHour);
        Equipment saved = equipment.save(
                new Equipment(details, meterReading == null ? null : new BigDecimal(meterReading)));
        if (meterReading != null) {
            addReadings(saved);
        }
        return saved;
    }

    /** Four weeks of weekly readings up to the current one: the equipment ran about 16 hours a day. */
    private void addReadings(Equipment item) {
        BigDecimal perWeek = new BigDecimal("112.0");
        MeterReading previous = null;
        for (int weeksAgo = 4; weeksAgo >= 0; weeksAgo--) {
            Instant readAt = clock.instant().truncatedTo(ChronoUnit.MICROS).minus(7L * weeksAgo, ChronoUnit.DAYS);
            BigDecimal reading = item.getCurrentMeterReading().subtract(perWeek.multiply(BigDecimal.valueOf(weeksAgo)));
            previous = readings.save(previous == null
                    ? MeterReading.first(item.getId(), readAt, reading, null, null)
                    : MeterReading.after(previous, readAt, reading, false, null, null));
        }
    }

    private UUID department(String name) {
        return structure.activeDepartments().stream()
                .filter(department -> department.name().equalsIgnoreCase(name))
                .map(DepartmentView::id)
                .findFirst()
                .orElse(null);
    }

    private UUID location(String path) {
        return structure.activeLocations().stream()
                .filter(location -> location.path().equalsIgnoreCase(path))
                .map(LocationView::id)
                .findFirst()
                .orElse(null);
    }
}
