package com.aisupport.workspace.ticket;

/** Published when a ticket is created or an agent retries classification; handled after the commit. */
public record ClassificationRequestedEvent(long ticketId) {
}
