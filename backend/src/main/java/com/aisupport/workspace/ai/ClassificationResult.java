package com.aisupport.workspace.ai;

import com.aisupport.workspace.ticket.TicketCategory;
import com.aisupport.workspace.ticket.TicketPriority;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * The model's structured classification (FR-CLS-1). Unknown enum values fail parsing, which counts as invalid
 * output (FR-CLS-2).
 */
public record ClassificationResult(
        @JsonPropertyDescription("One of the allowed categories") TicketCategory category,
        @JsonPropertyDescription("One of the allowed priorities") TicketPriority priority,
        @JsonPropertyDescription("0 to 1") Double confidence,
        @JsonPropertyDescription("One short sentence") String rationale) {

    static final int MAX_RATIONALE = 500;

    /** {@code null} if usable, otherwise what is wrong. */
    String problem() {
        if (category == null || priority == null) {
            return "category and priority are required";
        }
        if (confidence == null || confidence.isNaN() || confidence < 0 || confidence > 1) {
            return "confidence must be a number from 0 to 1";
        }
        return null;
    }
}
