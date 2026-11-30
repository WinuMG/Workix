package com.workix.priority;

import com.workix.workorder.WorkOrderType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** The maintenance urgency rating U of FR-07. */
class UrgencyTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 2);

    static int preventive(int daysUntilDue) {
        return Urgency.rating(WorkOrderType.PREVENTIVE, TODAY.plusDays(daysUntilDue), false, TODAY);
    }

    @Test
    void stoppedEquipmentIsTheMostUrgent() {
        assertThat(Urgency.rating(WorkOrderType.CORRECTIVE, null, true, TODAY)).isEqualTo(5);
        assertThat(Urgency.rating(WorkOrderType.PREVENTIVE, TODAY.minusDays(3), true, TODAY)).isEqualTo(5);
    }

    @Test
    void preventiveWorkByDueDate() {
        assertThat(preventive(-1)).isEqualTo(4);
        assertThat(preventive(0)).isEqualTo(3);
        assertThat(preventive(2)).isEqualTo(3);
        assertThat(preventive(3)).isEqualTo(2);
        assertThat(preventive(7)).isEqualTo(2);
        assertThat(preventive(8)).isEqualTo(1);
        assertThat(Urgency.rating(WorkOrderType.PREVENTIVE, null, false, TODAY)).isEqualTo(1);
    }

    @Test
    void correctiveWorkOnRunningEquipmentIsThree() {
        assertThat(Urgency.rating(WorkOrderType.CORRECTIVE, null, false, TODAY)).isEqualTo(3);
        assertThat(Urgency.rating(WorkOrderType.CORRECTIVE, TODAY.plusDays(30), false, TODAY)).isEqualTo(3);
        assertThat(Urgency.rating(WorkOrderType.CORRECTIVE, TODAY.minusDays(1), false, TODAY)).isEqualTo(4);
    }
}
