package com.aisupport.workspace.knowledge;

/**
 * A chunk ready to be stored, before it has a vector.
 *
 * @param index      0-based position in the document
 * @param pageNumber the PDF page it came from (chunks never span pages), or {@code null}
 * @param tokenCount cl100k tokens: an estimate of the provider's count, used for sizing and display
 */
public record ChunkDraft(int index, Integer pageNumber, String content, int tokenCount) {
}
