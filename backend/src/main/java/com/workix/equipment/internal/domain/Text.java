package com.workix.equipment.internal.domain;

import java.util.Locale;

/** Small text clean-ups applied before values are stored. */
public final class Text {

    private Text() {
    }

    /** Trimmed text, or {@code null} for blank text. */
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Asset codes are compared and stored in upper case, so "prs-01" and "PRS-01" are the same code. */
    public static String normalizeAssetCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
