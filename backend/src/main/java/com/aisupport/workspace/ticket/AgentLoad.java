package com.aisupport.workspace.ticket;

/** An active agent and how many open (not RESOLVED or CLOSED) tickets they currently hold. */
public record AgentLoad(Long agentId, long openTickets) {
}
