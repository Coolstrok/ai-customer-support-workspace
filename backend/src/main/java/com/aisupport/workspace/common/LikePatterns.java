package com.aisupport.workspace.common;

import java.util.Locale;

/**
 * Builds case-insensitive "contains" patterns for JPQL {@code LIKE ... ESCAPE '\'}. The user's text is escaped,
 * so {@code %} and {@code _} in a search match literally instead of acting as wildcards.
 */
public final class LikePatterns {

    public static final char ESCAPE = '\\';

    private LikePatterns() {
    }

    /** @return {@code %text%} in lower case with wildcards escaped, or {@code null} for blank input (no filter) */
    public static String contains(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String escaped = text.strip().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
