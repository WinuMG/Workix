package com.workix.shared.error;

/**
 * The client edited an older copy of a record that has since been changed (409 {@code STALE_VERSION}).
 * The client should reload the record and apply its change again.
 */
public class StaleVersionException extends ConflictException {

    public StaleVersionException(String resource, Object id) {
        super(CommonErrorCode.STALE_VERSION,
                resource + " " + id + " was changed by someone else. Reload it and try again.");
    }
}
