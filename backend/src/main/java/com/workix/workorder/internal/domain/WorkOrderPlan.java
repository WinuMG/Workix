package com.workix.workorder.internal.domain;

import com.workix.workorder.WorkOrderPriority;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * What is planned for a work order before the work starts: what to do, how urgent it is, by when, and the task
 * checklist (FR-04). Text is trimmed; blank optional text and blank checklist lines are dropped.
 *
 * @param maintenanceInstructions how to do the work (US-05.1, sub-task 05.1.6)
 * @param estimatedMinutes        how long the work is expected to take; empty when nobody estimated it
 * @param tasks                   the checklist, in order
 */
public record WorkOrderPlan(String title, String description, String maintenanceInstructions,
        WorkOrderPriority priority, LocalDate dueDate, Integer estimatedMinutes, List<String> tasks) {

    public WorkOrderPlan {
        title = Objects.requireNonNull(Text.blankToNull(title), "title");
        description = Text.blankToNull(description);
        maintenanceInstructions = Text.blankToNull(maintenanceInstructions);
        Objects.requireNonNull(priority, "priority");
        if (estimatedMinutes != null && estimatedMinutes <= 0) {
            throw new IllegalArgumentException("estimatedMinutes must be positive");
        }
        tasks = tasks == null ? List.of() : tasks.stream().map(Text::blankToNull).filter(Objects::nonNull).toList();
    }
}
