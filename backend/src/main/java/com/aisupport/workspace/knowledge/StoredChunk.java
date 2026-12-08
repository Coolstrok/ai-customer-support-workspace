package com.aisupport.workspace.knowledge;

/** A stored chunk without its vector: what the chunk-inspection endpoint shows and the worker embeds. */
public record StoredChunk(Long id, int chunkIndex, Integer pageNumber, String content, int tokenCount) {
}
