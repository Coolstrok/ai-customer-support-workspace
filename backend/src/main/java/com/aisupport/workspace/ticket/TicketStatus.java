package com.aisupport.workspace.ticket;

import java.util.EnumSet;
import java.util.Set;

/**
 * Ticket lifecycle (FR-TKT-2). The allowed transitions are defined here and nowhere else
 * (ARCHITECTURE.md §7.1):
 *
 * <pre>
 * OPEN                → IN_PROGRESS, ESCALATED, WAITING_ON_CUSTOMER
 * IN_PROGRESS         → WAITING_ON_CUSTOMER, ESCALATED, RESOLVED
 * WAITING_ON_CUSTOMER → WAITING_ON_CUSTOMER (follow-up reply), IN_PROGRESS (customer replies), RESOLVED
 * ESCALATED           → WAITING_ON_CUSTOMER, IN_PROGRESS (admin handles it), RESOLVED
 * RESOLVED            → CLOSED, IN_PROGRESS (reopened)
 * CLOSED              → (final)
 * </pre>
 *
 * Which caller may trigger which transition (reply approval, escalation, admins only…) is decided by the
 * services; this enum only knows what is possible at all.
 */
public enum TicketStatus {
    OPEN,
    IN_PROGRESS,
    WAITING_ON_CUSTOMER,
    ESCALATED,
    RESOLVED,
    CLOSED;

    public boolean canTransitionTo(TicketStatus target) {
        return allowedTargets().contains(target);
    }

    public Set<TicketStatus> allowedTargets() {
        return switch (this) {
            case OPEN -> EnumSet.of(IN_PROGRESS, ESCALATED, WAITING_ON_CUSTOMER);
            case IN_PROGRESS -> EnumSet.of(WAITING_ON_CUSTOMER, ESCALATED, RESOLVED);
            case WAITING_ON_CUSTOMER -> EnumSet.of(WAITING_ON_CUSTOMER, IN_PROGRESS, RESOLVED);
            case ESCALATED -> EnumSet.of(WAITING_ON_CUSTOMER, IN_PROGRESS, RESOLVED);
            case RESOLVED -> EnumSet.of(CLOSED, IN_PROGRESS);
            case CLOSED -> EnumSet.noneOf(TicketStatus.class);
        };
    }

    /** Tickets that still need work: counted for auto-assignment load. */
    public boolean isOpen() {
        return this != RESOLVED && this != CLOSED;
    }
}
