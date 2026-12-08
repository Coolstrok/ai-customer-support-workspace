package com.aisupport.workspace.ticket;

/**
 * Ticket list filters (FR-TKT-5); every field is optional. {@code assignee} is {@code me}, {@code unassigned}
 * or a user ID.
 */
public record TicketFilter(TicketStatus status, TicketPriority priority, TicketCategory category, String assignee,
                           Long customerId, String q) {

    static TicketFilter forCustomer(Long customerId) {
        return new TicketFilter(null, null, null, null, customerId, null);
    }
}
