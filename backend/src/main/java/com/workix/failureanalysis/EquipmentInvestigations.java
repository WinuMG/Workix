package com.workix.failureanalysis;

import java.util.UUID;

/**
 * Opens investigations about a piece of equipment as a whole instead of one breakdown, for an accepted recommendation
 * (US-13.3): why it fails more often, takes longer to repair or costs too much. Such an investigation covers no
 * failure report, so no breakdown waits for it.
 */
public interface EquipmentInvestigations {

    /**
     * Opens one, due two weeks from today, in the current transaction.
     *
     * @param subject what is investigated, for example "Repairs take longer than before"; at most 200 characters
     * @return the new investigation's id
     */
    UUID open(UUID equipmentId, String subject, UUID recommendationId, UUID openedBy);
}
