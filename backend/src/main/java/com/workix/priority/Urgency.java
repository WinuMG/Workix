package com.workix.priority;

import com.workix.workorder.WorkOrderType;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * The maintenance urgency rating U of FR-07, calculated from the due date and the equipment:
 * <ul>
 *   <li>5: the equipment is stopped</li>
 *   <li>4: overdue</li>
 *   <li>3: due within 2 days, or corrective work on running equipment</li>
 *   <li>2: due within 7 days</li>
 *   <li>1: due in more than 7 days (or no due date)</li>
 * </ul>
 * The highest rule that applies wins.
 */
public final class Urgency {

    private Urgency() {
    }

    /**
     * @param dueDate the work order's due date; {@code null} when it has none
     * @param today   the organization's current date
     */
    public static int rating(WorkOrderType type, LocalDate dueDate, boolean equipmentStopped, LocalDate today) {
        if (equipmentStopped) {
            return 5;
        }
        long daysLeft = dueDate == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(today, dueDate);
        if (daysLeft < 0) {
            return 4;
        }
        if (daysLeft <= 2 || type == WorkOrderType.CORRECTIVE) {
            return 3;
        }
        if (daysLeft <= 7) {
            return 2;
        }
        return 1;
    }
}
