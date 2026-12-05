package com.aisupport.workspace.ticket;

/** AGENT_REPLY messages are created only by approving a draft (FR-APR-4). */
public enum MessageType {
    CUSTOMER,
    AGENT_REPLY,
    INTERNAL_NOTE
}
