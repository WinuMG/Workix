package com.workix.equipment;

import com.workix.shared.error.ErrorCode;

/**
 * Error codes of the equipment module.
 */
public enum EquipmentErrorCode implements ErrorCode {

    /** 409: the organization already has equipment with this asset code. */
    ASSET_CODE_TAKEN,
    /** 409: the organization already has an equipment category with this name. */
    CATEGORY_NAME_TAKEN,
    /** 422: retired equipment is read-only. */
    EQUIPMENT_RETIRED,
    /** 422: the category does not exist in the organization. */
    UNKNOWN_CATEGORY,
    /** 422: new equipment cannot be put in a deactivated category. */
    CATEGORY_INACTIVE,
    /** 422: the department does not exist in the organization. */
    UNKNOWN_DEPARTMENT,
    /** 422: new equipment cannot be assigned to a deactivated department. */
    DEPARTMENT_INACTIVE,
    /** 422: the location does not exist in the organization. */
    UNKNOWN_LOCATION,
    /** 422: new equipment cannot be placed in a deactivated location. */
    LOCATION_INACTIVE,
    /** 422: the installation date is before the purchase date. */
    INSTALLED_BEFORE_PURCHASE,
    /** 409: the equipment already has a component with this name. */
    COMPONENT_NAME_TAKEN,
    /** 422: the equipment does not exist in the organization (when adding a component to it). */
    UNKNOWN_EQUIPMENT,
    /** 422: this status cannot be set by hand; {@code RETIRED} has its own action. */
    STATUS_NOT_SETTABLE,
    /** 422: the meter reading is lower than the previous one and is not marked as a meter replacement. */
    METER_READING_TOO_LOW,
    /** 422: a reading taken at the same time or later is already recorded. */
    METER_READING_NOT_AFTER_PREVIOUS,
    /** 422: the meter cannot have been read in the future. */
    METER_READ_IN_FUTURE
}
