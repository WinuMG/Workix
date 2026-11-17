package com.workix.equipment.internal.domain;

import com.workix.equipment.Criticality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything about a piece of equipment that people type in (FR-02). The service has checked that the category,
 * department and location belong to the organization.
 *
 * @param departmentId        a department of the organization module, or {@code null}
 * @param locationId          a location (site, area or production line) of the organization module, or {@code null}
 * @param downtimeCostPerHour {@code null}: the department's rate applies, then the organization default
 */
public record EquipmentDetails(String assetCode, String name, String description, EquipmentCategory category,
        String manufacturer, String modelNumber, String serialNumber, UUID departmentId, UUID locationId,
        LocalDate purchaseDate, LocalDate installationDate, LocalDate warrantyExpiry, Criticality criticality,
        BigDecimal downtimeCostPerHour) {

    public EquipmentDetails {
        assetCode = Text.normalizeAssetCode(Objects.requireNonNull(assetCode, "assetCode"));
        name = Objects.requireNonNull(name, "name").trim();
        description = Text.blankToNull(description);
        manufacturer = Text.blankToNull(manufacturer);
        modelNumber = Text.blankToNull(modelNumber);
        serialNumber = Text.blankToNull(serialNumber);
        Objects.requireNonNull(criticality, "criticality");
    }
}
