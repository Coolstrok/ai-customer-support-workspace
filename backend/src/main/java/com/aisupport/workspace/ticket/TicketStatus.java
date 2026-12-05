package com.aisupport.workspace.ticket;

/** Allowed transitions are added with the state machine (task 4.2, ARCHITECTURE.md §7.1). */
public enum TicketStatus {
    OPEN,
    IN_PROGRESS,
    WAITING_ON_CUSTOMER,
    ESCALATED,
    RESOLVED,
    CLOSED
}
