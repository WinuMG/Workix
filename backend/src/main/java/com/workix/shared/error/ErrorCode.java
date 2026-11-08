package com.workix.shared.error;

/**
 * A stable, machine-readable error code returned as the {@code code} field of every Problem Details
 * response (for example {@code STOCK_INSUFFICIENT}).
 * <p>
 * Each module declares its own codes as an enum that implements this interface, so codes stay with the
 * module that owns the rule:
 * <pre>{@code
 * public enum InventoryErrorCode implements ErrorCode { STOCK_INSUFFICIENT, PART_INACTIVE }
 * }</pre>
 * Codes are part of the API contract: never rename or reuse one once it is released.
 */
public interface ErrorCode {

    /**
     * The code as sent to clients. Enums implement this automatically through {@link Enum#name()}.
     */
    String name();
}
