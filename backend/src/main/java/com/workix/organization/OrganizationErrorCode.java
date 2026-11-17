package com.workix.organization;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the organization module: departments, locations and organization settings.
 */
public enum OrganizationErrorCode implements ErrorCode {

    /** 409: the organization already has a department with this name. */
    DEPARTMENT_NAME_TAKEN,
    /** 409: the organization already has a department with this code. */
    DEPARTMENT_CODE_TAKEN,
    /** 409: the parent location (or, for sites, the organization) already has a location with this name. */
    LOCATION_NAME_TAKEN,
    /** 422: a site has no parent, an area's parent must be a site and a production line's parent an area. */
    INVALID_LOCATION_PARENT,
    /** 422: a location cannot be added to or activated under a deactivated parent. */
    LOCATION_PARENT_INACTIVE,
    /** 422: a location with active child locations cannot be deactivated. */
    LOCATION_HAS_ACTIVE_CHILDREN,
    /** 422: the five priority weights must add up to exactly 1.00. */
    PRIORITY_WEIGHTS_MUST_TOTAL_ONE
}
