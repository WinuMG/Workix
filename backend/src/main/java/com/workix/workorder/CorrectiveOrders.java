package com.workix.workorder;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Read access to the current organization's corrective work orders for the recommendation rules (US-13.3). Cancelled
 * orders never count: nothing had to be repaired.
 */
public interface CorrectiveOrders {

    /** The equipment for which at least {@code count} corrective orders were created since then. */
    Set<UUID> equipmentWithAtLeast(int count, Instant since);

    /** The corrective orders created for the equipment in {@code [from, to)}, newest first. */
    List<CorrectiveOrder> between(UUID equipmentId, Instant from, Instant to);

    /** @param numberLabel for example {@code WO-000042} */
    record CorrectiveOrder(UUID id, String numberLabel, String title, Instant createdAt) {
    }
}
