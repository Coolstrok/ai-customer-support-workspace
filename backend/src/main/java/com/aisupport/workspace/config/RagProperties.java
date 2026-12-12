package com.aisupport.workspace.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Retrieval-augmented generation settings ({@code app.rag.*}, FR-RAG-1, FR-RAG-5).
 *
 * @param topK                chunks retrieved per query ({@code RAG_TOP_K})
 * @param minSimilarity       cosine similarity a chunk needs to count as relevant ({@code RAG_MIN_SIMILARITY}).
 *                            Depends on the embedding model, so it is calibrated against real vectors (task 9.12)
 * @param minAnswerConfidence below this, a draft carries a low-confidence warning ({@code RAG_MIN_ANSWER_CONFIDENCE})
 */
@ConfigurationProperties("app.rag")
public record RagProperties(@DefaultValue("5") int topK,
                            @DefaultValue("0.57") double minSimilarity,
                            @DefaultValue("0.6") double minAnswerConfidence) {

    /** Upper bound for {@code topK} and for the search endpoint's {@code k}: more context only adds cost. */
    public static final int MAX_K = 20;

    public RagProperties {
        if (topK < 1 || topK > MAX_K) {
            throw new IllegalArgumentException("RAG_TOP_K must be 1 to " + MAX_K);
        }
        if (!(minSimilarity >= -1 && minSimilarity <= 1)) {
            throw new IllegalArgumentException("RAG_MIN_SIMILARITY must be between -1 and 1");
        }
        if (!(minAnswerConfidence >= 0 && minAnswerConfidence <= 1)) {
            throw new IllegalArgumentException("RAG_MIN_ANSWER_CONFIDENCE must be between 0 and 1");
        }
    }
}
