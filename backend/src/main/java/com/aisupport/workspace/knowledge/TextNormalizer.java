package com.aisupport.workspace.knowledge;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Cleans extracted text before chunking: one Unicode form, {@code \n} line endings, no control or zero-width
 * characters, single spaces, and at most one blank line in a row. Line breaks are kept, because Markdown
 * structure and paragraph breaks help the splitter find good boundaries.
 */
final class TextNormalizer {

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]|[\\u200B-\\u200D\\u2060\\uFEFF]");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("[\\t\\x0B\\f\\u00A0\\p{Zs}]+");
    private static final Pattern TRAILING_SPACE = Pattern.compile(" +\\n");
    private static final Pattern LEADING_SPACE = Pattern.compile("\\n +");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

    private TextNormalizer() {
    }

    static String normalize(String text) {
        String result = Normalizer.normalize(text, Normalizer.Form.NFC).replace("\r\n", "\n").replace('\r', '\n');
        result = CONTROL.matcher(result).replaceAll("");
        result = HORIZONTAL_SPACE.matcher(result).replaceAll(" ");
        result = TRAILING_SPACE.matcher(result).replaceAll("\n");
        result = LEADING_SPACE.matcher(result).replaceAll("\n");
        result = BLANK_LINES.matcher(result).replaceAll("\n\n");
        return result.strip();
    }
}
