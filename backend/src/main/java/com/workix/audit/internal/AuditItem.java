package com.workix.audit.internal;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The record an audit entry is about, the way people know it (US-14.2): {@code WO-000012}, an asset code, a role or a
 * schedule's title. The trail holds ids only, but the entries of a record carry these in their details, at the latest
 * the one written when it was created, so other modules need not be asked.
 */
final class AuditItem {

    /** The detail that names a record of each type. Users are named by the user directory. */
    static final Map<String, String> NAMING_DETAIL = Map.ofEntries(
            Map.entry("REPORT_EXPORT", "report"),
            Map.entry("WORK_ORDER", "number"),
            Map.entry("FAILURE_REPORT", "number"),
            Map.entry("INVESTIGATION", "number"),
            Map.entry("EQUIPMENT", "assetCode"),
            Map.entry("ROLE", "roleCode"),
            Map.entry("MAINTENANCE_SCHEDULE", "title"),
            Map.entry("MAINTENANCE_TEAM", "teamName"),
            Map.entry("RECOMMENDATION", "number"),
            Map.entry("PURCHASE_REQUEST", "number"),
            Map.entry("SUPPLIER", "supplierName"));

    private static final Map<String, String> PREFIX = Map.of(
            "WORK_ORDER", "WO",
            "FAILURE_REPORT", "FR",
            "INVESTIGATION", "INV",
            "RECOMMENDATION", "REC",
            "PURCHASE_REQUEST", "PR");

    private static final Pattern NUMBER = Pattern.compile("(?:(WO|FR|INV|REC|PR)-?)?0*(\\d{1,18})",
            Pattern.CASE_INSENSITIVE);

    private AuditItem() {
    }

    /** What to call the record, or {@code null} when the details do not say. */
    static String label(String entityType, Map<String, Object> details) {
        Object name = details.get(NAMING_DETAIL.getOrDefault(entityType, ""));
        if (name == null) {
            return null;
        }
        String prefix = PREFIX.get(entityType);
        return prefix != null && name instanceof Number number
                ? String.format(Locale.ROOT, "%s-%06d", prefix, number.longValue())
                : name.toString();
    }

    /**
     * What someone typed to find a record.
     *
     * @param entityType the type a prefix like WO- stands for; empty for any
     * @param number     its number; empty when the text is not one
     * @param text       the text as typed, trimmed
     */
    record Search(String entityType, String number, String text) {

        static Search of(String typed) {
            String text = typed.trim();
            Matcher matcher = NUMBER.matcher(text);
            if (!matcher.matches()) {
                return new Search(null, null, text);
            }
            String prefix = matcher.group(1);
            String type = prefix == null ? null : PREFIX.entrySet().stream()
                    .filter(known -> known.getValue().equalsIgnoreCase(prefix)).findFirst().orElseThrow().getKey();
            return new Search(type, matcher.group(2), text);
        }

        /** For {@code ILIKE}: the text anywhere, with its own wildcards taken literally. */
        String pattern() {
            return "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        }
    }
}
