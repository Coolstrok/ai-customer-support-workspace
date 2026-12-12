package com.aisupport.workspace.ticket;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request bodies of the ticket API. Changes to an existing ticket carry the {@code version} the client last saw. */
public final class TicketRequests {

    private TicketRequests() {
    }

    /** {@code POST /tickets}: a ticket with the customer's first message (FR-TKT-1). */
    public record Create(@NotNull Long customerId,
                         @NotBlank @Size(max = 200) String subject,
                         @NotBlank @Size(max = 10_000) String message) {
    }

    /** {@code PATCH /tickets/{id}/status}. */
    public record ChangeStatus(@NotNull TicketStatus status, @NotNull Long version) {
    }

    /** {@code PATCH /tickets/{id}/assignment}; {@code assigneeId} null unassigns. */
    public record Assign(Long assigneeId, @NotNull Long version) {
    }

    /** {@code PATCH /tickets/{id}/classification}: an agent's manual category and priority (FR-CLS-3). */
    public record OverrideClassification(@NotNull TicketCategory category, @NotNull TicketPriority priority,
                                         @NotNull Long version) {
    }

    /** {@code POST /tickets/{id}/escalate} (FR-TKT-7). */
    public record Escalate(@NotBlank @Size(max = 300) String reason) {
    }

    /** {@code POST /tickets/{id}/messages}: CUSTOMER or INTERNAL_NOTE only. */
    public record AddMessage(@NotNull MessageType type, @NotBlank @Size(max = 10_000) String body) {
    }
}
