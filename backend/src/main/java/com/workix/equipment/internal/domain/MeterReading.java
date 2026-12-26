package com.workix.equipment.internal.domain;

import com.workix.equipment.EquipmentErrorCode;
import com.workix.equipment.MeterPoint;
import com.workix.shared.error.BusinessRuleException;
import com.workix.shared.tenant.OrganizationOwnedRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What an hour meter showed at one moment (US-04.3, FR-02a). Append-only: a wrong reading stays in the history.
 * {@code runningHours} adds up the hours of all meters the equipment has had, so replacing a meter loses nothing.
 */
@Entity
@Table(name = "meter_reading")
public class MeterReading extends OrganizationOwnedRecord {

    @Column(name = "equipment_id", nullable = false, updatable = false)
    private UUID equipmentId;

    @Column(name = "read_at", nullable = false, updatable = false)
    private Instant readAt;

    @Column(name = "reading", nullable = false, precision = 12, scale = 1, updatable = false)
    private BigDecimal reading;

    @Column(name = "running_hours", nullable = false, precision = 14, scale = 1, updatable = false)
    private BigDecimal runningHours;

    @Column(name = "meter_replaced", nullable = false, updatable = false)
    private boolean meterReplaced;

    @Column(name = "note", length = 500, updatable = false)
    private String note;

    @Column(name = "recorded_by", updatable = false)
    private UUID recordedBy;

    protected MeterReading() {
    }

    private MeterReading(UUID equipmentId, Instant readAt, BigDecimal reading, BigDecimal runningHours,
            boolean meterReplaced, String note, UUID recordedBy) {
        this.equipmentId = Objects.requireNonNull(equipmentId, "equipmentId");
        this.readAt = Objects.requireNonNull(readAt, "readAt");
        this.reading = Objects.requireNonNull(reading, "reading");
        this.runningHours = runningHours;
        this.meterReplaced = meterReplaced;
        this.note = Text.blankToNull(note);
        this.recordedBy = recordedBy;
    }

    /** The first reading of equipment that had none. */
    public static MeterReading first(UUID equipmentId, Instant readAt, BigDecimal reading, String note,
            UUID recordedBy) {
        return new MeterReading(equipmentId, readAt, reading, reading, false, note, recordedBy);
    }

    /**
     * The reading that follows {@code previous}. With {@code meterReplaced} it is the first one of a new meter: the
     * running hours carry on from the old meter's last reading, because nobody knows what it ran after that.
     *
     * @throws BusinessRuleException {@code METER_READING_NOT_AFTER_PREVIOUS} when the meter was read at or before the
     *                               previous reading's time, or {@code METER_READING_TOO_LOW} when it is lower and
     *                               the meter was not replaced
     */
    public static MeterReading after(MeterReading previous, Instant readAt, BigDecimal reading, boolean meterReplaced,
            String note, UUID recordedBy) {
        if (!readAt.isAfter(previous.readAt)) {
            throw new BusinessRuleException(EquipmentErrorCode.METER_READING_NOT_AFTER_PREVIOUS,
                    "A newer reading is already recorded, so this one cannot be added before it.");
        }
        BigDecimal ran = meterReplaced ? BigDecimal.ZERO : reading.subtract(previous.reading);
        if (ran.signum() < 0) {
            throw new BusinessRuleException(EquipmentErrorCode.METER_READING_TOO_LOW,
                    "The reading " + reading.toPlainString() + " is lower than the previous one ("
                            + previous.reading.toPlainString() + "). Mark it as a meter replacement if the equipment "
                            + "has a new meter.");
        }
        return new MeterReading(previous.equipmentId, readAt, reading, previous.runningHours.add(ran), meterReplaced,
                note, recordedBy);
    }

    public MeterPoint toPoint() {
        return new MeterPoint(readAt, reading, runningHours);
    }

    public UUID getEquipmentId() {
        return equipmentId;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public BigDecimal getReading() {
        return reading;
    }

    public BigDecimal getRunningHours() {
        return runningHours;
    }

    public boolean isMeterReplaced() {
        return meterReplaced;
    }

    public String getNote() {
        return note;
    }

    public UUID getRecordedBy() {
        return recordedBy;
    }
}
