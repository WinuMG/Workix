package com.workix.equipment;

import java.util.UUID;

/**
 * Status changes of equipment that other modules cause (FR-02, FR-04, US-06.2). Each change publishes
 * {@link EquipmentStatusChanged}. Call it inside the organization's scope and the transaction of the change that
 * causes it.
 */
public interface EquipmentMaintenance {

    /**
     * Work started on the equipment: STOPPED equipment becomes UNDER_MAINTENANCE (FR-04). Equipment in any other
     * status is left as it is.
     *
     * @param reason kept with the status change, for example {@code "Work order WO-000042 started"}
     * @return {@code true} when the status changed
     * @throws com.workix.shared.error.NotFoundException when the equipment does not exist in the organization
     */
    boolean startMaintenance(UUID equipmentId, String reason);

    /**
     * Downtime began (US-06.2): RUNNING equipment becomes STOPPED. Equipment already stopped or under maintenance,
     * and retired equipment, is left as it is.
     *
     * @param reason kept with the status change, for example {@code "Breakdown FR-000042"}
     * @return {@code true} when the status changed
     * @throws com.workix.shared.error.NotFoundException when the equipment does not exist in the organization
     */
    boolean stop(UUID equipmentId, String reason);

    /**
     * Downtime ended (US-06.2): STOPPED or UNDER_MAINTENANCE equipment becomes RUNNING. Running and retired equipment
     * is left as it is.
     *
     * @param reason kept with the status change, for example {@code "Downtime ended"}
     * @return {@code true} when the status changed
     * @throws com.workix.shared.error.NotFoundException when the equipment does not exist in the organization
     */
    boolean resume(UUID equipmentId, String reason);
}
