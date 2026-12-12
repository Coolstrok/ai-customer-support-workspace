package com.aisupport.workspace.config;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import org.junit.jupiter.api.Test;

class RagPropertiesTests {

    @Test
    void rejectsValuesOutsideTheirRange() {
        assertThatNoException().isThrownBy(() -> new RagProperties(5, 0.6, 0.6));
        assertThatIllegalArgumentException().isThrownBy(() -> new RagProperties(0, 0.6, 0.6)).withMessageContaining("RAG_TOP_K");
        assertThatIllegalArgumentException().isThrownBy(() -> new RagProperties(21, 0.6, 0.6)).withMessageContaining("RAG_TOP_K");
        assertThatIllegalArgumentException().isThrownBy(() -> new RagProperties(5, 1.5, 0.6)).withMessageContaining("RAG_MIN_SIMILARITY");
        assertThatIllegalArgumentException().isThrownBy(() -> new RagProperties(5, Double.NaN, 0.6)).withMessageContaining("RAG_MIN_SIMILARITY");
        assertThatIllegalArgumentException().isThrownBy(() -> new RagProperties(5, 0.6, -0.1)).withMessageContaining("RAG_MIN_ANSWER_CONFIDENCE");
    }
}
