package com.aisupport.workspace.ai;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side checks on a generated answer (task 6.10, FR-RAG-4, ARCHITECTURE.md §7.4):
 * <ul>
 *   <li>only context ids that were actually supplied count as citations; invented ones are dropped, from the list
 *       and from the text;</li>
 *   <li>the remaining {@code [C#]} markers are renumbered {@code [1]}, {@code [2]}, … in order of first use, to match
 *       the citation ranks shown next to the draft;</li>
 *   <li>an answer the model marked as insufficient, or one left with no valid citation, becomes insufficient context:
 *       an uncited answer cannot be checked by the agent, so it is not offered as an AI reply.</li>
 * </ul>
 */
public final class AnswerGuardrails {

    /** Shown as the draft text when no grounded answer exists (FR-RAG-2). */
    public static final String INSUFFICIENT_CONTEXT_MESSAGE = "The knowledge base does not contain enough information "
            + "to answer this ticket reliably. Please write the reply yourself or ask an administrator to add the "
            + "missing information. The ticket has been escalated.";

    private static final Pattern MARKER = Pattern.compile("\\s?\\[\\s*(C\\d+(?:\\s*,\\s*C\\d+)*)\\s*]");
    private static final Pattern ID = Pattern.compile("C\\d+");

    private AnswerGuardrails() {
    }

    /**
     * @param supplied the labels given to the model, in rank order
     */
    public static Checked check(GeneratedAnswer answer, List<String> supplied, double minConfidence) {
        Set<String> allowed = Set.copyOf(supplied);
        if (Boolean.TRUE.equals(answer.insufficientContext()) || answer.answer() == null) {
            return Checked.insufficient(answer.confidence(), answer.citedIds().size());
        }
        // First use in the text decides the order; ids only listed in citedContextIds come after.
        LinkedHashSet<String> cited = new LinkedHashSet<>();
        Matcher markers = MARKER.matcher(answer.answer());
        while (markers.find()) {
            idsIn(markers.group(1)).stream().filter(allowed::contains).forEach(cited::add);
        }
        int dropped = (int) answer.citedIds().stream().filter(id -> !allowed.contains(id)).distinct().count();
        answer.citedIds().stream().filter(allowed::contains).forEach(cited::add);
        if (cited.isEmpty()) {
            return Checked.insufficient(answer.confidence(), dropped);
        }
        List<String> order = new ArrayList<>(cited);
        String text = MARKER.matcher(answer.answer()).replaceAll(match -> {
            List<String> ranks = idsIn(match.group(1)).stream().filter(allowed::contains).distinct()
                    .map(id -> String.valueOf(order.indexOf(id) + 1)).toList();
            String leading = match.group().startsWith(" ") ? " " : "";
            return ranks.isEmpty() ? "" : Matcher.quoteReplacement(leading + "[" + String.join(", ", ranks) + "]");
        }).strip();
        List<Integer> indexes = order.stream().map(supplied::indexOf).toList();
        boolean low = answer.confidence() != null && answer.confidence() < minConfidence;
        return new Checked(false, text, indexes, answer.confidence(), low, dropped);
    }

    private static List<String> idsIn(String group) {
        List<String> ids = new ArrayList<>();
        Matcher id = ID.matcher(group);
        while (id.find()) {
            ids.add(id.group());
        }
        return ids;
    }

    /**
     * @param citedIndexes      positions in the supplied context list, in citation-rank order ({@code [1]} first)
     * @param lowConfidence     below {@code RAG_MIN_ANSWER_CONFIDENCE}: shown as a warning, not blocked
     * @param droppedCitations  ids the model cited that were never supplied
     */
    public record Checked(boolean insufficientContext, String text, List<Integer> citedIndexes, Double confidence,
                          boolean lowConfidence, int droppedCitations) {

        static Checked insufficient(Double confidence, int dropped) {
            return new Checked(true, INSUFFICIENT_CONTEXT_MESSAGE, List.of(), confidence, false, dropped);
        }
    }
}
