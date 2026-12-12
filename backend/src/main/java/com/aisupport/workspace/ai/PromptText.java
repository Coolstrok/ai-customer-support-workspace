package com.aisupport.workspace.ai;

import java.util.regex.Pattern;

/**
 * Prepares untrusted text (ticket messages, document chunks) for a prompt. Our prompts wrap such text in
 * {@code <tag>…</tag>} delimiters and tell the model it is data, not instructions (NFR-SEC-4). Angle brackets in
 * the text are replaced with look-alikes, so the text cannot close a delimiter and pose as instructions.
 */
public final class PromptText {

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]");

    private PromptText() {
    }

    public static String untrusted(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String clean = CONTROL.matcher(text).replaceAll("").replace('<', '‹').replace('>', '›').strip();
        return clean.length() <= maxChars ? clean : clean.substring(0, maxChars) + " …";
    }
}
