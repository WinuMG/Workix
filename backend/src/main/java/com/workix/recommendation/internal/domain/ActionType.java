package com.workix.recommendation.internal.domain;

/** What an accepted recommendation leads to (US-13.2). */
public enum ActionType {
    WORK_ORDER,
    INVESTIGATION,
    /** A draft for the spare part that is short (US-13.3). */
    PURCHASE_REQUEST
}
