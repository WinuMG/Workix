package com.workix.shared.error;

/**
 * The requested record does not exist <em>or belongs to another organization</em>. Both cases return 404 so
 * that a tenant cannot discover another tenant's record ids.
 */
public non-sealed class NotFoundException extends DomainException {

    public NotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    /**
     * @param resource user-facing resource name, for example {@code "Equipment"}
     * @param id       the id that was requested
     */
    public static NotFoundException of(String resource, Object id) {
        return new NotFoundException(CommonErrorCode.NOT_FOUND, resource + " " + id + " was not found.");
    }
}
