package com.aisupport.workspace.draft;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.aisupport.workspace.user.User;

/** API_DOCUMENTATION.md, "AI drafts & approval". */
public record DraftResponse(Long id, Long ticketId, DraftStatus status, String aiOriginalContent, String finalContent,
                            boolean edited, boolean humanAuthored, BigDecimal confidence, boolean lowConfidence,
                            BigDecimal retrievalTopSimilarity, boolean insufficientContext,
                            List<Citation> citations, String modelName, String promptVersion, Integer latencyMs,
                            String errorMessage, UserRef requestedBy, long version, Instant createdAt) {

    public record Citation(int rank, Long chunkId, Long documentId, String documentTitle, int chunkIndex,
                           Integer pageNumber, String excerpt, BigDecimal similarity) {
    }

    public record UserRef(Long id, String fullName) {

        static UserRef of(User user) {
            return user == null ? null : new UserRef(user.getId(), user.getFullName());
        }
    }

    /** @param minAnswerConfidence {@code RAG_MIN_ANSWER_CONFIDENCE}: below it, a DRAFT gets a warning badge */
    static DraftResponse from(AiDraft draft, double minAnswerConfidence) {
        boolean low = draft.getStatus() == DraftStatus.DRAFT && draft.getConfidence() != null
                && draft.getConfidence().doubleValue() < minAnswerConfidence;
        return new DraftResponse(draft.getId(), draft.getTicket().getId(), draft.getStatus(),
                draft.getAiOriginalContent(), draft.getFinalContent(), draft.isEdited(), draft.isHumanAuthored(),
                draft.getConfidence(), low, draft.getRetrievalTopSimilarity(),
                draft.getStatus() == DraftStatus.INSUFFICIENT_CONTEXT,
                draft.getCitations().stream().map(c -> new Citation(c.getRank(), c.getChunkId(), c.getDocumentId(),
                        c.getDocumentTitle(), c.getChunkIndex(), c.getPageNumber(), c.getExcerpt(), c.getSimilarity()))
                        .toList(),
                draft.getModelName(), draft.getPromptVersion(), draft.getLatencyMs(), draft.getErrorMessage(),
                UserRef.of(draft.getRequestedBy()), draft.getVersion(), draft.getCreatedAt());
    }
}
