package com.workix.recommendation;

import com.workix.shared.error.ErrorCode;

/** Error codes of the recommendation module. */
public enum RecommendationErrorCode implements ErrorCode {

    /** 422: rejecting needs a reason. */
    REASON_REQUIRED,
    /** 422: the problem was solved in the meantime, so there is nothing left to start. */
    PROBLEM_ALREADY_SOLVED,
    /** 422: the effect of the recommendation has not been measured yet, so there is no result to confirm. */
    REVIEW_NOT_READY
}
