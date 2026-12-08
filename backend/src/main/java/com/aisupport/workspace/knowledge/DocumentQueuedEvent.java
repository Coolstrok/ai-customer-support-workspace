package com.aisupport.workspace.knowledge;

/** Published inside the transaction that stores a document's chunks; the worker starts after it commits. */
public record DocumentQueuedEvent(long documentId) {
}
