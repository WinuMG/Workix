package com.workix.inventory.internal.domain;

/** Optional text as it is stored: trimmed, and nothing instead of blank. */
public final class Text {

    private Text() {
    }

    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
