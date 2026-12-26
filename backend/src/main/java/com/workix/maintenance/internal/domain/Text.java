package com.workix.maintenance.internal.domain;

/** Free-text input as it is stored: trimmed, and empty text as {@code null}. */
public final class Text {

    private Text() {
    }

    public static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
