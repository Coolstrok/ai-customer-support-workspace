package com.aisupport.workspace.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI provider settings ({@code app.ai.*}). The key comes only from {@code AI_PROVIDER_API_KEY} and is checked
 * where the provider is wired up ({@code ai/GeminiEmbeddingConfig}), so tests that use a fake model need none.
 *
 * @param apiKey    secret; masked in {@link #toString()}
 * @param embedding      embedding model, vector size and retry policy
 * @param chat           chat model and the time limit for one AI answer
 * @param classification ticket classification (FR-CLS, FR-ASG-2)
 */
@ConfigurationProperties("app.ai")
public record AiProperties(String apiKey, @DefaultValue Embedding embedding, @DefaultValue Chat chat,
                           @DefaultValue Classification classification) {

    /** The vector size of {@code document_chunks.embedding}; changing it needs a migration and re-embedding. */
    public static final int SCHEMA_DIMENSIONS = 768;

    public AiProperties {
        apiKey = apiKey == null || apiKey.isBlank() || apiKey.startsWith("${") ? null : apiKey.strip();
    }

    public boolean hasApiKey() {
        return apiKey != null;
    }

    /**
     * @param maxAttempts    calls per batch, including the first, before a rate-limit or server error fails it
     * @param initialBackoff wait before the first retry; tripled for each retry after that, up to {@code maxBackoff}
     */
    public record Embedding(@DefaultValue("gemini-embedding-001") String model,
                            @DefaultValue("768") int dimensions,
                            @DefaultValue("4") int maxAttempts,
                            @DefaultValue("2s") Duration initialBackoff,
                            @DefaultValue("30s") Duration maxBackoff) {

        public Embedding {
            if (model == null || model.isBlank()) {
                throw new IllegalArgumentException("AI_EMBEDDING_MODEL must not be blank");
            }
            if (dimensions != SCHEMA_DIMENSIONS) {
                throw new IllegalArgumentException("AI_EMBEDDING_DIMENSIONS must be " + SCHEMA_DIMENSIONS
                        + " to match document_chunks.embedding; changing it needs a migration and re-embedding");
            }
            if (maxAttempts < 1) {
                throw new IllegalArgumentException("app.ai.embedding.max-attempts must be at least 1");
            }
        }
    }

    /**
     * @param model       {@code AI_CHAT_MODEL}; Gemini 2.5 models are closed to new keys, so a 3.x model (task 1.5)
     * @param timeout     the whole AI call, retries included; a draft request waits for it (FR-RAG-7)
     * @param temperature low, for consistent and factual answers
     */
    public record Chat(@DefaultValue("gemini-3.5-flash-lite") String model,
                       @DefaultValue("30s") Duration timeout,
                       @DefaultValue("0.2") double temperature) {

        public Chat {
            if (model == null || model.isBlank()) {
                throw new IllegalArgumentException("AI_CHAT_MODEL must not be blank");
            }
            if (timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("app.ai.chat.timeout must be positive");
            }
        }
    }

    /**
     * @param enabled       classify new tickets automatically (FR-CLS-1)
     * @param minConfidence below this, a classified ticket is escalated for an admin (FR-ASG-2)
     * @param timeout       one classification, retries included
     */
    public record Classification(@DefaultValue("true") boolean enabled,
                                 @DefaultValue("0.5") double minConfidence,
                                 @DefaultValue("20s") Duration timeout) {

        public Classification {
            if (minConfidence < 0 || minConfidence > 1) {
                throw new IllegalArgumentException("CLASSIFICATION_MIN_CONFIDENCE must be between 0 and 1");
            }
        }
    }

    @Override
    public String toString() {
        return "AiProperties[apiKey=" + (hasApiKey() ? "***" : "<not set>") + ", embedding=" + embedding
                + ", chat=" + chat + ", classification=" + classification + "]";
    }
}
