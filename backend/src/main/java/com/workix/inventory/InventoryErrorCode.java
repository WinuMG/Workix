package com.workix.inventory;

import com.workix.shared.error.ErrorCode;

/** Error codes of the inventory module. */
public enum InventoryErrorCode implements ErrorCode {

    /** 409: another part of the organization has this part number. */
    PART_NUMBER_TAKEN,
    /** 422: the part does not exist in the organization. */
    UNKNOWN_PART,
    /** 422: the part was deactivated; it gets no new stock or reservations. */
    PART_INACTIVE,
    /** 422: not enough stock is available (on hand and not reserved for other work orders). */
    STOCK_INSUFFICIENT,
    /** 422: more is given back than was issued and is still out. */
    RETURN_EXCEEDS_ISSUED,
    /** 422: more is released than is reserved. */
    RELEASE_EXCEEDS_RESERVED,
    /** 422: the work order does not exist in the organization. */
    UNKNOWN_WORK_ORDER,
    /** 422: the work order's status does not allow this parts change (for example issuing to a closed order). */
    WORK_ORDER_NOT_OPEN_FOR_PARTS,
    /** 422: a line with parts issued cannot be removed; return them instead. */
    PART_ALREADY_ISSUED,
    /** 422: the adjustment reason OTHER needs a note saying what happened. */
    ADJUSTMENT_NOTE_REQUIRED,
    /** 409: another supplier of the organization has this name. */
    SUPPLIER_NAME_TAKEN,
    /** 422: the supplier does not exist in the organization. */
    UNKNOWN_SUPPLIER,
    /** 422: the supplier was deactivated; nothing new is bought there. */
    SUPPLIER_INACTIVE,
    /** 422: a purchase request names the same part twice. */
    DUPLICATE_PART,
    /** 422: nobody decides about their own purchase request. */
    OWN_PURCHASE_REQUEST,
    /** 422: the line does not belong to the purchase request. */
    UNKNOWN_PURCHASE_REQUEST_LINE,
    /** 422: more arrived than is still on order. */
    RECEIPT_EXCEEDS_ORDER,
    /** 422: a request with goods outstanding is only closed with a reason. */
    CLOSING_REASON_REQUIRED
}
