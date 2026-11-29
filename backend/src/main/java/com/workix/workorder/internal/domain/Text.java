package com.workix.workorder.internal.domain;

/** Small text clean-ups applied before values are stored. */
public final class Text {

    private Text() {
    }

    /** Trimmed text, or {@code null} for blank text. */
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
