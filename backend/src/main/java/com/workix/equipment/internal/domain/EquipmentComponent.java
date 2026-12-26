package com.workix.equipment.internal.domain;

import com.workix.shared.error.InvalidStateTransitionException;
import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * A part of a piece of equipment that can fail on its own, for example "Main hydraulic pump" of a press (US-04.4).
 * A breakdown report can name the component that failed. Never deleted, because breakdown reports refer to it:
 * deactivated instead, and a deactivated component stays visible in history but cannot be named in new reports.
 */
@Entity
@Table(name = "equipment_component")
public class EquipmentComponent extends OrganizationOwnedEntity {

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "manufacturer", length = 100)
    private String manufacturer;

    @Column(name = "part_number", length = 100)
    private String partNumber;

    @Column(name = "serial_number", length = 100)
    private String serialNumber;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected EquipmentComponent() {
    }

    public EquipmentComponent(UUID equipmentId, ComponentDetails details) {
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        apply(details);
    }

    /** What a user can edit on a component; text is trimmed and blanks become empty. */
    public record ComponentDetails(String name, String manufacturer, String partNumber, String serialNumber,
            String description) {

        public ComponentDetails {
            name = Objects.requireNonNull(name, "name").trim();
            manufacturer = Text.blankToNull(manufacturer);
            partNumber = Text.blankToNull(partNumber);
            serialNumber = Text.blankToNull(serialNumber);
            description = Text.blankToNull(description);
        }
    }

    public void change(ComponentDetails details) {
        apply(details);
    }

    /** @throws InvalidStateTransitionException when it is already deactivated */
    public void deactivate() {
        if (!active) {
            throw new InvalidStateTransitionException("equipment component", "INACTIVE", "deactivate");
        }
        active = false;
    }

    /** @throws InvalidStateTransitionException when it is already active */
    public void activate() {
        if (active) {
            throw new InvalidStateTransitionException("equipment component", "ACTIVE", "activate");
        }
        active = true;
    }

    private void apply(ComponentDetails details) {
        name = details.name();
        manufacturer = details.manufacturer();
        partNumber = details.partNumber();
        serialNumber = details.serialNumber();
        description = details.description();
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public String getName() {
        return name;
    }

    public String getManufacturer() {
        return manufacturer;
    }

    public String getPartNumber() {
        return partNumber;
    }

    public String getSerialNumber() {
        return serialNumber;
    }

    public String getDescription() {
        return description;
    }

    public boolean isActive() {
        return active;
    }
}
