package com.aisupport.workspace.knowledge;

/** Ingestion state of a knowledge document (FR-KB-2): {@code UPLOADED → PROCESSING → READY | FAILED}. */
public enum DocumentStatus {
    /** Chunks are stored and waiting to be embedded. */
    UPLOADED,
    PROCESSING,
    /** Every chunk has a vector; the document is searchable. */
    READY,
    /** Embedding failed; {@code errorMessage} says why. An admin can reprocess it. */
    FAILED
}
