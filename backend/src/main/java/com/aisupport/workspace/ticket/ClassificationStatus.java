package com.aisupport.workspace.ticket;

/** OVERRIDDEN means an agent set category/priority manually; the AI suggestion stays in the ai_* columns. */
public enum ClassificationStatus {
    PENDING,
    COMPLETED,
    FAILED,
    OVERRIDDEN
}
