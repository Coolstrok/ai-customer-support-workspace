package com.aisupport.workspace.audit;

/**
 * Audited actions (FR-AUD-1), stored as text in {@code audit_logs.action}. Later phases add ticket, document
 * and draft actions here.
 */
public enum AuditAction {
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    USER_CREATED,
    USER_UPDATED,
    USER_ACTIVATED,
    USER_DEACTIVATED,
    TICKET_CREATED,
    TICKET_STATUS_CHANGED,
    TICKET_ASSIGNED,
    TICKET_ESCALATED,
    TICKET_CLASSIFIED,
    TICKET_CLASSIFICATION_FAILED,
    TICKET_CLASSIFICATION_OVERRIDDEN,
    TICKET_CLASSIFICATION_RETRIED,
    DOCUMENT_UPLOADED,
    DOCUMENT_READY,
    DOCUMENT_FAILED,
    DOCUMENT_REPROCESSED,
    DOCUMENT_DELETED
}
