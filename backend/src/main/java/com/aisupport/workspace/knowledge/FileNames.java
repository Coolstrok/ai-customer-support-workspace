package com.aisupport.workspace.knowledge;

import java.text.Normalizer;
import java.util.Locale;

/** Makes a client-supplied filename safe to store and display. */
final class FileNames {

    static final int MAX_LENGTH = 255;
    private static final String FALLBACK = "document";

    private FileNames() {
    }

    /**
     * Keeps only the last path segment (no {@code ../} or {@code C:\}), normalizes Unicode, replaces anything
     * but letters, digits, space and {@code ._()-} with {@code _} (which removes control characters and quotes),
     * drops leading dots and caps the length while keeping the extension.
     */
    static String sanitize(String original) {
        String name = original == null ? "" : original;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = Normalizer.normalize(name, Normalizer.Form.NFKC)
                .replaceAll("[^\\p{L}\\p{N} ._()-]", "_")
                .replaceAll("_{2,}", "_")
                .replaceAll("\\.{2,}", ".")
                .replaceAll("\\s+", " ")
                .strip()
                .replaceFirst("^\\.+", "");
        String extension = extension(name);
        String base = extension.isEmpty() ? name : name.substring(0, name.length() - extension.length() - 1);
        if (base.isBlank()) {
            base = FALLBACK;
        }
        // The original spelling of the extension: only the type check ignores case.
        String suffix = extension.isEmpty() ? "" : name.substring(name.length() - extension.length() - 1);
        if (base.length() + suffix.length() > MAX_LENGTH) {
            base = base.substring(0, MAX_LENGTH - suffix.length()).strip();
        }
        return base + suffix;
    }

    /** Lowercase extension without the dot, or "" if there is none. */
    static String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot <= 0 || dot == filename.length() - 1 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
