package com.aisupport.workspace.draft;

/** FR-APR-1. {@code DRAFT} and {@code INSUFFICIENT_CONTEXT} are "open": a ticket has at most one open draft. */
public enum DraftStatus {
    DRAFT,
    APPROVED,
    REJECTED,
    SUPERSEDED,
    INSUFFICIENT_CONTEXT,
    FAILED;

    public boolean isOpen() {
        return this == DRAFT || this == INSUFFICIENT_CONTEXT;
    }
}
