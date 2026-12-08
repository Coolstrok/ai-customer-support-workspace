package com.aisupport.workspace.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Knowledge-base settings ({@code app.knowledge.*}).
 *
 * @param maxFileSize          upload limit (FR-KB-1); {@code UPLOAD_MAX_SIZE_MB}. Also sets the multipart limits
 * @param chunkSizeTokens      target chunk size (FR-KB-2)
 * @param chunkOverlapTokens   tokens repeated from the previous chunk, so a sentence cut at a boundary is still
 *                             found whole
 * @param maxChunksPerDocument refuses documents that would use too much of the free embedding quota
 * @param embeddingBatchSize   texts per embedding call
 */
@ConfigurationProperties("app.knowledge")
public record KnowledgeProperties(@DefaultValue("10MB") DataSize maxFileSize,
                                  @DefaultValue("500") int chunkSizeTokens,
                                  @DefaultValue("50") int chunkOverlapTokens,
                                  @DefaultValue("2000") int maxChunksPerDocument,
                                  @DefaultValue("50") int embeddingBatchSize) {

    public KnowledgeProperties {
        if (maxFileSize.toBytes() <= 0) {
            throw new IllegalArgumentException("UPLOAD_MAX_SIZE_MB must be positive");
        }
        if (chunkSizeTokens < 50 || chunkOverlapTokens < 0 || chunkOverlapTokens >= chunkSizeTokens) {
            throw new IllegalArgumentException("app.knowledge chunk size must be at least 50 tokens and the overlap "
                    + "must be smaller than the chunk size");
        }
        if (maxChunksPerDocument < 1 || embeddingBatchSize < 1 || embeddingBatchSize > 100) {
            throw new IllegalArgumentException("app.knowledge.max-chunks-per-document must be positive and "
                    + "embedding-batch-size must be 1 to 100 (the Gemini batch limit)");
        }
    }
}
