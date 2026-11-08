package com.workix.shared.error;

/**
 * Error codes that are not specific to any business module.
 */
public enum CommonErrorCode implements ErrorCode {

    /** 400: request body or parameters failed Bean Validation; see the {@code errors} list. */
    VALIDATION_FAILED,
    /** 400: request could not be read (malformed JSON, wrong type, missing parameter). */
    MALFORMED_REQUEST,
    /** 400: the {@code sort} parameter names a property that cannot be sorted on. */
    INVALID_SORT_PROPERTY,
    /** 401: no valid access token. */
    AUTHENTICATION_REQUIRED,
    /** 403: authenticated, but the user lacks the required permission. */
    ACCESS_DENIED,
    /** 404: the record does not exist, or belongs to another organization. */
    NOT_FOUND,
    /** 405 */
    METHOD_NOT_ALLOWED,
    /** 406 */
    NOT_ACCEPTABLE,
    /** 415 */
    UNSUPPORTED_MEDIA_TYPE,
    /** 409: the record was changed by someone else since it was read (optimistic lock). */
    STALE_VERSION,
    /** 409: the requested lifecycle transition is not allowed from the current state. */
    INVALID_STATE_TRANSITION,
    /** 409: the change conflicts with existing data (for example a unique value already in use). */
    DATA_CONFLICT,
    /** 422: a business rule was broken; modules normally use a more specific code. */
    BUSINESS_RULE_VIOLATION,
    /** Any other 4xx rejected by the framework (for example payload too large). */
    REQUEST_REJECTED,
    /** 500 */
    INTERNAL_ERROR
}
