package com.workix.equipment.internal.web;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentDowntimeCost.DowntimeCost;
import com.workix.equipment.EquipmentDowntimeCost.Source;
import com.workix.equipment.EquipmentStatus;
import com.workix.equipment.internal.domain.Equipment;
import com.workix.equipment.internal.domain.EquipmentCategory;
import com.workix.equipment.internal.domain.EquipmentComponent;
import com.workix.equipment.internal.domain.EquipmentComponent.ComponentDetails;
import com.workix.equipment.internal.service.EquipmentService.EquipmentInput;
import com.workix.equipment.internal.service.EquipmentService.EquipmentView;
import com.workix.equipment.internal.service.EquipmentService.Summary;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the equipment API (US-04.1). */
final class EquipmentDtos {

    private EquipmentDtos() {
    }

    private static final String ASSET_CODE_PATTERN = "^\\s*[A-Za-z0-9][A-Za-z0-9._/-]*\\s*$";
    private static final String ASSET_CODE_MESSAGE =
            "must start with a letter or digit and may only contain letters, digits, '.', '_', '/' and '-'";

    // --- Equipment ----------------------------------------------------------------------------------------------

    /**
     * @param assetCode           the organization's own reference, for example {@code PRS-01}; unique in the
     *                            organization and stored in upper case
     * @param downtimeCostPerHour empty: the department's rate applies, then the organization default
     * @param initialMeterReading the hour meter today, if the equipment has one
     */
    record CreateEquipmentRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = ASSET_CODE_PATTERN, message = ASSET_CODE_MESSAGE)
            String assetCode,
            @NotBlank @Size(max = 150) String name,
            @Size(max = 1000) String description,
            UUID categoryId,
            @Size(max = 100) String manufacturer,
            @Size(max = 100) String modelNumber,
            @Size(max = 100) String serialNumber,
            UUID departmentId,
            UUID locationId,
            LocalDate purchaseDate,
            LocalDate installationDate,
            LocalDate warrantyExpiry,
            @NotNull Criticality criticality,
            @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal downtimeCostPerHour,
            @DecimalMin("0.0") @Digits(integer = 11, fraction = 1) BigDecimal initialMeterReading) {

        EquipmentInput toInput() {
            return new EquipmentInput(assetCode, name, description, categoryId, manufacturer, modelNumber,
                    serialNumber, departmentId, locationId, purchaseDate, installationDate, warrantyExpiry,
                    criticality, downtimeCostPerHour, initialMeterReading);
        }
    }

    /** Replaces every editable value. The meter reading is not edited here: readings are recorded (US-04.3). */
    record UpdateEquipmentRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = ASSET_CODE_PATTERN, message = ASSET_CODE_MESSAGE)
            String assetCode,
            @NotBlank @Size(max = 150) String name,
            @Size(max = 1000) String description,
            UUID categoryId,
            @Size(max = 100) String manufacturer,
            @Size(max = 100) String modelNumber,
            @Size(max = 100) String serialNumber,
            UUID departmentId,
            UUID locationId,
            LocalDate purchaseDate,
            LocalDate installationDate,
            LocalDate warrantyExpiry,
            @NotNull Criticality criticality,
            @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal downtimeCostPerHour,
            @NotNull Long version) {

        EquipmentInput toInput() {
            return new EquipmentInput(assetCode, name, description, categoryId, manufacturer, modelNumber,
                    serialNumber, departmentId, locationId, purchaseDate, installationDate, warrantyExpiry,
                    criticality, downtimeCostPerHour, null);
        }
    }

    /** @param reason why it is retired, kept with the record (for example "Replaced by PRS-07") */
    record RetireEquipmentRequest(@NotBlank @Size(max = 500) String reason, @NotNull Long version) {
    }

    /**
     * @param status  any status but {@code RETIRED}, which has its own action
     * @param reason  why it was changed by hand, kept in the audit trail (for example "Restarted after night shift")
     */
    record ChangeStatusRequest(@NotNull EquipmentStatus status, @NotBlank @Size(max = 500) String reason,
            @NotNull Long version) {
    }

    record CategoryReference(UUID id, String name, boolean active) {
    }

    /** @param downtimeCostPerHour empty when the department uses the organization default */
    record DepartmentReference(UUID id, String name, BigDecimal downtimeCostPerHour, boolean active) {
    }

    /** @param path for example {@code "Main plant / Packaging / Line 2"} */
    record LocationReference(UUID id, String type, String path, boolean active) {
    }

    /**
     * @param perHour in the organization's currency
     * @param source  where it came from: the equipment, its department or the organization default
     */
    record DowntimeCostResponse(BigDecimal perHour, Source source) {

        static DowntimeCostResponse of(DowntimeCost cost) {
            return new DowntimeCostResponse(cost.perHour(), cost.source());
        }
    }

    /**
     * @param downtimeCostPerHour          the equipment's own rate; empty when it has none
     * @param effectiveDowntimeCostPerHour the rate that applies (FR-02): its own, its department's or the default
     */
    record EquipmentResponse(UUID id, String assetCode, String name, String description, CategoryReference category,
            String manufacturer, String modelNumber, String serialNumber, DepartmentReference department,
            LocationReference location, LocalDate purchaseDate, LocalDate installationDate, LocalDate warrantyExpiry,
            Criticality criticality, EquipmentStatus status, BigDecimal downtimeCostPerHour,
            DowntimeCostResponse effectiveDowntimeCostPerHour, BigDecimal currentMeterReading, Instant retiredAt,
            String retirementReason, Instant createdAt, Instant updatedAt, long version) {

        static EquipmentResponse of(EquipmentView view) {
            Equipment item = view.equipment();
            EquipmentCategory category = item.getCategory();
            return new EquipmentResponse(item.getId(), item.getAssetCode(), item.getName(), item.getDescription(),
                    category == null ? null
                            : new CategoryReference(category.getId(), category.getName(), category.isActive()),
                    item.getManufacturer(), item.getModelNumber(), item.getSerialNumber(),
                    view.department() == null ? null
                            : new DepartmentReference(view.department().id(), view.department().name(),
                                    view.department().downtimeCostPerHour(), view.department().active()),
                    view.location() == null ? null
                            : new LocationReference(view.location().id(), view.location().type(),
                                    view.location().path(), view.location().active()),
                    item.getPurchaseDate(), item.getInstallationDate(), item.getWarrantyExpiry(),
                    item.getCriticality(), item.getStatus(), item.getDowntimeCostPerHour(),
                    DowntimeCostResponse.of(view.downtimeCost()), item.getCurrentMeterReading(), item.getRetiredAt(),
                    item.getRetirementReason(), item.getCreatedAt(), item.getUpdatedAt(), item.getVersion());
        }
    }

    /**
     * @param byStatus          how much equipment is in each status, including zeros
     * @param criticalInService critical equipment that is not retired
     */
    record EquipmentSummaryResponse(long total, Map<EquipmentStatus, Long> byStatus, long criticalInService) {

        static EquipmentSummaryResponse of(Summary summary) {
            return new EquipmentSummaryResponse(summary.total(), summary.byStatus(), summary.criticalInService());
        }
    }

    // --- Categories ---------------------------------------------------------------------------------------------

    record CreateCategoryRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String description) {
    }

    record UpdateCategoryRequest(@NotBlank @Size(max = 100) String name, @Size(max = 500) String description,
            @NotNull Long version) {
    }

    /** For actions that only need the record's current version, such as deactivating it. */
    record VersionRequest(@NotNull Long version) {
    }

    record CategoryResponse(UUID id, String name, String description, boolean active, Instant createdAt,
            Instant updatedAt, long version) {

        static CategoryResponse of(EquipmentCategory category) {
            return new CategoryResponse(category.getId(), category.getName(), category.getDescription(),
                    category.isActive(), category.getCreatedAt(), category.getUpdatedAt(), category.getVersion());
        }
    }

    // --- Components ---------------------------------------------------------------------------------------------

    record CreateComponentRequest(@NotNull UUID equipmentId, @NotBlank @Size(max = 100) String name,
            @Size(max = 100) String manufacturer, @Size(max = 100) String partNumber,
            @Size(max = 100) String serialNumber, @Size(max = 500) String description) {

        ComponentDetails toDetails() {
            return new ComponentDetails(name, manufacturer, partNumber, serialNumber, description);
        }
    }

    /** The equipment a component belongs to cannot change. */
    record UpdateComponentRequest(@NotBlank @Size(max = 100) String name, @Size(max = 100) String manufacturer,
            @Size(max = 100) String partNumber, @Size(max = 100) String serialNumber,
            @Size(max = 500) String description, @NotNull Long version) {

        ComponentDetails toDetails() {
            return new ComponentDetails(name, manufacturer, partNumber, serialNumber, description);
        }
    }

    record ComponentResponse(UUID id, UUID equipmentId, String name, String manufacturer, String partNumber,
            String serialNumber, String description, boolean active, Instant createdAt, Instant updatedAt,
            long version) {

        static ComponentResponse of(EquipmentComponent component) {
            return new ComponentResponse(component.getId(), component.getEquipmentId(), component.getName(),
                    component.getManufacturer(), component.getPartNumber(), component.getSerialNumber(),
                    component.getDescription(), component.isActive(), component.getCreatedAt(),
                    component.getUpdatedAt(), component.getVersion());
        }
    }
}
