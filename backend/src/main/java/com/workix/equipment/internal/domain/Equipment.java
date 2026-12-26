package com.workix.equipment.internal.domain;

import com.workix.equipment.Criticality;
import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.EquipmentStatus;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * One machine or asset of the factory: the central record every work order, breakdown and downtime event refers to
 * (FR-02, US-04.1). Never deleted. Retiring it keeps its history and makes it read-only, and retired equipment
 * cannot receive new work orders or schedules.
 */
@Entity
@Table(name = "equipment")
public class Equipment extends OrganizationOwnedEntity {

    @Column(name = "asset_code", nullable = false, length = 40)
    private String assetCode;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 1000)
    private String description;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id")
    private EquipmentCategory category;

    @Column(name = "manufacturer", length = 100)
    private String manufacturer;

    @Column(name = "model_number", length = 100)
    private String modelNumber;

    @Column(name = "serial_number", length = 100)
    private String serialNumber;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "location_id")
    private UUID locationId;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "installation_date")
    private LocalDate installationDate;

    @Column(name = "warranty_expiry")
    private LocalDate warrantyExpiry;

    @Enumerated(EnumType.STRING)
    @Column(name = "criticality", nullable = false, length = 10)
    private Criticality criticality;

    /** Filled by the database from {@code criticality}; only used to sort in the natural order. */
    @Column(name = "criticality_rank", insertable = false, updatable = false)
    private Short criticalityRank;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EquipmentStatus status = EquipmentStatus.RUNNING;

    @Column(name = "downtime_cost_per_hour", precision = 14, scale = 2)
    private BigDecimal downtimeCostPerHour;

    @Column(name = "current_meter_reading", precision = 12, scale = 1)
    private BigDecimal currentMeterReading;

    @Column(name = "retired_at")
    private Instant retiredAt;

    @Column(name = "retirement_reason", length = 500)
    private String retirementReason;

    protected Equipment() {
    }

    /** New equipment is running. {@code initialMeterReading} is the hour meter today, if it has one. */
    public Equipment(EquipmentDetails details, BigDecimal initialMeterReading) {
        apply(details);
        this.currentMeterReading = initialMeterReading;
    }

    /** @throws BusinessRuleException {@code EQUIPMENT_RETIRED} for retired equipment, which is read-only */
    public void change(EquipmentDetails details) {
        requireNotRetired("edit");
        apply(details);
    }

    /** @throws InvalidStateTransitionException when it is already retired */
    public void retire(String reason, Instant at) {
        if (status == EquipmentStatus.RETIRED) {
            throw new InvalidStateTransitionException("equipment", status, "retire");
        }
        status = EquipmentStatus.RETIRED;
        retiredAt = Objects.requireNonNull(at, "at");
        retirementReason = Text.blankToNull(reason);
    }

    /**
     * Work started on stopped equipment: it is now under maintenance (FR-04).
     *
     * @return {@code false} when the equipment was not stopped and nothing changed
     */
    public boolean startMaintenance() {
        if (status != EquipmentStatus.STOPPED) {
            return false;
        }
        status = EquipmentStatus.UNDER_MAINTENANCE;
        return true;
    }

    /**
     * A person with {@code EQUIPMENT_MANAGE} sets the status by hand (US-04.4), for example to correct it after a
     * restart nobody recorded. Retiring has its own action ({@link #retire}), because it also makes the equipment
     * read-only.
     *
     * @throws BusinessRuleException            {@code EQUIPMENT_RETIRED} for retired equipment, and
     *                                          {@code STATUS_NOT_SETTABLE} when {@code target} is {@code RETIRED}
     * @throws InvalidStateTransitionException when the equipment already has that status
     */
    public void changeStatus(EquipmentStatus target) {
        Objects.requireNonNull(target, "target");
        requireNotRetired("change the status of");
        if (target == EquipmentStatus.RETIRED) {
            throw new BusinessRuleException(EquipmentErrorCode.STATUS_NOT_SETTABLE,
                    "Equipment is retired with the retire action, which also records why.");
        }
        if (status == target) {
            throw new InvalidStateTransitionException("equipment", status, "set status " + target + " on");
        }
        status = target;
    }

    /**
     * Downtime began (US-06.2): running equipment is now stopped. Equipment already stopped or under maintenance
     * stays as it is.
     *
     * @return {@code false} when the equipment was not running and nothing changed
     */
    public boolean stop() {
        if (status != EquipmentStatus.RUNNING) {
            return false;
        }
        status = EquipmentStatus.STOPPED;
        return true;
    }

    /**
     * Downtime ended (US-06.2): stopped equipment, or equipment under maintenance, runs again.
     *
     * @return {@code false} when the equipment was running or retired and nothing changed
     */
    public boolean resume() {
        if (status != EquipmentStatus.STOPPED && status != EquipmentStatus.UNDER_MAINTENANCE) {
            return false;
        }
        status = EquipmentStatus.RUNNING;
        return true;
    }

    /**
     * The hour meter was read (US-04.3); {@link MeterReading} checks the value against the previous reading.
     *
     * @throws BusinessRuleException {@code EQUIPMENT_RETIRED} for retired equipment
     */
    public void recordMeterReading(BigDecimal reading) {
        requireNotRetired("record a meter reading for");
        currentMeterReading = Objects.requireNonNull(reading, "reading");
    }

    public boolean isRetired() {
        return status == EquipmentStatus.RETIRED;
    }

    private void requireNotRetired(String action) {
        if (isRetired()) {
            throw new BusinessRuleException(EquipmentErrorCode.EQUIPMENT_RETIRED,
                    "Equipment " + assetCode + " is retired and cannot be changed (tried to " + action + " it).");
        }
    }

    private void apply(EquipmentDetails details) {
        assetCode = details.assetCode();
        name = details.name();
        description = details.description();
        category = details.category();
        manufacturer = details.manufacturer();
        modelNumber = details.modelNumber();
        serialNumber = details.serialNumber();
        departmentId = details.departmentId();
        locationId = details.locationId();
        purchaseDate = details.purchaseDate();
        installationDate = details.installationDate();
        warrantyExpiry = details.warrantyExpiry();
        criticality = details.criticality();
        downtimeCostPerHour = details.downtimeCostPerHour();
    }

    public String getAssetCode() {
        return assetCode;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public EquipmentCategory getCategory() {
        return category;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public String getModelNumber() {
        return modelNumber;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public UUID getDepartmentId() {
        return departmentId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public LocalDate getPurchaseDate() {
        return purchaseDate;
    }

    public LocalDate getInstallationDate() {
        return installationDate;
    }

    public LocalDate getWarrantyExpiry() {
        return warrantyExpiry;
    }

    public Criticality getCriticality() {
        return criticality;
    }

    public EquipmentStatus getStatus() {
        return status;
    }

    public BigDecimal getDowntimeCostPerHour() {
        return downtimeCostPerHour;
    }

    public BigDecimal getCurrentMeterReading() {
        return currentMeterReading;
    }

    public Instant getRetiredAt() {
        return retiredAt;
    }

    public String getRetirementReason() {
        return retirementReason;
    }
}
