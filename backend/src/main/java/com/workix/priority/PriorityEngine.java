package com.workix.priority;

import java.util.UUID;

/**
 * The maintenance priority engine (FR-07): a weighted score of five ratings with the organization's weights, banded
 * into Low to Critical, with the mandatory safety overrides. Call it inside the organization's scope.
 */
public interface PriorityEngine {

    /** Calculates without storing anything, for example to create a work order with the right priority. */
    PriorityCalculation calculate(PriorityFactors factors);

    /**
     * Calculates the priority of a work order, stores the calculation (never changed afterwards), sets the class and
     * score on the order and announces {@link PriorityUpdated}. A finished order keeps its priority; the calculation
     * is still stored. An order whose priority a manager overrode (US-07.2) gets the new score but keeps the
     * overridden class, raised to the safety minimum when the new calculation has a higher one.
     *
     * @throws com.workix.shared.error.NotFoundException when the order does not exist in the organization
     */
    PriorityCalculation assessWorkOrder(UUID workOrderId, PriorityFactors factors, AssessmentCause cause);

    /** Why a work order's priority was calculated. */
    enum AssessmentCause {
        /** The order was just created (a breakdown report). */
        WORK_ORDER_CREATED,
        /** The maintenance manager corrected the reported severity, impact or safety risk. */
        ASSESSMENT_CORRECTED,
        /** The equipment stopped or restarted, which changes the urgency (US-07.1, sub-task 07.1.4). */
        EQUIPMENT_STATUS_CHANGED,
        /** The equipment's criticality was edited. */
        CRITICALITY_CHANGED,
        /** The daily check found that the due date came closer or passed, which changes the urgency. */
        DUE_DATE_APPROACHED
    }
}
