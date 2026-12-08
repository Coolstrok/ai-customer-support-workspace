package com.aisupport.workspace.ticket;

import java.time.Instant;

/** One message of a ticket's thread. {@code author} is null for CUSTOMER messages. */
public record MessageResponse(Long id, MessageType type, String body, TicketResponse.UserRef author, Long draftId,
                              Instant createdAt) {

    static MessageResponse from(TicketMessage message) {
        return new MessageResponse(message.getId(), message.getType(), message.getBody(),
                TicketResponse.UserRef.of(message.getAuthor()), message.getDraftId(), message.getCreatedAt());
    }
}
