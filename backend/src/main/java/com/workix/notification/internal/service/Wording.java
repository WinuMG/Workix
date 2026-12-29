package com.workix.notification.internal.service;

import com.workix.equipment.EquipmentCatalog.EquipmentSummary;
import com.workix.workorder.WorkOrderPriority;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** How notifications and emails write things. */
final class Wording {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final int NOTE_LENGTH = 400;

    private Wording() {
    }

    static String day(LocalDate date) {
        return DAY.format(date);
    }

    static String label(EquipmentSummary machine) {
        return machine == null ? "equipment" : machine.assetCode() + " " + machine.name();
    }

    static String name(WorkOrderPriority priority) {
        String lower = priority.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /** {@code 2.500} becomes {@code 2.5}. */
    static String quantity(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    /** What somebody typed, cut so the message still fits. */
    static String note(String text) {
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= NOTE_LENGTH ? oneLine : oneLine.substring(0, NOTE_LENGTH - 1) + "…";
    }
}
