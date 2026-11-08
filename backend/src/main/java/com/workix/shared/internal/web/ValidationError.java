package com.workix.shared.internal.web;

/**
 * One entry of the {@code errors} list in a 400 {@code VALIDATION_FAILED} response.
 *
 * @param field   the invalid field or parameter (for example {@code assetCode}); {@code null} for
 *                object-level errors that do not belong to a single field
 * @param message user-facing description of the problem
 */
record ValidationError(String field, String message) {
}
