package com.workix.organization.internal.service;

/** Escaping for user text inside a SQL {@code LIKE} pattern, so {@code %} and {@code _} match literally. */
final class Like {

    static final char ESCAPE = '\\';

    private Like() {
    }

    static String escape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
