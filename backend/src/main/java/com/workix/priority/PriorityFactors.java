package com.workix.priority;

/**
 * The five ratings of the priority formula (FR-07), each 1 to 5:
 * {@code P = wC·C + wS·S + wI·I + wR·R + wU·U}.
 *
 * @param criticality C, from the equipment record (Low 1, Medium 3, High 4, Critical 5)
 * @param severity    S, from the failure report (preventive orders use 1)
 * @param impact      I, production impact from the failure report (preventive orders use 2, or 4 with a line
 *                    shutdown)
 * @param safetyRisk  R, entered by the reporter and confirmed by the maintenance manager
 * @param urgency     U, calculated with {@link Urgency#rating}
 */
public record PriorityFactors(int criticality, int severity, int impact, int safetyRisk, int urgency) {

    public PriorityFactors {
        check("criticality", criticality);
        check("severity", severity);
        check("impact", impact);
        check("safetyRisk", safetyRisk);
        check("urgency", urgency);
    }

    private static void check(String name, int rating) {
        if (rating < 1 || rating > 5) {
            throw new IllegalArgumentException(name + " must be from 1 to 5, was " + rating);
        }
    }
}
