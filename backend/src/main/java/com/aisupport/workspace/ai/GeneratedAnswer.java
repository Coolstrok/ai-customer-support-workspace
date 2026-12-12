package com.aisupport.workspace.ai;

import java.util.List;

/**
 * The chat model's structured reply for a draft (FR-RAG-3). Validated by {@link #problem()}; the citations are
 * checked against the context actually supplied by {@link AnswerGuardrails}.
 *
 * @param answer              the reply text, with {@code [C#]} markers; empty when the context is insufficient
 * @param citedContextIds     the context ids the answer relies on, e.g. {@code ["C1", "C3"]}
 * @param confidence          0–1, how fully the context supports the answer
 * @param insufficientContext the model found no reliable answer in the context
 */
public record GeneratedAnswer(String answer, List<String> citedContextIds, Double confidence,
                              Boolean insufficientContext) {

    /** Generous for a 180-word reply; a longer one means the model ignored its instructions. */
    public static final int MAX_ANSWER_CHARS = 5000;

    /** @return why the answer cannot be used, or {@code null} */
    public String problem() {
        if (insufficientContext == null) {
            return "insufficientContext is missing";
        }
        if (confidence == null || !(confidence >= 0 && confidence <= 1)) {
            return "confidence must be a number from 0 to 1";
        }
        if (!insufficientContext && (answer == null || answer.isBlank())) {
            return "answer is empty although insufficientContext is false";
        }
        if (answer != null && answer.length() > MAX_ANSWER_CHARS) {
            return "answer is longer than " + MAX_ANSWER_CHARS + " characters";
        }
        return null;
    }

    public List<String> citedIds() {
        return citedContextIds == null ? List.of() : citedContextIds;
    }
}
