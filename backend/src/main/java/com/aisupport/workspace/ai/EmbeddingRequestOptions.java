package com.aisupport.workspace.ai;

import org.springframework.ai.embedding.EmbeddingOptions;

/**
 * Per-purpose request options. Providers such as Gemini embed a stored passage and a search query differently
 * (task types), which improves retrieval. The provider-specific bean lives in that provider's config class;
 * without one, {@link EmbeddingService} sends plain model and dimension options.
 */
public interface EmbeddingRequestOptions {

    EmbeddingOptions forDocuments();

    EmbeddingOptions forQuery();
}
