package com.aisupport.workspace.knowledge;

/** One retrieved chunk with its cosine similarity to the query (1 = same direction). */
public record ChunkMatch(long chunkId, long documentId, String documentTitle, int chunkIndex, Integer pageNumber,
                         String content, double similarity) {
}
