package com.aisupport.workspace.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Task 6.10: only supplied context can be cited, and an uncited answer is not offered as an AI reply. */
class AnswerGuardrailsTests {

    private static final List<String> SUPPLIED = List.of("C1", "C2", "C3");

    private static AnswerGuardrails.Checked check(String answer, List<String> cited, double confidence) {
        return AnswerGuardrails.check(new GeneratedAnswer(answer, cited, confidence, false), SUPPLIED, 0.6);
    }

    @Test
    void markersAreRenumberedInOrderOfFirstUse() {
        AnswerGuardrails.Checked result = check("Refunds take 5 days [C3]. Duplicates are automatic [C1, C3].",
                List.of("C1", "C3"), 0.9);

        assertThat(result.insufficientContext()).isFalse();
        assertThat(result.text()).isEqualTo("Refunds take 5 days [1]. Duplicates are automatic [2, 1].");
        assertThat(result.citedIndexes()).as("positions in the supplied list, rank order").containsExactly(2, 0);
        assertThat(result.droppedCitations()).isZero();
        assertThat(result.lowConfidence()).isFalse();
    }

    @Test
    void inventedCitationsAreDroppedFromTheListAndTheText() {
        AnswerGuardrails.Checked result = check("Refunds take 5 days [C2]. We also offer gift cards [C9].",
                List.of("C2", "C9", "C42"), 0.8);

        assertThat(result.text()).isEqualTo("Refunds take 5 days [1]. We also offer gift cards.");
        assertThat(result.citedIndexes()).containsExactly(1);
        assertThat(result.droppedCitations()).isEqualTo(2);
    }

    @Test
    void zeroValidCitationsBecomesInsufficientContext() {
        AnswerGuardrails.Checked invented = check("You get a full refund [C7].", List.of("C7"), 0.95);
        AnswerGuardrails.Checked uncited = check("You get a full refund.", List.of(), 0.95);

        for (AnswerGuardrails.Checked result : List.of(invented, uncited)) {
            assertThat(result.insufficientContext()).isTrue();
            assertThat(result.text()).isEqualTo(AnswerGuardrails.INSUFFICIENT_CONTEXT_MESSAGE);
            assertThat(result.citedIndexes()).isEmpty();
        }
        assertThat(invented.droppedCitations()).isEqualTo(1);
    }

    @Test
    void theModelsOwnInsufficientFlagIsRespected() {
        AnswerGuardrails.Checked result = AnswerGuardrails.check(
                new GeneratedAnswer("", List.of("C1"), 0.2, true), SUPPLIED, 0.6);

        assertThat(result.insufficientContext()).isTrue();
        assertThat(result.text()).isEqualTo(AnswerGuardrails.INSUFFICIENT_CONTEXT_MESSAGE);
    }

    @Test
    void citationsListedButNotMarkedStillCountAfterTheMarkedOnes() {
        AnswerGuardrails.Checked result = check("Refunds take 5 days [C2].", List.of("C1", "C2"), 0.9);

        assertThat(result.citedIndexes()).containsExactly(1, 0);
        assertThat(result.text()).isEqualTo("Refunds take 5 days [1].");
    }

    @Test
    void lowConfidenceIsFlaggedNotBlocked() {
        AnswerGuardrails.Checked result = check("Refunds take 5 days [C1].", List.of("C1"), 0.4);

        assertThat(result.insufficientContext()).isFalse();
        assertThat(result.lowConfidence()).isTrue();
    }

    @Test
    void answerValidation() {
        assertThat(new GeneratedAnswer("Hi [C1]", List.of("C1"), 0.8, false).problem()).isNull();
        assertThat(new GeneratedAnswer("", List.of(), 0.1, true).problem()).isNull();
        assertThat(new GeneratedAnswer(" ", List.of(), 0.8, false).problem()).contains("answer is empty");
        assertThat(new GeneratedAnswer("Hi", List.of(), 1.2, false).problem()).contains("confidence");
        assertThat(new GeneratedAnswer("Hi", List.of(), 0.5, null).problem()).contains("insufficientContext");
        assertThat(new GeneratedAnswer("x".repeat(GeneratedAnswer.MAX_ANSWER_CHARS + 1), List.of(), 0.5, false)
                .problem()).contains("longer");
    }
}
